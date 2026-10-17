package com.studyplan.controller;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.studyplan.common.ApiResponse;
import com.studyplan.dto.AssignmentDtos.AssignmentItem;
import com.studyplan.dto.AssignmentDtos.AssignmentView;
import com.studyplan.dto.PracticeDtos.ResultView;
import com.studyplan.dto.PracticeDtos.SubmitRequest;
import com.studyplan.security.RequireRole;
import com.studyplan.security.Role;
import com.studyplan.security.UserContext;
import com.studyplan.service.AssignmentService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

@Tag(name = "我的作业", description = "UC-S-12：查看待做作业、提交、查看批改")
@RestController
@RequestMapping("/api/student/assignments")
@RequireRole(Role.STUDENT)
public class StudentAssignmentController {

    private final AssignmentService assignmentService;

    public StudentAssignmentController(AssignmentService assignmentService) {
        this.assignmentService = assignmentService;
    }

    @Operation(summary = "我的作业列表", description = "待完成的在前，按截止时间排序；status：TODO / SUBMITTED / GRADED / OVERDUE / WITHDRAWN")
    @GetMapping
    public ApiResponse<List<AssignmentItem>> list() {
        return ApiResponse.ok(assignmentService.myAssignments(UserContext.userId()));
    }

    @Operation(summary = "作业详情", description = "可作答时返回题目（不含答案）；已提交时返回成绩与批改结果（主观题待批阅时显示参考答案）")
    @GetMapping("/{paperId}")
    public ApiResponse<AssignmentView> get(@PathVariable Long paperId) {
        return ApiResponse.ok(assignmentService.myAssignment(UserContext.userId(), paperId));
    }

    @Operation(summary = "提交作业",
            description = "只能提交一次，重复提交返回首次结果（duplicate=true）；判分规则同自主练习；已撤回返回 409 ASSIGNMENT_WITHDRAWN，"
                    + "过截止时间返回 409 DEADLINE_PASSED")
    @PostMapping("/{paperId}/submit")
    public ApiResponse<ResultView> submit(@PathVariable Long paperId, @Valid @RequestBody SubmitRequest req) {
        return ApiResponse.ok(assignmentService.submit(UserContext.userId(), paperId, req));
    }
}
