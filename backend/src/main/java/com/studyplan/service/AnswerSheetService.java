package com.studyplan.service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.studyplan.common.BizException;
import com.studyplan.common.Texts;
import com.studyplan.dto.PracticeDtos.AnswerItem;
import com.studyplan.dto.PracticeDtos.QuestionView;
import com.studyplan.dto.PracticeDtos.ResultItem;
import com.studyplan.dto.PracticeDtos.ResultView;
import com.studyplan.entity.AnswerRecord;
import com.studyplan.entity.ClassMember;
import com.studyplan.entity.Paper;
import com.studyplan.entity.PaperQuestion;
import com.studyplan.entity.Question;
import com.studyplan.mapper.AnswerRecordMapper;
import com.studyplan.mapper.ClassMemberMapper;
import com.studyplan.mapper.PaperQuestionMapper;
import com.studyplan.mapper.QuestionMapper;
import com.studyplan.service.GradingService.Outcome;
import com.studyplan.service.GradingService.Verdict;

/**
 * 一张卷子（自主练习 PRACTICE 或布置的作业 HOMEWORK）的作答、判分与成绩展示，两种卷子共用同一套规则：
 * 客观题自动判分；主观题只记录作答并标记待批阅（grade_status=1，is_correct / score 为空），由教师批阅（UC-T-08）；
 * 答错 / 漏选的题进错题本（来源 EXAM）；已下架的题跳过不计分。
 */
@Service
public class AnswerSheetService {

    /** 单题作答时长上限 10 分钟，超出按上限记录（UC-S-02 业务规则） */
    static final int MAX_COST_MS = 10 * 60 * 1000;

    /** 一张卷子：试卷、按题号排序的题目关联、题目（含已下架的） */
    public record Sheet(Paper paper, List<PaperQuestion> pqs, Map<Long, Question> questions) {
    }

    private final PaperQuestionMapper pqMapper;
    private final QuestionMapper questionMapper;
    private final AnswerRecordMapper answerMapper;
    private final ClassMemberMapper classMemberMapper;
    private final GradingService grading;
    private final WrongBookService wrongBook;

    public AnswerSheetService(PaperQuestionMapper pqMapper, QuestionMapper questionMapper, AnswerRecordMapper answerMapper,
                              ClassMemberMapper classMemberMapper, GradingService grading, WrongBookService wrongBook) {
        this.pqMapper = pqMapper;
        this.questionMapper = questionMapper;
        this.answerMapper = answerMapper;
        this.classMemberMapper = classMemberMapper;
        this.grading = grading;
        this.wrongBook = wrongBook;
    }

    public Sheet load(Paper paper) {
        List<PaperQuestion> pqs = pqMapper.selectList(new LambdaQueryWrapper<PaperQuestion>()
                .eq(PaperQuestion::getPaperId, paper.getId())
                .orderByAsc(PaperQuestion::getSeq));
        Map<Long, Question> questions = pqs.isEmpty() ? Map.of() : questionMapper.selectBatchIds(
                        pqs.stream().map(PaperQuestion::getQuestionId).toList()).stream()
                .collect(Collectors.toMap(Question::getId, Function.identity()));
        return new Sheet(paper, pqs, questions);
    }

    public List<AnswerRecord> records(Long studentId, Long paperId) {
        return answerMapper.selectList(new LambdaQueryWrapper<AnswerRecord>()
                .eq(AnswerRecord::getPaperId, paperId)
                .eq(AnswerRecord::getStudentId, studentId));
    }

    /** 学生作答时看到的题目：不含答案与解析，跳过已下架的题 */
    public List<QuestionView> questionViews(Sheet sheet) {
        return sheet.pqs().stream()
                .filter(pq -> isLive(sheet.questions().get(pq.getQuestionId())))
                .map(pq -> {
                    Question q = sheet.questions().get(pq.getQuestionId());
                    return new QuestionView(q.getId(), pq.getSeq(), q.getType(), q.getStem(),
                            wrongBook.parseOptions(q.getOptions()), QuestionImageService.imageUrl(q), pq.getScore());
                })
                .toList();
    }

    /** 判分并写入作答记录；调用方负责事务与"只能提交一次"的校验 */
    public List<AnswerRecord> gradeAndSave(Long studentId, Sheet sheet, List<AnswerItem> answerItems, String batchNo,
                                           LocalDateTime now) {
        // 表字段精度为秒，先截断避免数据库舍入使刚提交的作答落入下一秒/下一统计周期。
        now = now.withNano(0);
        Map<Long, AnswerItem> answers = indexAnswers(answerItems, sheet.pqs());
        List<AnswerRecord> saved = new ArrayList<>();
        boolean wrongBookChanged = false;
        for (PaperQuestion pq : sheet.pqs()) {
            Question q = sheet.questions().get(pq.getQuestionId());
            if (!isLive(q)) {
                continue; // 题目已下架：跳过，不计入成绩（UC-S-02 E6）
            }
            AnswerItem item = answers.get(q.getId());
            String answer = item == null ? null : Texts.trimToNull(item.answer());
            Outcome outcome = grading.grade(q.getType(), q.getAnswer(), answer, pq.getScore());

            AnswerRecord r = new AnswerRecord();
            r.setStudentId(studentId);
            r.setPaperId(sheet.paper().getId());
            r.setQuestionId(q.getId());
            r.setAnswer(answer);
            r.setIsUncertain(item != null && Boolean.TRUE.equals(item.uncertain()) ? 1 : 0);
            r.setIsCorrect(outcome.isCorrect());
            r.setScore(outcome.score());
            r.setGradeStatus(outcome.verdict() == Verdict.PENDING ? 1 : 0);
            r.setGradedAt(outcome.verdict() == Verdict.PENDING ? null : now);
            r.setCostMs(item == null || item.costMs() == null ? null : Math.min(item.costMs(), MAX_COST_MS));
            r.setBatchNo(batchNo);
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
        // 教师成员名单上的"最近活跃"（UC-T-02 主流程第 4 步）
        classMemberMapper.update(null, new LambdaUpdateWrapper<ClassMember>()
                .eq(ClassMember::getStudentId, studentId)
                .set(ClassMember::getActiveAt, now));
        return saved;
    }

    public ResultView buildResult(Long studentId, Sheet sheet, List<AnswerRecord> records, boolean duplicate) {
        Map<Long, AnswerRecord> byQuestion = records.stream()
                .collect(Collectors.toMap(AnswerRecord::getQuestionId, Function.identity(), (a, b) -> a));
        Map<Long, Long> wrongIds = wrongBook.activeIdsByQuestion(studentId, new ArrayList<>(byQuestion.keySet()));
        int total = 0, score = 0, correct = 0, partial = 0, wrong = 0, unanswered = 0, pending = 0, removed = 0;
        List<ResultItem> items = new ArrayList<>();
        for (PaperQuestion pq : sheet.pqs()) {
            Question q = sheet.questions().get(pq.getQuestionId());
            AnswerRecord r = byQuestion.get(pq.getQuestionId());
            if (r == null) {
                removed++;
                items.add(new ResultItem(pq.getQuestionId(), pq.getSeq(), q == null ? null : q.getType(),
                        q == null ? null : q.getStem(), null, null, null, false, null, null, "REMOVED", null, pq.getScore(), null));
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
                case "GRADED" -> { }
                default -> pending++;
            }
            boolean inWrongBook = "WRONG".equals(verdict) || "PARTIAL".equals(verdict);
            items.add(new ResultItem(q.getId(), pq.getSeq(), q.getType(), q.getStem(), wrongBook.parseOptions(q.getOptions()),
                    QuestionImageService.imageUrl(q), r.getAnswer(), r.getIsUncertain() == 1, q.getAnswer(), q.getAnalysis(),
                    verdict, r.getScore(), pq.getScore(), inWrongBook ? wrongIds.get(q.getId()) : null));
        }
        return new ResultView(sheet.paper().getId(), total, score, correct, partial, wrong, unanswered, pending, removed,
                duplicate, items);
    }

    /** GRADED：主观题已由教师批阅（只有分数，不判对错） */
    static String verdictOf(AnswerRecord r) {
        if (r.getGradeStatus() != null && r.getGradeStatus() == 1) return "PENDING";
        if (r.getGradeStatus() != null && r.getGradeStatus() == 2) return "GRADED";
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

    static boolean isLive(Question q) {
        return q != null && q.getDeletedAt() == null;
    }
}
