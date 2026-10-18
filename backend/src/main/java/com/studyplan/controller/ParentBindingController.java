package com.studyplan.controller;

import java.util.List;

import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.studyplan.common.ApiResponse;
import com.studyplan.dto.BindingDtos.BindRequest;
import com.studyplan.dto.BindingDtos.BindResult;
import com.studyplan.dto.BindingDtos.ParentBindingView;
import com.studyplan.dto.BindingDtos.RelationRequest;
import com.studyplan.security.RequireRole;
import com.studyplan.security.Role;
import com.studyplan.security.UserContext;
import com.studyplan.service.FamilyBindingService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

/** 家长端唯一的写操作：发起绑定与解绑（UC-P-02）。孩子的学习数据仍然只读（决策 D1）。 */
@Tag(name = "家长端 · 绑定孩子", description = "UC-P-02：凭孩子手机号或学号发起绑定，孩子 24 小时内确认；可解绑")
@RestController
@RequestMapping("/api/parent/bindings")
@RequireRole(Role.PARENT)
public class ParentBindingController {

    private final FamilyBindingService bindingService;

    public ParentBindingController(FamilyBindingService bindingService) {
        this.bindingService = bindingService;
    }

    @Operation(summary = "发起绑定",
            description = "account 为 11 位手机号或学号；未注册 400 STUDENT_NOT_FOUND；孩子已有 3 位家长 409 PARENT_LIMIT；"
                    + "自己已绑 5 个孩子 409 CHILD_LIMIT；已在审核中 / 已绑定幂等返回 duplicate=true")
    @PostMapping
    public ApiResponse<BindResult> apply(@Valid @RequestBody BindRequest req) {
        return ApiResponse.ok(bindingService.apply(UserContext.userId(), req));
    }

    @Operation(summary = "我的绑定记录", description = "待确认 / 已绑定 / 已拒绝 / 已失效 / 已解绑，最近申请的在前")
    @GetMapping
    public ApiResponse<List<ParentBindingView>> list() {
        return ApiResponse.ok(bindingService.parentBindings(UserContext.userId()));
    }

    @Operation(summary = "改关系称呼", description = "如 父亲 / 母亲 / 外婆，≤16 字，空表示不填；只能改已绑定的孩子（UC-P-09）")
    @PutMapping("/{id}/relation")
    public ApiResponse<ParentBindingView> relation(@PathVariable Long id, @Valid @RequestBody RelationRequest req) {
        return ApiResponse.ok(bindingService.setRelation(UserContext.userId(), id, req.relation()));
    }

    @Operation(summary = "解绑孩子", description = "需二次确认：未带 confirm=true 返回 409 CONFIRM_REQUIRED；解绑后立即不能查看孩子学情，历史消息保留")
    @DeleteMapping("/{id}")
    public ApiResponse<Void> unbind(@PathVariable Long id, @RequestParam(defaultValue = "false") boolean confirm) {
        bindingService.unbindByParent(UserContext.userId(), id, confirm);
        return ApiResponse.ok();
    }
}
