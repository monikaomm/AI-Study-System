package com.studyplan.controller;

import java.util.List;

import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.studyplan.common.ApiResponse;
import com.studyplan.dto.OversightDtos.ReminderRequest;
import com.studyplan.dto.OversightDtos.ReminderView;
import com.studyplan.dto.OversightDtos.SuggestionRequest;
import com.studyplan.dto.OversightDtos.SuggestionResult;
import com.studyplan.security.RequireRole;
import com.studyplan.security.Role;
import com.studyplan.security.UserContext;
import com.studyplan.service.ParentAccessService;
import com.studyplan.service.ParentAccessService.Scope;
import com.studyplan.service.PlanOversightService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

/**
 * 家长学习方案监督（UC-P-06）：只读 + 提醒 + 向教师提建议。没有任何修改计划的接口，
 * 家长调用学生端的方案写接口一律 403（E3，决策 D1）。查看计划见 {@link ParentChildController#plan}。
 * 全部要求已绑定该孩子且孩子开放了"学习方案"（UC-C-07）。
 */
@Tag(name = "家长端 · 学习方案监督", description = "UC-P-06 设置学习提醒、向教师提建议")
@RestController
@RequestMapping("/api/parent/children/{studentId}")
@RequireRole(Role.PARENT)
public class ParentOversightController {

    private final ParentAccessService access;
    private final PlanOversightService oversight;

    public ParentOversightController(ParentAccessService access, PlanOversightService oversight) {
        this.access = access;
        this.oversight = oversight;
    }

    @Operation(summary = "我给孩子设置的学习提醒", description = "含已送达的，按提醒时间倒序，最多 50 条")
    @GetMapping("/reminders")
    public ApiResponse<List<ReminderView>> reminders(@PathVariable Long studentId) {
        access.requireChild(UserContext.userId(), studentId, Scope.plan);
        return ApiResponse.ok(oversight.reminders(UserContext.userId(), studentId));
    }

    @Operation(summary = "设置学习提醒",
            description = "到点出现在孩子（和 / 或自己）的消息中心；时间须晚于现在（E2，400 REMIND_IN_PAST）且在 30 天内")
    @PostMapping("/reminders")
    public ApiResponse<List<ReminderView>> addReminder(@PathVariable Long studentId, @Valid @RequestBody ReminderRequest req) {
        access.requireChild(UserContext.userId(), studentId, Scope.plan);
        return ApiResponse.ok(oversight.addReminder(UserContext.userId(), studentId, req));
    }

    @Operation(summary = "撤回还没送达的提醒", description = "已送达 409 ALREADY_SENT；别人的与不存在的同样 403")
    @DeleteMapping("/reminders/{id}")
    public ApiResponse<Void> cancelReminder(@PathVariable Long studentId, @PathVariable Long id) {
        access.requireChild(UserContext.userId(), studentId, Scope.plan);
        oversight.cancelReminder(UserContext.userId(), studentId, id);
        return ApiResponse.ok();
    }

    @Operation(summary = "就学习计划向任课教师提建议",
            description = "以私聊消息发给孩子的任课老师，自动附上方案完成情况与学情卡片；老师不教这个孩子 403")
    @PostMapping("/plan-suggestions")
    public ApiResponse<SuggestionResult> suggest(@PathVariable Long studentId, @Valid @RequestBody SuggestionRequest req) {
        access.requireChild(UserContext.userId(), studentId, Scope.plan);
        return ApiResponse.ok(new SuggestionResult(
                oversight.suggest(UserContext.userId(), studentId, req.teacherId(), req.content())));
    }
}
