package com.studyplan.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import com.studyplan.dto.PracticeDtos.QuestionView;
import com.studyplan.dto.PracticeDtos.ResultView;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/** 分层布置作业（UC-T-07）、我的作业（UC-S-12）、作业批改与讲评（UC-T-08） */
public final class AssignmentDtos {

    private AssignmentDtos() {
    }

    /**
     * 发布作业。deadline 精确到分钟（秒必须为 0），必须晚于当前时间；
     * layers：BASIC 基础 / PLUS 提升 / CHALLENGE 挑战 → 学生 id 列表；有层未选学生时需 confirmEmptyLayers=true（E2）。
     * autoLayered=true 表示分层来自"按学情自动分层"建议（记录为 assign_type=AUTO）。
     */
    public record PublishRequest(
            @NotNull(message = "请设置截止时间") LocalDateTime deadline,
            @NotNull(message = "请选择学生") Map<String, List<Long>> layers,
            boolean autoLayered,
            boolean confirmEmptyLayers) {
    }

    /** newlyAssigned：本次新布置的学生数；alreadyAssigned：之前已布置过、本次不重复发送的学生数（E4） */
    public record PublishResult(Long paperId, int newlyAssigned, int alreadyAssigned, int studentTotal,
                                List<String> skippedLayers, LocalDateTime deadline, String message) {
    }

    /** correctRate：该生全部作答的正确率（%），没有作答记录时为 null */
    public record LayerStudent(Long studentId, String name, BigDecimal correctRate, int answered) {
    }

    public record LayerSuggestion(Map<String, List<LayerStudent>> layers, String rule) {
    }

    /** status：TODO 待完成 / SUBMITTED 已提交待批阅 / GRADED 已批改 / OVERDUE 已过期未提交 / WITHDRAWN 已撤回 */
    public record AssignmentItem(Long paperId, String title, String className, String layer, LocalDateTime deadline,
                                 String status, String statusText, Integer score, int totalScore, int questionCount,
                                 LocalDateTime submitAt) {
    }

    /** 未提交且可作答时 questions 有值；已提交时 result 有值（主观题待批阅时显示参考答案、得分为空） */
    public record AssignmentView(AssignmentItem assignment, List<QuestionView> questions, ResultView result) {
    }

    /** submitStatus：0 未提交 / 1 已提交（有主观题待批阅）/ 2 已批阅 */
    public record SubmissionItem(Long studentId, String name, String layer, int submitStatus, String submitStatusText,
                                 LocalDateTime submitAt, Integer score, int pendingCount) {
    }

    public record SubmissionSummary(Long paperId, String title, int status, int assigned, int submitted, int graded,
                                    int notSubmitted, List<SubmissionItem> items) {
    }

    /** 主观题批阅队列中的一条作答；gradeStatus：1 待批阅 / 2 已批阅 */
    public record GradingItem(Long answerId, Long studentId, String studentName, Long questionId, int seq, String stem,
                              String imageUrl, String referenceAnswer, String studentAnswer, int fullScore, int gradeStatus,
                              Integer score, LocalDateTime gradedAt) {
    }

    public record GradeRequest(@NotNull(message = "请填写得分") @Min(value = 0, message = "得分不能为负") Integer score) {
    }

    public record AnswerCount(String answer, int count) {
    }

    /**
     * 讲评清单中的一题：客观题给出正确率与高频错误答案；主观题给出已批阅人数与平均分。
     * 按正确率从低到高排序（主观题排在后面），便于先讲错得多的题。
     */
    public record ReviewItem(Long questionId, int seq, String type, String stem, String imageUrl, String referenceAnswer,
                             int attempts, int correctCount, BigDecimal correctRate, int gradedCount, BigDecimal avgScore,
                             int pendingCount, List<AnswerCount> commonWrongAnswers) {
    }

    public record ReviewView(Long paperId, String title, int submitted, List<ReviewItem> items) {
    }
}
