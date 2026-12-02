package com.studyplan.dto;

import com.fasterxml.jackson.annotation.JsonAlias;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** 注册 / 登录 / 重置密码相关的请求与响应（UC-C-01 ~ 03） */
public final class AuthDtos {

    private AuthDtos() {
    }

    public static final String PHONE_REGEX = "^1\\d{10}$";
    public static final String PHONE_MSG = "请输入正确的手机号";
    /** 邮箱只做保守校验：有 @、前后有内容、域名带点，长度不超 128 */
    public static final String EMAIL_REGEX = "^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$";
    public static final String EMAIL_MSG = "请输入正确的邮箱";
    public static final String ACCOUNT_MSG = "请输入手机号或邮箱";
    public static final String CODE_REGEX = "^\\d{6}$";
    public static final String CODE_MSG = "验证码为 6 位数字";
    /** 8~20 位，至少含 1 个字母和 1 个数字，不含空白字符 */
    public static final String PASSWORD_REGEX = "^(?=.*[A-Za-z])(?=.*\\d)\\S{8,20}$";
    public static final String PASSWORD_MSG = "密码需 8~20 位且包含字母和数字";

    public record SmsCodeRequest(
            @NotBlank(message = "请输入手机号") @Pattern(regexp = PHONE_REGEX, message = PHONE_MSG) String phone,
            @NotBlank(message = "缺少验证码用途")
            @Pattern(regexp = "^(REGISTER|LOGIN|RESET)$", message = "验证码用途不正确") String scene) {
    }

    /** devCode 仅在开发环境（app.sms.expose-code=true）返回，代替真实短信 */
    public record SmsCodeResponse(long expireSeconds, long resendSeconds, String devCode) {
    }

    public record EmailCodeRequest(
            @NotBlank(message = "请输入邮箱")
            @Pattern(regexp = EMAIL_REGEX, message = EMAIL_MSG) String email,
            @NotBlank(message = "缺少验证码用途")
            @Pattern(regexp = "^(REGISTER|LOGIN|RESET)$", message = "验证码用途不正确") String scene) {
    }

    /** devCode 仅在开发环境（app.mail.expose-code=true）返回，代替真实邮件 */
    public record EmailCodeResponse(long expireSeconds, long resendSeconds, String devCode) {
    }

    /** phone 与 email 二选一：填了 email 就按邮箱注册，否则按手机号 */
    public record RegisterRequest(
            @Pattern(regexp = PHONE_REGEX, message = PHONE_MSG) String phone,
            @Pattern(regexp = EMAIL_REGEX, message = EMAIL_MSG) String email,
            @NotBlank(message = "请输入验证码") @Pattern(regexp = CODE_REGEX, message = CODE_MSG) String code,
            @NotBlank(message = "请设置密码") @Pattern(regexp = PASSWORD_REGEX, message = PASSWORD_MSG) String password,
            @NotBlank(message = "请再次输入密码") String confirmPassword,
            @NotBlank(message = "请选择角色")
            @Pattern(regexp = "^(STUDENT|TEACHER|PARENT)$", message = "请选择角色") String role,
            @Size(max = 32, message = "昵称不能超过 32 个字符") String nickname,
            @Size(max = 16, message = "年级不能超过 16 个字符") String grade,
            @Size(max = 64, message = "学校名称不能超过 64 个字符") String school) {
    }

    /** account 可填手机号或邮箱；兼容旧字段名 phone */
    public record LoginRequest(
            @JsonAlias("phone")
            @NotBlank(message = "请输入手机号或邮箱") @Size(max = 128, message = "账号或密码错误") String account,
            @NotBlank(message = "请输入密码") @Size(max = 64, message = "账号或密码错误") String password) {
    }

    public record SmsLoginRequest(
            @NotBlank(message = "请输入手机号") @Pattern(regexp = PHONE_REGEX, message = PHONE_MSG) String phone,
            @NotBlank(message = "请输入验证码") @Pattern(regexp = CODE_REGEX, message = CODE_MSG) String code) {
    }

    public record ResetPasswordRequest(
            @JsonAlias("phone")
            @NotBlank(message = "请输入手机号或邮箱") @Size(max = 128) String account,
            @NotBlank(message = "请输入验证码") @Pattern(regexp = CODE_REGEX, message = CODE_MSG) String code,
            @NotBlank(message = "请设置新密码") @Pattern(regexp = PASSWORD_REGEX, message = PASSWORD_MSG) String newPassword,
            @NotBlank(message = "请再次输入新密码") String confirmPassword) {
    }

    public record UserView(Long id, String phone, String email, String role, String nickname) {
    }

    /** homePath：前端按角色跳转的首页（学生 /student、教师 /teacher、家长 /parent） */
    public record LoginResponse(String token, long expiresIn, String homePath, UserView user) {
    }
}
