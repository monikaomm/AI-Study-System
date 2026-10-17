package com.studyplan.controller;

import java.util.List;

import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.studyplan.common.ApiResponse;
import com.studyplan.dto.ClassDtos.ClassView;
import com.studyplan.dto.ClassDtos.ClassWeakPoint;
import com.studyplan.dto.ClassDtos.CreateClassRequest;
import com.studyplan.dto.ClassDtos.JoinRequestView;
import com.studyplan.dto.ClassDtos.MemberView;
import com.studyplan.dto.ClassDtos.RejectRequest;
import com.studyplan.security.RequireRole;
import com.studyplan.security.Role;
import com.studyplan.security.UserContext;
import com.studyplan.service.ClassService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;

@Tag(name = "教师端 · 班级管理", description = "UC-T-02：创建班级、邀请码、成员、加入申请。非本人班级与不存在的班级一律 403（S6）")
@RestController
@RequestMapping("/api/teacher/classes")
@RequireRole(Role.TEACHER)
public class TeacherClassController {

    private final ClassService classService;

    public TeacherClassController(ClassService classService) {
        this.classService = classService;
    }

    @Operation(summary = "创建班级", description = "名称 1~20 字；同名班级允许创建，返回 warning=已存在同名班级；自动生成 6 位邀请码")
    @PostMapping
    public ApiResponse<ClassView> create(@Valid @RequestBody CreateClassRequest req) {
        return ApiResponse.ok(classService.create(UserContext.userId(), req));
    }

    @Operation(summary = "我的班级")
    @GetMapping
    public ApiResponse<List<ClassView>> myClasses() {
        return ApiResponse.ok(classService.myClasses(UserContext.userId()));
    }

    @Operation(summary = "班级详情")
    @GetMapping("/{id}")
    public ApiResponse<ClassView> detail(@PathVariable Long id) {
        return ApiResponse.ok(classService.detail(UserContext.userId(), id));
    }

    @Operation(summary = "重置邀请码", description = "旧邀请码立即失效")
    @PostMapping("/{id}/invite-code/reset")
    public ApiResponse<ClassView> resetInviteCode(@PathVariable Long id) {
        return ApiResponse.ok(classService.resetInviteCode(UserContext.userId(), id));
    }

    @Operation(summary = "成员名单", description = "姓名、错题数、最近活跃")
    @GetMapping("/{id}/members")
    public ApiResponse<List<MemberView>> members(@PathVariable Long id) {
        return ApiResponse.ok(classService.members(UserContext.userId(), id));
    }

    @Operation(summary = "移除成员", description = "需二次确认：未带 confirm=true 返回 409 CONFIRM_REQUIRED；只解除班级归属，学生的错题与作答全部保留")
    @DeleteMapping("/{id}/members/{studentId}")
    public ApiResponse<Void> removeMember(@PathVariable Long id, @PathVariable Long studentId,
                                          @RequestParam(defaultValue = "false") boolean confirm) {
        classService.removeMember(UserContext.userId(), id, studentId, confirm);
        return ApiResponse.ok();
    }

    @Operation(summary = "加入申请列表", description = "status 默认 PENDING（待确认）；传 ALL 返回全部")
    @GetMapping("/{id}/join-requests")
    public ApiResponse<List<JoinRequestView>> joinRequests(
            @PathVariable Long id,
            @RequestParam(defaultValue = "PENDING")
            @Pattern(regexp = "^(PENDING|APPROVED|REJECTED|ALL)$", message = "状态不正确") String status) {
        return ApiResponse.ok(classService.joinRequests(UserContext.userId(), id, "ALL".equals(status) ? null : status));
    }

    @Operation(summary = "通过加入申请")
    @PostMapping("/{id}/join-requests/{requestId}/approve")
    public ApiResponse<JoinRequestView> approve(@PathVariable Long id, @PathVariable Long requestId) {
        return ApiResponse.ok(classService.approve(UserContext.userId(), id, requestId));
    }

    @Operation(summary = "拒绝加入申请")
    @PostMapping("/{id}/join-requests/{requestId}/reject")
    public ApiResponse<JoinRequestView> reject(@PathVariable Long id, @PathVariable Long requestId,
                                               @Valid @RequestBody(required = false) RejectRequest req) {
        return ApiResponse.ok(classService.reject(UserContext.userId(), id, requestId, req == null ? null : req.reason()));
    }

    @Operation(summary = "班级弱项", description = "成员中把该知识点列为弱项的人数，组卷时可一键带入（UC-T-06 主流程第 1 步）")
    @GetMapping("/{id}/weak-points")
    public ApiResponse<List<ClassWeakPoint>> weakPoints(@PathVariable Long id) {
        return ApiResponse.ok(classService.classWeakPoints(UserContext.userId(), id));
    }
}
