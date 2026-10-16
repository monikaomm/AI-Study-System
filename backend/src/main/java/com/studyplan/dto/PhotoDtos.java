package com.studyplan.dto;

import java.time.LocalDateTime;
import java.util.List;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** 拍照录题（UC-S-05） */
public final class PhotoDtos {

    private PhotoDtos() {
    }

    /**
     * 识别草稿（未确认，不在错题本里）。status：
     * RECOGNIZED 已识别，请核对 / NO_TEXT 未识别到文字 / RETRY_QUEUED 识别服务繁忙，已进重试队列 / FAILED 多次重试仍失败。
     * 后三种都可以直接手动录入题干后确认。duplicateOfId：疑似与错题本中这条重复（E5）。
     */
    public record DraftView(Long draftId, Long fileId, String imageUrl, String originalName, String status,
                            String message, String stem, Long subjectId, String subjectName, Long kpId, String kpName,
                            String questionType, String correctAnswer, Long matchedQuestionId, Long duplicateOfId,
                            LocalDateTime uploadedAt) {
    }

    public record UploadResult(String batchId, List<DraftView> drafts) {
    }

    /** 确认入库。mergeIntoId 不为空时并入错题本中已有的那条（E5 选择合并），否则新增 */
    public record ConfirmRequest(
            @NotBlank(message = "请填写题干") @Size(max = 2000, message = "题干不能超过 2000 字") String stem,
            @NotNull(message = "请选择科目") Long subjectId,
            Long kpId,
            @NotBlank(message = "请选择题型")
            @Pattern(regexp = "^(CHOICE|MULTI|FILL|SUBJECTIVE)$", message = "题型不正确") String questionType,
            @Size(max = 512, message = "我的答案不能超过 512 个字符") String myAnswer,
            @Size(max = 512, message = "正确答案不能超过 512 个字符") String correctAnswer,
            @Pattern(regexp = WrongBookDtos.REASON_REGEX, message = WrongBookDtos.REASON_MSG) String wrongReason,
            Long mergeIntoId) {
    }
}
