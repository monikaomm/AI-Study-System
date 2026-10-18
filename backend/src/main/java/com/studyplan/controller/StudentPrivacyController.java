package com.studyplan.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.studyplan.common.ApiResponse;
import com.studyplan.dto.AccountDtos.ParentPrivacyRequest;
import com.studyplan.dto.AccountDtos.PrivacyView;
import com.studyplan.dto.AccountDtos.Scope;
import com.studyplan.security.RequireRole;
import com.studyplan.security.Role;
import com.studyplan.security.UserContext;
import com.studyplan.service.PrivacyService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

@Tag(name = "设置与隐私", description = "UC-C-07：学生决定家长能看哪几部分学情（错题 / 学情报告 / 学习方案 / 答疑记录）；默认全部开放")
@RestController
@RequestMapping("/api/student/privacy")
@RequireRole(Role.STUDENT)
public class StudentPrivacyController {

    private final PrivacyService privacy;

    public StudentPrivacyController(PrivacyService privacy) {
        this.privacy = privacy;
    }

    @Operation(summary = "可见范围", description = "默认设置 + 每位已绑定家长实际生效的范围（followDefault 表示跟随默认）")
    @GetMapping
    public ApiResponse<PrivacyView> view() {
        return ApiResponse.ok(privacy.view(UserContext.userId()));
    }

    @Operation(summary = "改默认设置", description = "对所有跟随默认的家长立即生效；关掉的部分家长端返回 403 SCOPE_HIDDEN")
    @PutMapping("/default")
    public ApiResponse<PrivacyView> setDefault(@Valid @RequestBody Scope scope) {
        return ApiResponse.ok(privacy.setDefault(UserContext.userId(), scope));
    }

    @Operation(summary = "对某位家长单独设置", description = "只能改自己已绑定的家长，否则 403；followDefault=true 改回跟随默认；收紧范围时通知这位家长")
    @PutMapping("/parents/{bindingId}")
    public ApiResponse<PrivacyView> setForParent(@PathVariable Long bindingId, @RequestBody ParentPrivacyRequest req) {
        return ApiResponse.ok(privacy.setForParent(UserContext.userId(), bindingId, req));
    }
}
