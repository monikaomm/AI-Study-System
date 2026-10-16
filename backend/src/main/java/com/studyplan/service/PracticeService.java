package com.studyplan.service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.studyplan.common.BizException;
import com.studyplan.common.Texts;
import com.studyplan.dto.PracticeDtos.AnswerItem;
import com.studyplan.dto.PracticeDtos.PaperView;
import com.studyplan.dto.PracticeDtos.QuestionView;
import com.studyplan.dto.PracticeDtos.ResultItem;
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
import com.studyplan.mapper.AnswerRecordMapper;
import com.studyplan.mapper.PaperMapper;
import com.studyplan.mapper.PaperQuestionMapper;
import com.studyplan.mapper.QuestionMapper;
import com.studyplan.mapper.StudentProfileMapper;
import com.studyplan.service.GradingService.Outcome;
import com.studyplan.service.GradingService.Verdict;

/**
 * 做题（UC-S-02）：选题 → 抽题 → 提交 → 自动判分 → 答错自动进错题本。
 * 一次练习 = 一张 type=PRACTICE 的 paper，题目存在 paper_question，作答存在 answer_record。
 */
@Service
public class PracticeService {

    /** 每题分值；练习不设总分上限，总分 = 题数 × 10 */
    static final int SCORE_PER_QUESTION = 10;
    /** 单题作答时长上限 10 分钟，超出按上限记录（UC-S-02 业务规则） */
    static final int MAX_COST_MS = 10 * 60 * 1000;

    private static final DateTimeFormatter TITLE_TIME = DateTimeFormatter.ofPattern("MM-dd HH:mm");

    private final PaperMapper paperMapper;
    private final PaperQuestionMapper pqMapper;
    private final QuestionMapper questionMapper;
    private final AnswerRecordMapper answerMapper;
    private final StudentProfileMapper profileMapper;
    private final CatalogService catalog;
    private final GradingService grading;
    private final WrongBookService wrongBook;
    private final Clock clock;

    public PracticeService(PaperMapper paperMapper, PaperQuestionMapper pqMapper, QuestionMapper questionMapper,
                           AnswerRecordMapper answerMapper, StudentProfileMapper profileMapper, CatalogService catalog,
                           GradingService grading, WrongBookService wrongBook, Clock clock) {
        this.paperMapper = paperMapper;
        this.pqMapper = pqMapper;
        this.questionMapper = questionMapper;
        this.answerMapper = answerMapper;
        this.profileMapper = profileMapper;
        this.catalog = catalog;
        this.grading = grading;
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

        List<QuestionView> views = new ArrayList<>();
        for (int i = 0; i < picked.size(); i++) {
            Question q = picked.get(i);
            PaperQuestion pq = new PaperQuestion();
            pq.setPaperId(paper.getId());
            pq.setQuestionId(q.getId());
            pq.setSeq(i + 1);
            pq.setScore(SCORE_PER_QUESTION);
            pqMapper.insert(pq);
            views.add(toQuestionView(q, pq));
        }
        return new PaperView(paper.getId(), paper.getTitle(), views.size(), paper.getTotalScore(), false, views, null);
    }

    /** 重新进入练习：未提交返回题目（不含答案），已提交返回成绩 */
    public PaperView get(Long studentId, Long paperId) {
        Paper paper = requireOwnPractice(studentId, paperMapper.selectById(paperId));
        List<PaperQuestion> pqs = paperQuestions(paperId);
        Map<Long, Question> questions = loadQuestions(pqs);
        List<AnswerRecord> records = records(studentId, paperId);
        if (!records.isEmpty()) {
            ResultView result = buildResult(studentId, paper, pqs, questions, records, false);
            return new PaperView(paperId, paper.getTitle(), pqs.size(), paper.getTotalScore(), true, List.of(), result);
        }
        List<QuestionView> views = pqs.stream()
                .filter(pq -> isLive(questions.get(pq.getQuestionId())))
                .map(pq -> toQuestionView(questions.get(pq.getQuestionId()), pq))
                .toList();
        return new PaperView(paperId, paper.getTitle(), pqs.size(), paper.getTotalScore(), false, views, null);
    }

    /**
     * 提交并判分。先锁住试卷行：同一练习的重复 / 并发提交只有第一次生效，之后都返回首次结果（E4）。
     */
    @Transactional
    public ResultView submit(Long studentId, Long paperId, SubmitRequest req) {
        Paper paper = requireOwnPractice(studentId, paperMapper.selectByIdForUpdate(paperId));
        List<PaperQuestion> pqs = paperQuestions(paperId);
        Map<Long, Question> questions = loadQuestions(pqs);

        List<AnswerRecord> existing = records(studentId, paperId);
        if (!existing.isEmpty()) {
            return buildResult(studentId, paper, pqs, questions, existing, true);
        }

        Map<Long, AnswerItem> answers = indexAnswers(req.answers(), pqs);
        LocalDateTime now = LocalDateTime.now(clock);
        List<AnswerRecord> saved = new ArrayList<>();
        boolean wrongBookChanged = false;
        for (PaperQuestion pq : pqs) {
            Question q = questions.get(pq.getQuestionId());
            if (!isLive(q)) {
                continue; // 题目已下架：跳过，不计入成绩（E6）
            }
            AnswerItem item = answers.get(q.getId());
            String answer = item == null ? null : Texts.trimToNull(item.answer());
            Outcome outcome = grading.grade(q.getType(), q.getAnswer(), answer, pq.getScore());

            AnswerRecord r = new AnswerRecord();
            r.setStudentId(studentId);
            r.setPaperId(paperId);
            r.setQuestionId(q.getId());
            r.setAnswer(answer);
            r.setIsUncertain(item != null && Boolean.TRUE.equals(item.uncertain()) ? 1 : 0);
            r.setIsCorrect(outcome.isCorrect());
            r.setScore(outcome.score());
            r.setGradeStatus(outcome.verdict() == Verdict.PENDING ? 1 : 0);
            r.setGradedAt(outcome.verdict() == Verdict.PENDING ? null : now);
            r.setCostMs(item == null || item.costMs() == null ? null : Math.min(item.costMs(), MAX_COST_MS));
            r.setBatchNo(req.batchNo());
            r.setSubmitAt(now);
            answerMapper.insert(r);
            saved.add(r);

            if (outcome.countsAsWrong()) {
                wrongBook.recordWrongAnswer(studentId, q, answer, now);
                wrongBookChanged = true;
            } else if (outcome.verdict() == Verdict.CORRECT) {
                wrongBook.recordCorrectAnswer(studentId, q.getId(), now);
            }
        }
        if (wrongBookChanged) {
            wrongBook.recount(studentId);
        }
        paperMapper.update(null, new LambdaUpdateWrapper<Paper>()
                .eq(Paper::getId, paperId)
                .set(Paper::getSubmitCount, 1));
        return buildResult(studentId, paper, pqs, questions, saved, false);
    }

    private ResultView buildResult(Long studentId, Paper paper, List<PaperQuestion> pqs, Map<Long, Question> questions,
                                   List<AnswerRecord> records, boolean duplicate) {
        Map<Long, AnswerRecord> byQuestion = records.stream()
                .collect(Collectors.toMap(AnswerRecord::getQuestionId, Function.identity(), (a, b) -> a));
        Map<Long, Long> wrongIds = wrongBook.activeIdsByQuestion(studentId, new ArrayList<>(byQuestion.keySet()));
        int total = 0, score = 0, correct = 0, partial = 0, wrong = 0, unanswered = 0, pending = 0, removed = 0;
        List<ResultItem> items = new ArrayList<>();
        for (PaperQuestion pq : pqs) {
            Question q = questions.get(pq.getQuestionId());
            AnswerRecord r = byQuestion.get(pq.getQuestionId());
            if (r == null) {
                removed++;
                items.add(new ResultItem(pq.getQuestionId(), pq.getSeq(), q == null ? null : q.getType(),
                        q == null ? null : q.getStem(), null, null, false, null, null, "REMOVED", null, pq.getScore(), null));
                continue;
            }
            String verdict = verdictOf(r);
            total += pq.getScore();
            if (r.getScore() != null) {
                score += r.getScore();
            }
            switch (verdict) {
                case "CORRECT" -> correct++;
                case "PARTIAL" -> partial++;
                case "WRONG" -> wrong++;
                case "UNANSWERED" -> unanswered++;
                default -> pending++;
            }
            boolean inWrongBook = "WRONG".equals(verdict) || "PARTIAL".equals(verdict);
            items.add(new ResultItem(q.getId(), pq.getSeq(), q.getType(), q.getStem(), wrongBook.parseOptions(q.getOptions()),
                    r.getAnswer(), r.getIsUncertain() == 1, q.getAnswer(), q.getAnalysis(), verdict, r.getScore(),
                    pq.getScore(), inWrongBook ? wrongIds.get(q.getId()) : null));
        }
        return new ResultView(paper.getId(), total, score, correct, partial, wrong, unanswered, pending, removed,
                duplicate, items);
    }

    private static String verdictOf(AnswerRecord r) {
        if (r.getGradeStatus() != null && r.getGradeStatus() == 1) return "PENDING";
        if (r.getAnswer() == null || r.getAnswer().isBlank()) return "UNANSWERED";
        if (r.getIsCorrect() != null && r.getIsCorrect() == 1) return "CORRECT";
        if (r.getScore() != null && r.getScore() > 0) return "PARTIAL";
        return "WRONG";
    }

    private static Map<Long, AnswerItem> indexAnswers(List<AnswerItem> answers, List<PaperQuestion> pqs) {
        Set<Long> inPaper = pqs.stream().map(PaperQuestion::getQuestionId).collect(Collectors.toSet());
        Map<Long, AnswerItem> map = new HashMap<>();
        Set<Long> seen = new HashSet<>();
        for (AnswerItem a : answers) {
            if (!inPaper.contains(a.questionId())) {
                throw BizException.badRequest("提交的题目不属于本次练习");
            }
            if (!seen.add(a.questionId())) {
                throw BizException.badRequest("同一题提交了多个答案");
            }
            map.put(a.questionId(), a);
        }
        return map;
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

    private List<PaperQuestion> paperQuestions(Long paperId) {
        return pqMapper.selectList(new LambdaQueryWrapper<PaperQuestion>()
                .eq(PaperQuestion::getPaperId, paperId)
                .orderByAsc(PaperQuestion::getSeq));
    }

    private Map<Long, Question> loadQuestions(List<PaperQuestion> pqs) {
        if (pqs.isEmpty()) {
            return Map.of();
        }
        return questionMapper.selectBatchIds(pqs.stream().map(PaperQuestion::getQuestionId).toList()).stream()
                .collect(Collectors.toMap(Question::getId, Function.identity()));
    }

    private List<AnswerRecord> records(Long studentId, Long paperId) {
        return answerMapper.selectList(new LambdaQueryWrapper<AnswerRecord>()
                .eq(AnswerRecord::getPaperId, paperId)
                .eq(AnswerRecord::getStudentId, studentId));
    }

    private static boolean isLive(Question q) {
        return q != null && q.getDeletedAt() == null;
    }

    private QuestionView toQuestionView(Question q, PaperQuestion pq) {
        return new QuestionView(q.getId(), pq.getSeq(), q.getType(), q.getStem(), wrongBook.parseOptions(q.getOptions()),
                q.getImageUrl(), pq.getScore());
    }
}
