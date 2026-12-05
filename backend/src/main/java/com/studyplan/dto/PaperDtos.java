package com.studyplan.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** 智能组卷（UC-T-06）与试卷编辑 */
public final class PaperDtos {

    private PaperDtos() {
    }

    public static final String COUNT_MSG = "题量需在 1~50 之间";

    /**
     * difficulty：难度级别（1~5）→ 百分比，总和必须正好 100，如 {"2":40,"3":60}。
     * 三个 allow* 对应 E1 题目不足时的三个选项：降低难度 / 减少题量 / 允许跨知识点补充。
     */
    public record GenerateRequest(
            @NotNull(message = "请选择班级") Long clazzId,
            @Size(max = 64, message = "试卷标题不能超过 64 个字符") String title,
            @NotEmpty(message = "请选择知识点") @Size(max = 20, message = "最多选择 20 个知识点") List<@NotNull Long> kpIds,
            @NotNull(message = COUNT_MSG) @Min(value = 1, message = COUNT_MSG) @Max(value = 50, message = COUNT_MSG) Integer count,
            @NotEmpty(message = "请设置难度分布") Map<Integer, Integer> difficulty,
            boolean allowLowerDifficulty,
            boolean allowFewer,
            boolean allowCrossKp) {
    }

    /** 教师看到的题目：含答案、解析、难度、知识点、分值 */
    public record PaperQuestionView(Long questionId, int seq, String type, String stem, List<String> options, String imageUrl,
                                    String answer, String analysis, Integer difficulty, Long kpId, String kpName,
                                    int score, String source) {
    }

    /**
     * status：0 草稿 / 1 已发布 / 2 已撤回。version：编辑时原样带回，用于并发修改检测（E5）。
     * kpCoverage / partial / notice 只在刚生成时返回：覆盖率、是否因超时只抽到部分（E4）、补题说明。
     */
    public record PaperDetail(Long id, String title, Long clazzId, String className, int status, String statusText,
                              int totalScore, int questionCount, String version, BigDecimal kpCoverage, boolean partial,
                              String notice, LocalDateTime deadline, LocalDateTime publishAt, LocalDateTime withdrawAt,
                              int studentTotal, int submitCount, List<PaperQuestionView> questions) {
    }

    public record PaperSummary(Long id, String title, Long clazzId, String className, int status, String statusText,
                               int questionCount, LocalDateTime deadline, int studentTotal, int submitCount,
                               LocalDateTime updateTime) {
    }

    public record VersionRequest(@NotBlank(message = "缺少试卷版本号，请刷新后重试") String version) {
    }

    public record AddQuestionRequest(@NotNull(message = "请选择题目") Long questionId,
                                     @NotBlank(message = "缺少试卷版本号，请刷新后重试") String version) {
    }

    public record RenameRequest(@NotBlank(message = "请填写试卷标题") @Size(max = 64, message = "试卷标题不能超过 64 个字符") String title,
                                @NotBlank(message = "缺少试卷版本号，请刷新后重试") String version) {
    }
}
