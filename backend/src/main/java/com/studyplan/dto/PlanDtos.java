package com.studyplan.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** 学习方案与打卡（UC-S-09 / UC-S-10 / UC-P-06） */
public final class PlanDtos {

    private PlanDtos() {
    }

    public static final String MINUTES_MSG = "每日时长需在 10~120 分钟之间";

    public record PreviewRequest(
            @Min(value = 10, message = MINUTES_MSG) @Max(value = 120, message = MINUTES_MSG) Integer dailyMinutes) {
    }

    /** 学生微调后的任务（预览结果可增删改后整体提交） */
    public record TaskInput(
            @NotNull(message = "任务缺少日期") LocalDate planDate,
            @NotNull(message = "任务必须绑定知识点") Long kpId,
            @Pattern(regexp = "^(PRACTICE|REVIEW)$", message = "任务类型只能是 PRACTICE / REVIEW") String taskType,
            @Min(value = 0, message = "推荐题量需在 0~50 之间") @Max(value = 50, message = "推荐题量需在 0~50 之间") Integer questionCnt) {
    }

    /**
     * 保存方案。tasks 为空表示直接采用系统生成的方案；不为空表示学生微调后的版本（creatorType=MANUAL）。
     * 已有进行中的方案时返回 409 PLAN_EXISTS，确认后带 replaceExisting=true 重试（旧方案标记为已放弃，E4）。
     */
    public record SaveRequest(
            @Min(value = 10, message = MINUTES_MSG) @Max(value = 120, message = MINUTES_MSG) Integer dailyMinutes,
            @Size(max = 255, message = "方案目标不能超过 255 个字符") String goal,
            @Size(max = 28, message = "一周最多 28 个任务") List<@Valid TaskInput> tasks,
            boolean replaceExisting) {
    }

    public record AdjustmentTarget(Long clazzId, Long studentId, Long planId) {}

    public record ReviewCard(Long taskId, Long planId, Long kpId, String kpName, String chapter,
                             List<WrongBookDtos.WrongDetail> examples) {}

    public record KpRef(Long kpId, String kpName) {
    }

    /** status：0 未开始 / 1 进行中 / 2 已完成 */
    public record TaskView(Long id, LocalDate planDate, int seqNo, Long kpId, String kpName, Long subjectId,
                           String subjectName, String taskType, int questionCnt, int doneCnt, int status,
                           boolean deferred, boolean checkedInToday) {
    }

    /**
     * id 为 null 表示这是未保存的预览。status：1 进行中 / 2 已完成 / 0 已放弃。
     * completionRate = 已完成任务 / 全部任务 × 100。deferredKps：弱项超过上限时顺延到下周的知识点（E2）。
     */
    public record PlanView(Long id, String period, LocalDate startDate, LocalDate endDate, String goal,
                           int dailyMinutes, String creatorType, Integer status, String statusText,
                           List<KpRef> deferredKps, String deferredMessage, String adjustRequest,
                           int totalTasks, int completedTasks, BigDecimal completionRate,
                           int questionTotal, int questionDone, LocalDate today, List<TaskView> tasks,
                           LocalDateTime createdAt, String adjustReply, LocalDateTime adjustRequestedAt,
                           LocalDateTime adjustRepliedAt) {
    }

    public record PlanSummary(Long id, String period, String goal, Integer status, String statusText,
                              BigDecimal completionRate, LocalDateTime createdAt) {
    }

    /** 打卡：同一任务同一天重复打卡会覆盖当天的记录 */
    public record CheckinRequest(
            @NotNull(message = "请填写完成题量")
            @Min(value = 0, message = "完成题量需在 0~50 之间") @Max(value = 50, message = "完成题量需在 0~50 之间") Integer doneCnt,
            @Min(value = 0, message = "用时需在 0~300 分钟之间") @Max(value = 300, message = "用时需在 0~300 分钟之间") Integer costMin,
            @Size(max = 255, message = "备注不能超过 255 个字符") String remark) {
    }

    public record CheckinResult(Long taskId, int taskStatus, int doneCnt, int questionCnt, int planStatus,
                                BigDecimal planCompletionRate) {
    }

    public record AdjustRequest(
            @NotBlank(message = "请填写调整申请内容") @Size(max = 512, message = "调整申请不能超过 512 个字符") String content) {
    }

    public record AdjustReply(
            @NotBlank @Size(max = 512) String content,
            @NotNull LocalDateTime requestedAt) {
    }

    /** 教师只接收学生主动提交的申请与回复，避免返回跨学科的完整私人方案。 */
    public record AdjustmentView(Long id, String adjustRequest, LocalDateTime adjustRequestedAt,
                                 String adjustReply, LocalDateTime adjustRepliedAt, Integer status) {
    }
}
