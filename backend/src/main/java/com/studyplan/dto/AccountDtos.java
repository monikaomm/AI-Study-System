package com.studyplan.dto;

import java.time.LocalDateTime;
import java.util.List;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** 账号管理（UC-C-04 / UC-P-09）与设置隐私（UC-C-07） */
public final class AccountDtos {

    private AccountDtos() {
    }

    /** avatarUrl 为 /api/files/{id}（仅本人可读，前端用 AuthImage 显示）；phone 已脱敏 */
    public record AccountView(Long id, String phone, String role, String nickname, String avatarUrl,
                              LocalDateTime createTime, LocalDateTime lastLoginAt, LocalDateTime pwdUpdateAt) {
    }

    public record NicknameRequest(
            @NotBlank(message = "请填写昵称") @Size(max = 32, message = "昵称不能超过 32 个字符") String nickname) {
    }

    public record ChangePasswordRequest(
            @NotBlank(message = "请输入原密码") @Size(max = 64, message = "原密码不正确") String oldPassword,
            @NotBlank(message = "请设置新密码") @Pattern(regexp = AuthDtos.PASSWORD_REGEX, message = AuthDtos.PASSWORD_MSG) String newPassword,
            @NotBlank(message = "请再次输入新密码") String confirmPassword) {
    }

    public record PhoneCodeRequest(
            @NotBlank(message = "请输入新手机号") @Pattern(regexp = AuthDtos.PHONE_REGEX, message = AuthDtos.PHONE_MSG) String newPhone) {
    }

    public record ChangePhoneRequest(
            @NotBlank(message = "请输入新手机号") @Pattern(regexp = AuthDtos.PHONE_REGEX, message = AuthDtos.PHONE_MSG) String newPhone,
            @NotBlank(message = "请输入验证码") @Pattern(regexp = AuthDtos.CODE_REGEX, message = AuthDtos.CODE_MSG) String code,
            @NotBlank(message = "请输入登录密码") @Size(max = 64, message = "登录密码不正确") String password) {
    }

    /** 注销：先不带 confirm 调用拿到 409 CONFIRM_REQUIRED 与后果说明，确认后 confirm=true 再调 */
    public record DeleteAccountRequest(
            @NotBlank(message = "请输入登录密码") @Size(max = 64, message = "登录密码不正确") String password,
            boolean confirm) {
    }

    /** 可见范围四项：错题、学情报告、学习方案、答疑记录；true = 开放给家长 */
    public record Scope(@NotNull(message = "请设置错题是否可见") Boolean wrong,
                        @NotNull(message = "请设置学情报告是否可见") Boolean report,
                        @NotNull(message = "请设置学习方案是否可见") Boolean plan,
                        @NotNull(message = "请设置答疑记录是否可见") Boolean qa) {
        public static Scope allOpen() {
            return new Scope(true, true, true, true);
        }
    }

    /** followDefault=true 时这位家长用默认设置，scope 为实际生效的范围 */
    public record ParentPrivacy(Long bindingId, Long parentId, String parentNickname, String relation,
                                boolean followDefault, Scope scope) {
    }

    public record PrivacyView(Scope defaultScope, List<ParentPrivacy> parents) {
    }

    /** 给某位家长单独设置；followDefault=true 时忽略 scope，改回跟随默认 */
    public record ParentPrivacyRequest(boolean followDefault, Scope scope) {
    }
}
