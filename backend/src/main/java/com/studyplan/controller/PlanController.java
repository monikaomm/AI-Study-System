package com.studyplan.controller;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.studyplan.common.ApiResponse;
import com.studyplan.dto.PlanDtos.AdjustRequest;
import com.studyplan.dto.PlanDtos.CheckinRequest;
import com.studyplan.dto.PlanDtos.CheckinResult;
import com.studyplan.dto.PlanDtos.PlanSummary;
import com.studyplan.dto.PlanDtos.PlanView;
import com.studyplan.dto.PlanDtos.PreviewRequest;
import com.studyplan.dto.PlanDtos.SaveRequest;
import com.studyplan.dto.PracticeDtos.PaperView;
import com.studyplan.security.RequireRole;
import com.studyplan.security.Role;
import com.studyplan.security.UserContext;
import com.studyplan.service.PlanService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

@Tag(name = "学习方案与打卡", description = "UC-S-09 生成 / 查看个性化学习方案；UC-S-10 执行计划与打卡")
@RestController
@RequestMapping("/api/student")
@RequireRole(Role.STUDENT)
public class PlanController {

    private final PlanService planService;

    public PlanController(PlanService planService) {
        this.planService = planService;
    }

    @Operation(summary = "预览系统生成的方案（不保存）",
            description = "取弱项 TOP 7 排 7 天任务；每日时长 10~120 分钟（默认 30）。没有弱项返回 400 NO_WEAKNESS")
    @PostMapping("/plans/preview")
    public ApiResponse<PlanView> preview(@Valid @RequestBody PreviewRequest req) {
        return ApiResponse.ok(planService.preview(UserContext.userId(), req.dailyMinutes()));
    }

    @Operation(summary = "保存方案",
            description = "tasks 不传则采用系统生成的方案，传入则为学生微调后的版本；已有进行中的方案返回 409 PLAN_EXISTS，"
                    + "确认后带 replaceExisting=true 重试")
    @PostMapping("/plans")
    public ApiResponse<PlanView> save(@Valid @RequestBody SaveRequest req) {
        return ApiResponse.ok(planService.save(UserContext.userId(), req));
    }

    @Operation(summary = "当前进行中的方案", description = "没有时 data 为 null")
    @GetMapping("/plans/current")
    public ApiResponse<PlanView> current() {
        return ApiResponse.ok(planService.current(UserContext.userId()));
    }

    @Operation(summary = "历史方案")
    @GetMapping("/plans")
    public ApiResponse<List<PlanSummary>> history() {
        return ApiResponse.ok(planService.history(UserContext.userId()));
    }

    @Operation(summary = "方案详情")
    @GetMapping("/plans/{id}")
    public ApiResponse<PlanView> get(@PathVariable Long id) {
        return ApiResponse.ok(planService.get(UserContext.userId(), id));
    }

    @Operation(summary = "放弃方案")
    @PostMapping("/plans/{id}/abandon")
    public ApiResponse<Void> abandon(@PathVariable Long id) {
        planService.abandon(UserContext.userId(), id);
        return ApiResponse.ok();
    }

    @Operation(summary = "提交方案调整申请")
    @PostMapping("/plans/{id}/adjust-request")
    public ApiResponse<PlanView> adjust(@PathVariable Long id, @Valid @RequestBody AdjustRequest req) {
        return ApiResponse.ok(planService.requestAdjustment(UserContext.userId(), id, req.content()));
    }

    @GetMapping("/plan-tasks/{taskId}/review")
    public ApiResponse<com.studyplan.dto.PlanDtos.ReviewCard> review(@PathVariable Long taskId) {
        return ApiResponse.ok(planService.reviewCard(UserContext.userId(), taskId));
    }

    @Operation(summary = "任务打卡", description = "日期已到的任务才能打卡；同一天重复打卡覆盖当天记录；全部任务完成后方案自动完成")
    @PostMapping("/plan-tasks/{taskId}/checkin")
    public ApiResponse<CheckinResult> checkin(@PathVariable Long taskId, @Valid @RequestBody CheckinRequest req) {
        return ApiResponse.ok(planService.checkin(UserContext.userId(), taskId, req));
    }

    @Operation(summary = "按任务开始练习", description = "抽该知识点的题，题量为任务推荐题量；复习任务不需要做题")
    @PostMapping("/plan-tasks/{taskId}/practice")
    public ApiResponse<PaperView> practice(@PathVariable Long taskId) {
        return ApiResponse.ok(planService.startTaskPractice(UserContext.userId(), taskId));
    }
}
