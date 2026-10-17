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
import com.studyplan.dto.BindingDtos.RejectBindRequest;
import com.studyplan.dto.BindingDtos.StudentBindingView;
import com.studyplan.security.RequireRole;
import com.studyplan.security.Role;
import com.studyplan.security.UserContext;
import com.studyplan.service.FamilyBindingService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

@Tag(name = "家长绑定", description = "UC-P-02 学生确认方：确认 / 拒绝家长的绑定申请，查看与解绑已绑定的家长")
@RestController
@RequestMapping("/api/student/bindings")
@RequireRole(Role.STUDENT)
public class StudentBindingController {

    private final FamilyBindingService bindingService;

    public StudentBindingController(FamilyBindingService bindingService) {
        this.bindingService = bindingService;
    }

    @Operation(summary = "绑定申请与已绑定的家长", description = "只返回 24 小时内的待确认申请（PENDING）与已绑定（BOUND）")
    @GetMapping
    public ApiResponse<List<StudentBindingView>> list() {
        return ApiResponse.ok(bindingService.studentBindings(UserContext.userId()));
    }

    @Operation(summary = "确认绑定", description = "超过 24 小时 409 BIND_EXPIRED；已处理 409 REQUEST_HANDLED；已有 3 位家长 409 PARENT_LIMIT")
    @PostMapping("/{id}/confirm")
    public ApiResponse<StudentBindingView> confirm(@PathVariable Long id) {
        return ApiResponse.ok(bindingService.confirm(UserContext.userId(), id));
    }

    @Operation(summary = "拒绝绑定", description = "reason 选填，会转告家长")
    @PostMapping("/{id}/reject")
    public ApiResponse<StudentBindingView> reject(@PathVariable Long id,
                                                  @Valid @RequestBody(required = false) RejectBindRequest req) {
        return ApiResponse.ok(bindingService.reject(UserContext.userId(), id, req == null ? null : req.reason()));
    }

    @Operation(summary = "解绑家长", description = "需二次确认：未带 confirm=true 返回 409 CONFIRM_REQUIRED")
    @DeleteMapping("/{id}")
    public ApiResponse<Void> unbind(@PathVariable Long id, @RequestParam(defaultValue = "false") boolean confirm) {
        bindingService.unbindByStudent(UserContext.userId(), id, confirm);
        return ApiResponse.ok();
    }
}
