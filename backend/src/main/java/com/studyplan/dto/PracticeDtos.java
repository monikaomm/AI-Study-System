package com.studyplan.dto;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** 做题（UC-S-02） */
public final class PracticeDtos {

    private PracticeDtos() {
    }

    /**
     * 开始一次练习。kpId 为空表示整个科目；选章节会包含其下小节的题。
     * 题库不足时先返回 409 INSUFFICIENT_QUESTIONS（data = 可用题数），前端确认后带 allowFewer=true 重试（E1）。
     */
    public record StartRequest(
            @NotNull(message = "请选择科目") Long subjectId,
            Long kpId,
            @NotNull(message = "请选择题量")
            @Min(value = 1, message = "题量需在 1~50 之间") @Max(value = 50, message = "题量需在 1~50 之间") Integer count,
            Boolean allowFewer) {
    }

    /** 题目不含答案与解析 */
    public record QuestionView(Long questionId, int seq, String type, String stem, List<String> options,
                               String imageUrl, int score) {
    }

    /** submitted=true 时 questions 为空，result 为判分结果 */
    public record PaperView(Long paperId, String title, int questionCount, int totalScore, boolean submitted,
                            List<QuestionView> questions, ResultView result) {
    }

    /**
     * batchNo：前端每次进入提交页生成一个（如 UUID），断网重试时沿用同一个，用于幂等（E3/E4）。
     * answers 可以缺题（未作答，E2 由前端二次确认）。
     */
    public record SubmitRequest(
            @NotBlank(message = "缺少提交批次号")
            @Size(max = 40, message = "提交批次号过长")
            @Pattern(regexp = "^[A-Za-z0-9_-]+$", message = "提交批次号格式不正确") String batchNo,
            @NotNull(message = "缺少作答内容") @Size(max = 50, message = "作答数量超出题量") List<@Valid AnswerItem> answers) {
    }

    public record AnswerItem(
            @NotNull(message = "缺少题目 id") Long questionId,
            @Size(max = 512, message = "答案不能超过 512 个字符") String answer,
            Boolean uncertain,
            @Min(value = 0, message = "作答耗时不能为负") Integer costMs) {
    }

    /**
     * verdict：CORRECT 正确 / PARTIAL 多选漏选得半分 / WRONG 错误 / UNANSWERED 未作答 /
     * PENDING 主观题待批阅 / GRADED 主观题已由教师批阅（只有分数，不判对错）/ REMOVED 题目已下架，不计分（E6）。
     * wrongQuestionId：答错或漏选的题在错题本中的 id。
     */
    public record ResultItem(Long questionId, int seq, String type, String stem, List<String> options, String imageUrl,
                             String yourAnswer, boolean uncertain, String correctAnswer, String analysis,
                             String verdict, Integer score, int fullScore, Long wrongQuestionId) {
    }

    /**
     * totalScore 不含已下架题；score 不含待批阅的主观题。
     * duplicate=true 表示这次是重复提交，返回的是首次提交的结果（E4）。
     */
    public record ResultView(Long paperId, int totalScore, int score, int correctCount, int partialCount,
                             int wrongCount, int unansweredCount, int pendingCount, int removedCount,
                             boolean duplicate, List<ResultItem> items) {
    }
}
