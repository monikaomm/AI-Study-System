package com.studyplan.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.studyplan.common.ApiResponse;
import com.studyplan.dto.AuthDtos.EmailCodeRequest;
import com.studyplan.dto.AuthDtos.EmailCodeResponse;
import com.studyplan.dto.AuthDtos.LoginRequest;
import com.studyplan.dto.AuthDtos.LoginResponse;
import com.studyplan.dto.AuthDtos.RegisterRequest;
import com.studyplan.dto.AuthDtos.ResetPasswordRequest;
import com.studyplan.dto.AuthDtos.SmsCodeRequest;
import com.studyplan.dto.AuthDtos.SmsCodeResponse;
import com.studyplan.dto.AuthDtos.SmsLoginRequest;
import com.studyplan.dto.AuthDtos.UserView;
import com.studyplan.security.UserContext;
import com.studyplan.service.AuthService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

@Tag(name = "账号", description = "注册 / 登录 / 忘记密码（三端共用，UC-C-01~03）")
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @Operation(summary = "获取邮箱验证码", description = "scene：REGISTER 注册 / LOGIN 验证码登录 / RESET 忘记密码；60 秒内不可重发")
    @PostMapping("/email-code")
    public ApiResponse<EmailCodeResponse> sendEmailCode(@Valid @RequestBody EmailCodeRequest req) {
        return ApiResponse.ok(authService.sendEmailCode(req));
    }

    @Operation(summary = "获取验证码", description = "scene：REGISTER 注册 / LOGIN 验证码登录 / RESET 忘记密码；60 秒内不可重发")
    @PostMapping("/sms-code")
    public ApiResponse<SmsCodeResponse> sendSmsCode(@Valid @RequestBody SmsCodeRequest req) {
        return ApiResponse.ok(authService.sendSmsCode(req));
    }

    @Operation(summary = "注册", description = "成功后直接返回登录态")
    @PostMapping("/register")
    public ApiResponse<LoginResponse> register(@Valid @RequestBody RegisterRequest req) {
        return ApiResponse.ok(authService.register(req));
    }

    @Operation(summary = "密码登录", description = "连续失败 5 次锁定 15 分钟")
    @PostMapping("/login")
    public ApiResponse<LoginResponse> login(@Valid @RequestBody LoginRequest req) {
        return ApiResponse.ok(authService.login(req));
    }

    @Operation(summary = "验证码登录")
    @PostMapping("/login-sms")
    public ApiResponse<LoginResponse> loginBySms(@Valid @RequestBody SmsLoginRequest req) {
        return ApiResponse.ok(authService.loginBySms(req));
    }

    @Operation(summary = "忘记密码 / 重置", description = "重置后所有旧登录态失效，需重新登录")
    @PostMapping("/reset-password")
    public ApiResponse<Void> resetPassword(@Valid @RequestBody ResetPasswordRequest req) {
        authService.resetPassword(req);
        return ApiResponse.ok();
    }

    @Operation(summary = "当前登录用户")
    @GetMapping("/me")
    public ApiResponse<UserView> me() {
        return ApiResponse.ok(authService.me(UserContext.userId()));
    }
}
