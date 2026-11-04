package com.studyplan.controller;

import java.util.List;
import java.util.Map;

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
import com.studyplan.common.PageResult;
import com.studyplan.dto.AdminDtos.AiConfig;
import com.studyplan.dto.AdminDtos.AnnouncementInput;
import com.studyplan.dto.AdminDtos.AnnouncementRow;
import com.studyplan.dto.AdminDtos.AuditRow;
import com.studyplan.dto.AdminDtos.AuditStatusInput;
import com.studyplan.dto.AdminDtos.ContentRow;
import com.studyplan.dto.AdminDtos.KpInput;
import com.studyplan.dto.AdminDtos.KpRow;
import com.studyplan.dto.AdminDtos.KpUpdateInput;
import com.studyplan.dto.AdminDtos.Overview;
import com.studyplan.dto.AdminDtos.ReviewInput;
import com.studyplan.dto.AdminDtos.StatusInput;
import com.studyplan.dto.AdminDtos.UserDetail;
import com.studyplan.dto.AdminDtos.UserRow;
import com.studyplan.security.RequireRole;
import com.studyplan.security.Role;
import com.studyplan.security.UserContext;
import com.studyplan.service.AdminService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * 后台管理接口（UC-C-08 / UC-A-01~06）。
 *
 * <p>路径前缀 /api/admin/ 由 AuthInterceptor 强制只允许 ADMIN 角色（UC-C-02 业务规则：接口路径与角色强绑定），
 * 类上的 @RequireRole 是第二道保险。
 */
@Tag(name = "后台管理")
@RequireRole(Role.ADMIN)
@RestController
@RequestMapping("/api/admin")
public class AdminController {

    private final AdminService adminService;
    @org.springframework.beans.factory.annotation.Autowired
    private org.springframework.beans.factory.ObjectProvider<com.studyplan.ai.CompatibleAiClient> aiClient;
    @org.springframework.beans.factory.annotation.Autowired
    private com.studyplan.service.QuestionBankService questionBank;

    public AdminController(AdminService adminService) {
        this.adminService = adminService;
    }

    @Operation(summary = "后台概览：各表规模与待处理量")
    @GetMapping("/overview")
    public ApiResponse<Overview> overview() {
        return ApiResponse.ok(adminService.overview());
    }

    // ---------------- UC-A-01 用户管理 ----------------

    @Operation(summary = "用户列表", description = "role / keyword（手机号或昵称）/ status 均可选")
    @GetMapping("/users")
    public ApiResponse<PageResult<UserRow>> users(@RequestParam(required = false) String role,
                                                  @RequestParam(required = false) String keyword,
                                                  @RequestParam(required = false) Integer status,
                                                  @RequestParam(defaultValue = "1") long page,
                                                  @RequestParam(defaultValue = "20") long size) {
        return ApiResponse.ok(adminService.users(role, keyword, status, page, size));
    }

    @Operation(summary = "用户详情")
    @GetMapping("/users/{id}")
    public ApiResponse<UserDetail> userDetail(@PathVariable Long id) {
        return ApiResponse.ok(adminService.userDetail(id));
    }

    @Operation(summary = "启用 / 禁用账号", description = "不能改自己；不能禁用最后一名可用管理员")
    @PutMapping("/users/{id}/status")
    public ApiResponse<UserRow> setUserStatus(@PathVariable Long id, @RequestBody StatusInput in) {
        return ApiResponse.ok(adminService.setUserStatus(UserContext.userId(), id, in.status()));
    }

    public record ResetPasswordRequest(
            @jakarta.validation.constraints.NotBlank
            @jakarta.validation.constraints.Pattern(regexp = com.studyplan.dto.AuthDtos.PASSWORD_REGEX,
                    message = com.studyplan.dto.AuthDtos.PASSWORD_MSG) String password) {}

    @PostMapping("/users/{id}/reset-password")
    public ApiResponse<Void> resetPassword(@PathVariable Long id,
                                           @jakarta.validation.Valid @RequestBody ResetPasswordRequest request) {
        adminService.resetPassword(UserContext.userId(), id, request.password());
        return ApiResponse.ok();
    }

    @PostMapping("/public-questions")
    public ApiResponse<com.studyplan.dto.QuestionBankDtos.BankQuestion> createPublicQuestion(
            @jakarta.validation.Valid @RequestBody com.studyplan.dto.QuestionBankDtos.QuestionInput request) {
        return ApiResponse.ok(questionBank.createPublic(UserContext.userId(), request));
    }

    // ---------------- UC-A-02 题源审核 ----------------

    @Operation(summary = "待审题目列表")
    @GetMapping("/question-audits")
    public ApiResponse<PageResult<AuditRow>> audits(@RequestParam(required = false) String status,
                                                    @RequestParam(defaultValue = "1") long page,
                                                    @RequestParam(defaultValue = "20") long size) {
        return ApiResponse.ok(adminService.audits(status, page, size));
    }

    @Operation(summary = "审核题目", description = "approve=true 通过（题目审核状态置 2）；false 拒绝（置 0），拒绝须填意见")
    @PostMapping("/question-audits/{id}/review")
    public ApiResponse<AuditRow> review(@PathVariable Long id, @RequestBody ReviewInput in) {
        return ApiResponse.ok(adminService.reviewAudit(UserContext.userId(), id, in));
    }

    // ---------------- UC-A-03 知识点维护 ----------------

    @Operation(summary = "某科目的知识点（扁平，按 parentId 组树）")
    @GetMapping("/knowledge-points")
    public ApiResponse<List<KpRow>> knowledgePoints(@RequestParam Long subjectId) {
        return ApiResponse.ok(adminService.knowledgePoints(subjectId));
    }

    @Operation(summary = "新增知识点", description = "level 可省略：顶层为 1，否则自动取上级 +1（最多三层）")
    @PostMapping("/knowledge-points")
    public ApiResponse<KpRow> createKnowledgePoint(@RequestBody KpInput in) {
        return ApiResponse.ok(adminService.createKp(in));
    }

    @Operation(summary = "修改知识点", description = "改上级时会校验不能形成环")
    @PutMapping("/knowledge-points/{id}")
    public ApiResponse<KpRow> updateKnowledgePoint(@PathVariable Long id, @RequestBody KpUpdateInput in) {
        return ApiResponse.ok(adminService.updateKp(id, in));
    }

    @Operation(summary = "删除知识点", description = "有下级或被题目 / 错题 / 计划任务 / 答疑引用时拒绝")
    @DeleteMapping("/knowledge-points/{id}")
    public ApiResponse<Void> deleteKnowledgePoint(@PathVariable Long id) {
        adminService.deleteKp(id);
        return ApiResponse.ok();
    }

    // ---------------- UC-A-05 公告 ----------------

    @Operation(summary = "公告列表", description = "按发送批次聚合，同一批次共享 biz_id")
    @GetMapping("/announcements")
    public ApiResponse<PageResult<AnnouncementRow>> announcements(@RequestParam(defaultValue = "1") long page,
                                                                  @RequestParam(defaultValue = "20") long size) {
        return ApiResponse.ok(adminService.announcements(page, size));
    }

    @Operation(summary = "发送公告", description = "role 留空表示全部角色；会给每个可用账号写一条系统通知")
    @PostMapping("/announcements")
    public ApiResponse<AnnouncementRow> createAnnouncement(@RequestBody AnnouncementInput in) {
        return ApiResponse.ok(adminService.createAnnouncement(in));
    }

    @Operation(summary = "撤回公告", description = "按批次删除该次发送产生的所有通知")
    @DeleteMapping("/announcements/{groupId}")
    public ApiResponse<Map<String, Integer>> deleteAnnouncement(@PathVariable Long groupId) {
        return ApiResponse.ok(Map.of("deleted", adminService.deleteAnnouncement(groupId)));
    }

    // ---------------- UC-A-06 内容审核 ----------------

    @Operation(summary = "内容列表", description = "kind=QA 答疑记录 / MESSAGE 站内消息；auditStatus 0 拦截 1 正常")
    @GetMapping("/content")
    public ApiResponse<PageResult<ContentRow>> content(@RequestParam(required = false) String kind,
                                                       @RequestParam(required = false) Integer auditStatus,
                                                       @RequestParam(defaultValue = "1") long page,
                                                       @RequestParam(defaultValue = "20") long size) {
        return ApiResponse.ok(adminService.content(kind, auditStatus, page, size));
    }

    @Operation(summary = "审核答疑记录")
    @PostMapping("/content/qa/{id}/audit")
    public ApiResponse<ContentRow> auditQa(@PathVariable Long id, @RequestBody AuditStatusInput in) {
        return ApiResponse.ok(adminService.auditQa(id, in));
    }

    @Operation(summary = "审核站内消息")
    @PostMapping("/content/message/{id}/audit")
    public ApiResponse<ContentRow> auditMessage(@PathVariable Long id, @RequestBody AuditStatusInput in) {
        return ApiResponse.ok(adminService.auditMessage(id, in));
    }

    // ---------------- UC-A-04 AI 配置（只读） ----------------

    @Operation(summary = "AI 配置（只读）", description = "取值来自 app.ai.*，不落库；换真实大模型只需替换 AiTutorService 实现")
    @GetMapping("/ai-config")
    public ApiResponse<AiConfig> aiConfig() {
        return ApiResponse.ok(adminService.aiConfig());
    }

    @GetMapping("/ai-health")
    public ApiResponse<Map<String, Object>> aiHealth() {
        var client = aiClient.getIfAvailable();
        return ApiResponse.ok(client == null ? Map.of("provider", "mock", "note", "模拟模式，无外部调用") : client.health());
    }
}
