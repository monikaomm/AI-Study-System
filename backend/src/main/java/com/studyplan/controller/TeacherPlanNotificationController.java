package com.studyplan.controller;

import org.springframework.web.bind.annotation.*;
import com.studyplan.common.ApiResponse;
import com.studyplan.dto.PlanDtos.AdjustmentTarget;
import com.studyplan.security.*;
import com.studyplan.service.PlanService;

@RestController
@RequireRole(Role.TEACHER)
@RequestMapping("/api/teacher/plan-adjustments")
public class TeacherPlanNotificationController {
    private final PlanService plans;
    public TeacherPlanNotificationController(PlanService plans) { this.plans = plans; }

    @GetMapping("/{planId}/target")
    public ApiResponse<AdjustmentTarget> target(@PathVariable Long planId) {
        return ApiResponse.ok(plans.adjustmentTarget(UserContext.userId(), planId));
    }
}
