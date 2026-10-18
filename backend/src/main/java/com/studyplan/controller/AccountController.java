package com.studyplan.controller;

import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.studyplan.common.ApiResponse;
import com.studyplan.dto.AccountDtos.AccountView;
import com.studyplan.dto.AccountDtos.ChangePasswordRequest;
import com.studyplan.dto.AccountDtos.ChangePhoneRequest;
import com.studyplan.dto.AccountDtos.DeleteAccountRequest;
import com.studyplan.dto.AccountDtos.NicknameRequest;
import com.studyplan.dto.AccountDtos.PhoneCodeRequest;
import com.studyplan.dto.AuthDtos.LoginResponse;
import com.studyplan.dto.AuthDtos.SmsCodeResponse;
import com.studyplan.security.UserContext;
import com.studyplan.service.AccountService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

@Tag(name = "账号管理", description = "UC-C-04（三端共用）：昵称、头像、改密码、换手机号、注销。改密 / 换号 / 注销都要再输登录密码，错误与登录共用失败计数")
@RestController
@RequestMapping("/api/account")
public class AccountController {

    private final AccountService accounts;

    public AccountController(AccountService accounts) {
        this.accounts = accounts;
    }

    @Operation(summary = "我的账号")
    @GetMapping
    public ApiResponse<AccountView> me() {
        return ApiResponse.ok(accounts.view(UserContext.userId()));
    }

    @Operation(summary = "改昵称", description = "1~32 个字符")
    @PutMapping("/nickname")
    public ApiResponse<AccountView> nickname(@Valid @RequestBody NicknameRequest req) {
        return ApiResponse.ok(accounts.setNickname(UserContext.userId(), req.nickname()));
    }

    @Operation(summary = "上传头像", description = "JPG / PNG / WEBP，不超过 2MB，按文件内容判断格式；只有本人能读取（/api/files/{id}）")
    @PostMapping("/avatar")
    public ApiResponse<AccountView> avatar(@RequestPart(value = "file", required = false) MultipartFile file) {
        return ApiResponse.ok(accounts.uploadAvatar(UserContext.userId(), file));
    }

    @Operation(summary = "移除头像")
    @DeleteMapping("/avatar")
    public ApiResponse<AccountView> clearAvatar() {
        return ApiResponse.ok(accounts.clearAvatar(UserContext.userId()));
    }

    @Operation(summary = "修改密码",
            description = "原密码错误 400 OLD_PASSWORD_WRONG（累计 5 次锁定 15 分钟）；新密码 8~20 位含字母和数字、不能与原密码相同；"
                    + "成功后其他设备的登录失效，返回本设备的新 token")
    @PostMapping("/password")
    public ApiResponse<LoginResponse> password(@Valid @RequestBody ChangePasswordRequest req) {
        return ApiResponse.ok(accounts.changePassword(UserContext.userId(), req));
    }

    @Operation(summary = "换手机号：给新号码发验证码", description = "新号码已被其他账号使用 409 PHONE_REGISTERED；开发环境 devCode 随响应返回")
    @PostMapping("/phone/code")
    public ApiResponse<SmsCodeResponse> phoneCode(@Valid @RequestBody PhoneCodeRequest req) {
        return ApiResponse.ok(accounts.sendPhoneCode(UserContext.userId(), req.newPhone()));
    }

    @Operation(summary = "换手机号", description = "需登录密码（错误 400 PASSWORD_WRONG）+ 新号码收到的验证码；之后用新号码登录")
    @PutMapping("/phone")
    public ApiResponse<AccountView> phone(@Valid @RequestBody ChangePhoneRequest req) {
        return ApiResponse.ok(accounts.changePhone(UserContext.userId(), req));
    }

    @Operation(summary = "注销账号",
            description = "需登录密码；教师名下还有班级 409 HAS_CLASSES；不带 confirm 返回 409 CONFIRM_REQUIRED（message 为后果说明），"
                    + "confirm=true 后生效：解除家长绑定、退出班级、原手机号可重新注册、登录态全部失效，学习数据按逻辑删除保留")
    @PostMapping("/delete")
    public ApiResponse<Void> delete(@Valid @RequestBody DeleteAccountRequest req) {
        accounts.delete(UserContext.userId(), req);
        return ApiResponse.ok();
    }
}
