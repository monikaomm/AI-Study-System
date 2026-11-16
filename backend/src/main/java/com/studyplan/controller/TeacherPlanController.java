package com.studyplan.controller;

import org.springframework.web.bind.annotation.*;
import com.studyplan.common.ApiResponse;
import com.studyplan.dto.PlanDtos.AdjustReply;
import com.studyplan.dto.PlanDtos.AdjustmentView;
import com.studyplan.security.RequireRole;
import com.studyplan.security.Role;
import com.studyplan.security.UserContext;
import com.studyplan.service.PlanService;
import jakarta.validation.Valid;

@RestController
@RequireRole(Role.TEACHER)
@RequestMapping("/api/teacher/classes/{clazzId}/students/{studentId}/plan")
public class TeacherPlanController {
    private final PlanService plans;

    public TeacherPlanController(PlanService plans) { this.plans = plans; }

    @GetMapping
    public ApiResponse<AdjustmentView> current(@PathVariable Long clazzId, @PathVariable Long studentId, @RequestParam(required = false) Long planId) {
        return ApiResponse.ok(plans.teacherPlan(UserContext.userId(), clazzId, studentId, planId));
    }

    @PostMapping("/{planId}/adjust-reply")
    public ApiResponse<AdjustmentView> reply(@PathVariable Long clazzId, @PathVariable Long studentId,
                                      @PathVariable Long planId, @Valid @RequestBody AdjustReply request) {
        return ApiResponse.ok(plans.replyAdjustment(UserContext.userId(), clazzId, studentId, planId,
                request.content(), request.requestedAt()));
    }
}
