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
    private final Clock clock;

    public PracticeService(PaperMapper paperMapper, PaperQuestionMapper pqMapper, QuestionMapper questionMapper,
                           StudentProfileMapper profileMapper, CatalogService catalog, AnswerSheetService sheets,
                           Clock clock) {
        this.paperMapper = paperMapper;
        this.pqMapper = pqMapper;
        this.questionMapper = questionMapper;
        this.profileMapper = profileMapper;
        this.catalog = catalog;
        this.sheets = sheets;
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

        LocalDateTime now = LocalDateTime.now(clock);
        Paper paper = new Paper();
        paper.setType("PRACTICE");
        paper.setTitle(Texts.truncate(scope + " · 自主练习 · " + now.format(TITLE_TIME), 64));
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
