package com.studyplan.controller;

import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.studyplan.common.ApiResponse;
import com.studyplan.security.RequireRole;
import com.studyplan.security.Role;
import com.studyplan.security.UserContext;
import com.studyplan.service.AiConfigService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;

/**
 * 老师自带 AI Key：填了就用他的额度，没填走全局配置。
 * 密钥加密存储，读接口只返回掩码。
 */
@Tag(name = "教师端 · 自带 AI Key", description = "可选：用自己的 DeepSeek / 通义 / 兼容接口做整卷识别与解析")
@RestController
@RequestMapping("/api/teacher/ai-config")
@RequireRole(Role.TEACHER)
public class TeacherAiConfigController {

    private final AiConfigService service;

    public TeacherAiConfigController(AiConfigService service) {
        this.service = service;
    }

    public record SaveRequest(
            @Size(max = 32) String provider,
            @Size(max = 255) String endpoint,
            @Size(max = 200) String apiKey,
            @Size(max = 64) String model,
            @Size(max = 64) String visionModel) {
    }

    @Operation(summary = "我的 AI 配置", description = "未配置时 configured=false，前端提示可留空用默认")
    @GetMapping
    public ApiResponse<AiConfigService.View> get() {
        return ApiResponse.ok(service.view(UserContext.userId()));
    }

    @Operation(summary = "保存我的 AI 配置", description = "provider 取 deepseek / dashscope / custom；apiKey 留空表示沿用旧密钥")
    @PutMapping
    public ApiResponse<AiConfigService.View> save(@Valid @RequestBody SaveRequest req) {
        return ApiResponse.ok(service.save(UserContext.userId(), req.provider(), req.endpoint(),
                req.apiKey(), req.model(), req.visionModel()));
    }

    @Operation(summary = "清除我的 AI 配置", description = "清除后回退到全局 AI 配置")
    @DeleteMapping
    public ApiResponse<Void> delete() {
        service.delete(UserContext.userId());
        return ApiResponse.ok(null);
    }
}
