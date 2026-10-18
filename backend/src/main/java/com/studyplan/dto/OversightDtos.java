package com.studyplan.dto;

import java.time.LocalDateTime;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** 家长学习方案监督（UC-P-06）：学习提醒、向教师提建议。家长只读 + 提醒，不能修改计划（决策 D1）。 */
public final class OversightDtos {

    public static final int REMIND_MAX_LENGTH = 100;
    public static final int SUGGESTION_MAX_LENGTH = 400;

    private OversightDtos() {
    }

    /**
     * 设置一条学习提醒。target：CHILD 提醒孩子（默认）/ SELF 提醒自己 / BOTH 两边各一条。
     * content 可不填，用默认文案。
     */
    public record ReminderRequest(
            @NotNull(message = "请选择提醒时间") LocalDateTime remindAt,
            @Size(max = REMIND_MAX_LENGTH, message = "提醒内容不能超过 100 字") String content,
            @Pattern(regexp = "^(CHILD|SELF|BOTH)$", message = "提醒对象只能是 CHILD / SELF / BOTH") String target) {
    }

    /** 已设置的一条提醒；sent = 已到点送达，read = 接收方已读 */
    public record ReminderView(Long id, String target, LocalDateTime remindAt, String title, String content,
                               boolean sent, boolean read) {
    }

    public record SuggestionRequest(
            @NotNull(message = "请选择老师") Long teacherId,
            @NotBlank(message = "建议不能为空")
            @Size(max = SUGGESTION_MAX_LENGTH, message = "建议不能超过 400 字") String content) {
    }

    public record SuggestionResult(Long sessionId) {
    }
}
