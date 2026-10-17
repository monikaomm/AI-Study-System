package com.studyplan.controller;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.studyplan.common.ApiResponse;
import com.studyplan.dto.ClassDtos.JoinRequest;
import com.studyplan.dto.ClassDtos.JoinResult;
import com.studyplan.dto.ClassDtos.MyClassView;
import com.studyplan.security.RequireRole;
import com.studyplan.security.Role;
import com.studyplan.security.UserContext;
import com.studyplan.service.ClassService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

@Tag(name = "加入班级", description = "UC-S-11：输入班级邀请码、等待教师确认")
@RestController
@RequestMapping("/api/student/classes")
@RequireRole(Role.STUDENT)
public class StudentClassController {

    private final ClassService classService;

    public StudentClassController(ClassService classService) {
        this.classService = classService;
    }

    @Operation(summary = "凭邀请码申请加入班级",
            description = "邀请码 6 位字母或数字；无效返回 400 邀请码无效；已在班级 / 已在审核中幂等返回 status=MEMBER / PENDING")
    @PostMapping("/join")
    public ApiResponse<JoinResult> join(@Valid @RequestBody JoinRequest req) {
        return ApiResponse.ok(classService.join(UserContext.userId(), req.inviteCode()));
    }

    @Operation(summary = "我的班级", description = "已加入的班级与待确认 / 被拒绝的申请")
    @GetMapping
    public ApiResponse<List<MyClassView>> myClasses() {
        return ApiResponse.ok(classService.studentClasses(UserContext.userId()));
    }
}
