package com.studyplan.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** 错题本（UC-S-04） */
public final class WrongBookDtos {

    private WrongBookDtos() {
    }

    public static final String REASON_REGEX = "^(概念不清|计算失误|审题错误|其他)$";
    public static final String REASON_MSG = "错因只能是：概念不清 / 计算失误 / 审题错误 / 其他";

    /** 列表项；hasImage 表示有原图（拍照录题），原图通过 /api/files/{fileId} 访问 */
    public record WrongItem(Long id, String stem, Long subjectId, String subjectName, String questionType,
                            String chapter, Long kpId, String kpName, String source, Integer masteryStatus,
                            BigDecimal mastery, Integer repeatCount, String wrongReason, LocalDateTime firstAt,
                            boolean hasImage) {
    }

    /** questionRemoved：原题已下架，只能看题干快照（E5） */
    public record WrongDetail(Long id, String stem, List<String> options, String myAnswer, String correctAnswer,
                              String analysis, boolean questionRemoved, Long questionId, Long subjectId,
                              String subjectName, String questionType, String chapter, Long kpId, String kpName,
                              String source, String imageUrl, String wrongReason, BigDecimal mastery,
                              Integer masteryStatus, Integer repeatCount, LocalDateTime firstAt,
                              LocalDateTime lastReviewAt, Long mergedFromId) {
    }

    public record SubjectCount(Long subjectId, String subjectName, int cnt) {
    }

    public record CategoryCount(Long subjectId, String subjectName, String type, String chapter, int cnt) {
    }

    /** 错题本顶部统计：按科目合计 + 科目 × 题型 × 章节明细（UC-S-08 弱项分析的输入） */
    public record Stats(int total, List<SubjectCount> bySubject, List<CategoryCount> categories) {
    }

    public record TrashItem(Long id, String stem, String subjectName, String questionType, LocalDateTime deletedAt,
                            LocalDateTime restoreDeadline) {
    }

    public record ReasonRequest(
            @NotBlank(message = "请选择错因") @Pattern(regexp = REASON_REGEX, message = REASON_MSG) String wrongReason) {
    }

    public record KnowledgePointRequest(@NotNull(message = "请选择知识点") Long kpId) {
    }

    public record BatchDeleteRequest(
            @NotEmpty(message = "请选择要删除的错题")
            @Size(max = 50, message = "单次最多删除 50 条") List<@NotNull Long> ids) {
    }

    public record BatchDeleteResult(int deleted) {
    }

    /** 把 sourceId 合并进 targetId；题干差异较大时需 confirm=true（E4） */
    public record MergeRequest(@NotNull(message = "缺少保留的错题") Long targetId,
                               @NotNull(message = "缺少被合并的错题") Long sourceId,
                               boolean confirm) {
    }
}
