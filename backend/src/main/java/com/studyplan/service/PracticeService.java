package com.studyplan.service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.studyplan.common.BizException;
import com.studyplan.common.Texts;
import com.studyplan.dto.PracticeDtos.PaperView;
import com.studyplan.dto.PracticeDtos.QuestionView;
import com.studyplan.dto.PracticeDtos.ResultView;
import com.studyplan.dto.PracticeDtos.StartRequest;
import com.studyplan.dto.PracticeDtos.SubmitRequest;
import com.studyplan.entity.AnswerRecord;
import com.studyplan.entity.KnowledgePoint;
import com.studyplan.entity.Paper;
import com.studyplan.entity.PaperQuestion;
import com.studyplan.entity.Question;
import com.studyplan.entity.StudentProfile;
import com.studyplan.entity.Subject;
import com.studyplan.entity.WrongQuestion;
import com.studyplan.mapper.PaperMapper;
import com.studyplan.mapper.PaperQuestionMapper;
import com.studyplan.mapper.QuestionMapper;
import com.studyplan.mapper.StudentProfileMapper;
import com.studyplan.service.AnswerSheetService.Sheet;

/**
 * 做题（UC-S-02）：选题 → 抽题 → 提交 → 自动判分 → 答错自动进错题本。
 * 一次练习 = 一张 type=PRACTICE 的 paper，题目存在 paper_question，作答存在 answer_record。
 * 判分与成绩展示与布置的作业共用 AnswerSheetService。
 */
@Service
public class PracticeService {

    /** 每题分值；练习不设总分上限，总分 = 题数 × 10 */
    static final int SCORE_PER_QUESTION = 10;

    private static final DateTimeFormatter TITLE_TIME = DateTimeFormatter.ofPattern("MM-dd HH:mm");

    private final PaperMapper paperMapper;
    private final PaperQuestionMapper pqMapper;
    private final QuestionMapper questionMapper;
    private final StudentProfileMapper profileMapper;
    private final CatalogService catalog;
    private final AnswerSheetService sheets;
    private final WrongBookService wrongBook;
    private final Clock clock;

    public PracticeService(PaperMapper paperMapper, PaperQuestionMapper pqMapper, QuestionMapper questionMapper,
                           StudentProfileMapper profileMapper, CatalogService catalog, AnswerSheetService sheets,
                           WrongBookService wrongBook, Clock clock) {
        this.paperMapper = paperMapper;
        this.pqMapper = pqMapper;
        this.questionMapper = questionMapper;
        this.profileMapper = profileMapper;
        this.catalog = catalog;
        this.sheets = sheets;
        this.wrongBook = wrongBook;
        this.clock = clock;
    }

    @Transactional
    public PaperView start(Long studentId, StartRequest req) {
        requireGrade(studentId);
        Subject subject = catalog.requireSubject(req.subjectId());
        List<Long> kpIds = List.of();
        String scope = subject.getName();
        if (req.kpId() != null) {
            KnowledgePoint kp = catalog.requireKp(req.kpId(), subject.getId());
            kpIds = catalog.subtreeIds(kp);
            scope = subject.getName() + " · " + kp.getName();
        }
        long available = questionMapper.countPracticePool(subject.getId(), studentId, kpIds);
        if (available == 0) {
            throw BizException.conflict("NO_QUESTIONS", "该范围暂无可练习的题目", 0);
        }
        if (available < req.count() && !Boolean.TRUE.equals(req.allowFewer())) {
            throw BizException.conflict("INSUFFICIENT_QUESTIONS", "该范围仅有 " + available + " 题，是否继续？", available);
        }
        int n = (int) Math.min(req.count(), available);
        List<Question> picked = questionMapper.selectPracticePool(subject.getId(), studentId, kpIds, n);
        return createPaper(studentId, scope + " · 自主练习", picked);
    }

    /**
     * 错题重做（UC-S-06）：用原题出一张只有这一道题的练习。交卷后走同一套判分，
     * 答对时这道错题的掌握度上升、答错时累计次数 +1（见 WrongBookService.recordCorrectAnswer / recordWrongAnswer）。
     */
    @Transactional
    public PaperView redo(Long studentId, Long wrongId) {
        WrongQuestion w = wrongBook.requireActive(studentId, wrongId);
        requireGrade(studentId);
        if (w.getQuestionId() == null) {
            throw new BizException(HttpStatus.BAD_REQUEST, "NO_ORIGINAL", "这道错题是拍照录入的，题库里没有原题，不能重做；可以练同类题");
        }
        Question q = questionMapper.selectById(w.getQuestionId());
        if (q == null || q.getDeletedAt() != null || q.getAuditStatus() == null || q.getAuditStatus() == 0) {
            throw new BizException(HttpStatus.BAD_REQUEST, "QUESTION_REMOVED", "原题已下架，不能重做；可以练同类题");
        }
        if ("SUBJECTIVE".equals(q.getType())) {
            throw new BizException(HttpStatus.BAD_REQUEST, "SUBJECTIVE_REDO", "主观题需要老师批阅，不能自己重做；可以练同类题");
        }
        return createPaper(studentId, "错题重做 · " + Texts.truncate(oneLine(q.getStem()), 24), List.of(q));
    }

    /**
     * 举一反三（UC-S-06）：在这道错题的知识点（含下级）里抽 count 道其他题，不含原题和主观题，
     * 优先没错过的题。题不够时按现有题量出卷，一题都没有返回 409 NO_QUESTIONS。
     */
    @Transactional
    public PaperView similar(Long studentId, Long wrongId, int count) {
        WrongQuestion w = wrongBook.requireActive(studentId, wrongId);
        requireGrade(studentId);
        if (w.getKpId() == null) {
            throw new BizException(HttpStatus.BAD_REQUEST, "NO_KNOWLEDGE_POINT", "先给这道错题标注知识点，才能找同类题");
        }
        KnowledgePoint kp = catalog.kpMap(List.of(w.getKpId())).get(w.getKpId());
        if (kp == null) {
            throw new BizException(HttpStatus.BAD_REQUEST, "NO_KNOWLEDGE_POINT", "先给这道错题标注知识点，才能找同类题");
        }
        List<Long> kpIds = catalog.subtreeIds(kp);
        long exclude = w.getQuestionId() == null ? -1L : w.getQuestionId();
        if (questionMapper.countSimilarPool(kp.getSubjectId(), studentId, kpIds, exclude) == 0) {
            throw BizException.conflict("NO_QUESTIONS", "「" + kp.getName() + "」暂时没有其他可练的题目", 0);
        }
        List<Question> picked = questionMapper.selectSimilarPool(kp.getSubjectId(), studentId, kpIds, exclude, count);
        return createPaper(studentId, "举一反三 · " + kp.getName(), picked);
    }

    /** 建一张自主练习卷（type=PRACTICE）并返回作答视图；自主练习、错题重做、举一反三共用 */
    private PaperView createPaper(Long studentId, String scope, List<Question> picked) {
        LocalDateTime now = LocalDateTime.now(clock);
        Paper paper = new Paper();
        paper.setType("PRACTICE");
        paper.setTitle(Texts.truncate(scope + " · " + now.format(TITLE_TIME), 64));
        paper.setCreatorId(studentId);
        paper.setTotalScore(picked.size() * SCORE_PER_QUESTION);
        paper.setStatus(1);
        paper.setPublishAt(now);
        paper.setSubmitCount(0);
        paper.setStudentTotal(1);
        paperMapper.insert(paper);

        List<PaperQuestion> pqs = new ArrayList<>();
        for (int i = 0; i < picked.size(); i++) {
            PaperQuestion pq = new PaperQuestion();
            pq.setPaperId(paper.getId());
            pq.setQuestionId(picked.get(i).getId());
            pq.setSeq(i + 1);
            pq.setScore(SCORE_PER_QUESTION);
            pqMapper.insert(pq);
            pqs.add(pq);
        }
        List<QuestionView> views = sheets.questionViews(new Sheet(paper, pqs,
                picked.stream().collect(java.util.stream.Collectors.toMap(Question::getId, q -> q))));
        return new PaperView(paper.getId(), paper.getTitle(), views.size(), paper.getTotalScore(), false, views, null);
    }

    /** 重新进入练习：未提交返回题目（不含答案），已提交返回成绩 */
    public PaperView get(Long studentId, Long paperId) {
        Paper paper = requireOwnPractice(studentId, paperMapper.selectById(paperId));
        Sheet sheet = sheets.load(paper);
        List<AnswerRecord> records = sheets.records(studentId, paperId);
        if (!records.isEmpty()) {
            ResultView result = sheets.buildResult(studentId, sheet, records, false);
            return new PaperView(paperId, paper.getTitle(), sheet.pqs().size(), paper.getTotalScore(), true, List.of(), result);
        }
        return new PaperView(paperId, paper.getTitle(), sheet.pqs().size(), paper.getTotalScore(), false,
                sheets.questionViews(sheet), null);
    }

    /**
     * 提交并判分。先锁住试卷行：同一练习的重复 / 并发提交只有第一次生效，之后都返回首次结果（E4）。
     */
    @Transactional
    public ResultView submit(Long studentId, Long paperId, SubmitRequest req) {
        Paper paper = requireOwnPractice(studentId, paperMapper.selectByIdForUpdate(paperId));
        Sheet sheet = sheets.load(paper);
        List<AnswerRecord> existing = sheets.records(studentId, paperId);
        if (!existing.isEmpty()) {
            return sheets.buildResult(studentId, sheet, existing, true);
        }
        List<AnswerRecord> saved = sheets.gradeAndSave(studentId, sheet, req.answers(), req.batchNo(), LocalDateTime.now(clock));
        paperMapper.update(null, new LambdaUpdateWrapper<Paper>()
                .eq(Paper::getId, paperId)
                .set(Paper::getSubmitCount, 1));
        return sheets.buildResult(studentId, sheet, saved, false);
    }

    private static String oneLine(String s) {
        return s == null ? "" : s.replaceAll("\\s+", " ").trim();
    }

    /** 首次做题前必须补全年级（UC-S-01） */
    private void requireGrade(Long studentId) {
        StudentProfile p = profileMapper.selectOne(new LambdaQueryWrapper<StudentProfile>()
                .eq(StudentProfile::getUserId, studentId));
        if (p == null || p.getGrade() == null || p.getGrade().isBlank()) {
            throw new BizException(HttpStatus.BAD_REQUEST, "PROFILE_INCOMPLETE", "请先完善年级信息");
        }
    }

    /** 只能访问自己创建的自主练习；别人的、不存在的、非练习类型的一律 403 */
    private static Paper requireOwnPractice(Long studentId, Paper paper) {
        if (paper == null || !"PRACTICE".equals(paper.getType()) || !studentId.equals(paper.getCreatorId())) {
            throw BizException.forbidden();
        }
        return paper;
    }
}
