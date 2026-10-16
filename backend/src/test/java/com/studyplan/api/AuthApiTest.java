package com.studyplan.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.fasterxml.jackson.databind.JsonNode;
import com.studyplan.support.ApiTestBase;

/** UC-C-01 注册 / UC-C-02 登录 / UC-C-03 忘记密码，以及用例规约 5.3 的 S9、S10 */
class AuthApiTest extends ApiTestBase {

    @Test
    void eachRoleLogsInAndGetsItsHomePath() throws Exception {
        postJson("/api/auth/login", null, Map.of("phone", STUDENT_PHONE, "password", DEMO_PASSWORD))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.homePath").value("/student"))
                .andExpect(jsonPath("$.data.user.role").value("STUDENT"))
                .andExpect(jsonPath("$.data.user.phone").value("138****0001"));
        postJson("/api/auth/login", null, Map.of("phone", TEACHER_PHONE, "password", DEMO_PASSWORD))
                .andExpect(jsonPath("$.data.homePath").value("/teacher"));
        postJson("/api/auth/login", null, Map.of("phone", PARENT_PHONE, "password", DEMO_PASSWORD))
                .andExpect(jsonPath("$.data.homePath").value("/parent"));
    }

    @Test
    void unknownPhoneAndWrongPasswordGiveTheSameAnswer() throws Exception {
        JsonNode unknown = body(postJson("/api/auth/login", null, Map.of("phone", "13600000099", "password", "Abcd1234"))
                .andExpect(status().isBadRequest()));
        JsonNode wrong = body(postJson("/api/auth/login", null, Map.of("phone", STUDENT_PHONE, "password", "Wrong1234"))
                .andExpect(status().isBadRequest()));
        assertThat(unknown.get("code")).isEqualTo(wrong.get("code"));
        assertThat(unknown.get("message")).isEqualTo(wrong.get("message"));
    }

    @Test
    void fifthFailureLocksAccountEvenForCorrectPassword() throws Exception {
        for (int i = 1; i <= 4; i++) {
            postJson("/api/auth/login", null, Map.of("phone", STUDENT_PHONE, "password", "Wrong1234"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("BAD_CREDENTIALS"));
        }
        postJson("/api/auth/login", null, Map.of("phone", STUDENT_PHONE, "password", "Wrong1234"))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("ACCOUNT_LOCKED"))
                .andExpect(jsonPath("$.message").value("尝试次数过多，请 15 分钟后再试"));
        // 第 6 次即使密码正确也被拒（S10）
        postJson("/api/auth/login", null, Map.of("phone", STUDENT_PHONE, "password", DEMO_PASSWORD))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("ACCOUNT_LOCKED"));
        // 锁定到期后可以登录，计数已清零
        jdbc.update("UPDATE `user` SET locked_until = DATE_SUB(NOW(), INTERVAL 1 MINUTE) WHERE phone = ?", STUDENT_PHONE);
        postJson("/api/auth/login", null, Map.of("phone", STUDENT_PHONE, "password", DEMO_PASSWORD))
                .andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT fail_count FROM `user` WHERE phone = ?", Integer.class, STUDENT_PHONE))
                .isZero();
    }

    @Test
    void successfulLoginResetsFailureCount() throws Exception {
        for (int i = 0; i < 3; i++) {
            postJson("/api/auth/login", null, Map.of("phone", STUDENT_PHONE, "password", "Wrong1234"));
        }
        login(STUDENT_PHONE, DEMO_PASSWORD);
        assertThat(jdbc.queryForObject("SELECT fail_count FROM `user` WHERE phone = ?", Integer.class, STUDENT_PHONE))
                .isZero();
    }

    @Test
    void disabledAccountIsRejectedAfterCorrectPassword() throws Exception {
        jdbc.update("UPDATE `user` SET status = 0 WHERE phone = ?", TEACHER_PHONE);
        postJson("/api/auth/login", null, Map.of("phone", TEACHER_PHONE, "password", DEMO_PASSWORD))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCOUNT_DISABLED"));
        // 密码错误时不透露"已禁用"，仍是统一提示
        postJson("/api/auth/login", null, Map.of("phone", TEACHER_PHONE, "password", "Wrong1234"))
                .andExpect(jsonPath("$.code").value("BAD_CREDENTIALS"));
    }

    @Test
    void registerNewStudentThenUseToken() throws Exception {
        String token = registerUser("13511112222", "STUDENT");
        getWith("/api/auth/me", token)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.role").value("STUDENT"))
                .andExpect(jsonPath("$.data.phone").value("135****2222"));
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM student_profile p JOIN `user` u ON u.id = p.user_id WHERE u.phone = ?",
                Integer.class, "13511112222")).isEqualTo(1);
        // 密码以 BCrypt 哈希存储，不是明文
        assertThat(jdbc.queryForObject("SELECT password_hash FROM `user` WHERE phone = ?", String.class, "13511112222"))
                .startsWith("$2a$").doesNotContain("Abcd1234");
    }

    @Test
    void registeredPhoneCannotRequestRegisterCode() throws Exception {
        postJson("/api/auth/sms-code", null, Map.of("phone", STUDENT_PHONE, "scene", "REGISTER"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("该手机号已注册，请直接登录"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"1380000000", "138000000011", "23800000001", "1380000000a"})
    void invalidPhoneFormatsAreRejected(String phone) throws Exception {
        postJson("/api/auth/sms-code", null, Map.of("phone", phone, "scene", "REGISTER"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("请输入正确的手机号"));
    }

    @Test
    void codeCannotBeResentWithinSixtySeconds() throws Exception {
        postJson("/api/auth/sms-code", null, Map.of("phone", "13522223333", "scene", "REGISTER"))
                .andExpect(status().isOk());
        postJson("/api/auth/sms-code", null, Map.of("phone", "13522223333", "scene", "REGISTER"))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("SMS_TOO_FREQUENT"));
        // 61 秒后可以重发
        jdbc.update("UPDATE sms_code SET create_time = DATE_SUB(NOW(), INTERVAL 61 SECOND) WHERE phone = ?", "13522223333");
        postJson("/api/auth/sms-code", null, Map.of("phone", "13522223333", "scene", "REGISTER"))
                .andExpect(status().isOk());
    }

    @Test
    void fiveWrongCodesInvalidateTheCode() throws Exception {
        String phone = "13533334444";
        String code = body(postJson("/api/auth/sms-code", null, Map.of("phone", phone, "scene", "REGISTER")))
                .at("/data/devCode").asText();
        String wrong = code.equals("000000") ? "111111" : "000000";
        Map<String, String> req = Map.of("phone", phone, "code", wrong, "password", "Abcd1234",
                "confirmPassword", "Abcd1234", "role", "STUDENT");
        for (int i = 1; i <= 4; i++) {
            postJson("/api/auth/register", null, req).andExpect(jsonPath("$.code").value("SMS_CODE_WRONG"));
        }
        postJson("/api/auth/register", null, req).andExpect(jsonPath("$.code").value("SMS_CODE_LOCKED"));
        // 第 6 次即使验证码正确也已作废（S9）
        postJson("/api/auth/register", null, Map.of("phone", phone, "code", code, "password", "Abcd1234",
                "confirmPassword", "Abcd1234", "role", "STUDENT"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("SMS_CODE_INVALID"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM `user` WHERE phone = ?", Integer.class, phone)).isZero();
    }

    @Test
    void expiredCodeIsRejected() throws Exception {
        String phone = "13544445555";
        String code = body(postJson("/api/auth/sms-code", null, Map.of("phone", phone, "scene", "REGISTER")))
                .at("/data/devCode").asText();
        jdbc.update("UPDATE sms_code SET expire_at = DATE_SUB(NOW(), INTERVAL 1 SECOND) WHERE phone = ?", phone);
        postJson("/api/auth/register", null, Map.of("phone", phone, "code", code, "password", "Abcd1234",
                "confirmPassword", "Abcd1234", "role", "PARENT"))
                .andExpect(jsonPath("$.code").value("SMS_CODE_EXPIRED"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"Abc1234", "Abcdefghij1234567890X", "12345678", "abcdefgh"})
    void passwordRulesAreEnforced(String password) throws Exception {
        postJson("/api/auth/register", null, Map.of("phone", "13555556666", "code", "123456",
                "password", password, "confirmPassword", password, "role", "STUDENT"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("密码需 8~20 位且包含字母和数字"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"Abcd1234", "Abcdefghij123456789X"})
    void passwordBoundaryLengthsAreAccepted(String password) throws Exception {
        String phone = "13566667777";
        String code = body(postJson("/api/auth/sms-code", null, Map.of("phone", phone, "scene", "REGISTER")))
                .at("/data/devCode").asText();
        postJson("/api/auth/register", null, Map.of("phone", phone, "code", code,
                "password", password, "confirmPassword", password, "role", "TEACHER"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.homePath").value("/teacher"));
    }

    @Test
    void mismatchedConfirmationIsRejected() throws Exception {
        postJson("/api/auth/register", null, Map.of("phone", "13577778888", "code", "123456",
                "password", "Abcd1234", "confirmPassword", "Abcd12345", "role", "STUDENT"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("两次输入的密码不一致"));
    }

    @Test
    void adminRoleCannotSelfRegister() throws Exception {
        postJson("/api/auth/register", null, Map.of("phone", "13588889999", "code", "123456",
                "password", "Abcd1234", "confirmPassword", "Abcd1234", "role", "ADMIN"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void smsLoginWorksWithSeededCode() throws Exception {
        // seed.sql 预置了学生的登录验证码 123456（5 分钟有效）
        postJson("/api/auth/login-sms", null, Map.of("phone", STUDENT_PHONE, "code", "123456"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.homePath").value("/student"));
        // 验证码只能用一次
        postJson("/api/auth/login-sms", null, Map.of("phone", STUDENT_PHONE, "code", "123456"))
                .andExpect(jsonPath("$.code").value("SMS_CODE_INVALID"));
    }

    @Test
    void resetPasswordInvalidatesExistingTokens() throws Exception {
        String oldToken = studentToken();
        getWith("/api/auth/me", oldToken).andExpect(status().isOk());

        String code = body(postJson("/api/auth/sms-code", null, Map.of("phone", STUDENT_PHONE, "scene", "RESET")))
                .at("/data/devCode").asText();
        postJson("/api/auth/reset-password", null, Map.of("phone", STUDENT_PHONE, "code", code,
                "newPassword", "NewPass99", "confirmPassword", "NewPass99"))
                .andExpect(status().isOk());

        getWith("/api/auth/me", oldToken).andExpect(status().isUnauthorized());
        postJson("/api/auth/login", null, Map.of("phone", STUDENT_PHONE, "password", DEMO_PASSWORD))
                .andExpect(status().isBadRequest());
        String newToken = login(STUDENT_PHONE, "NewPass99");
        getWith("/api/auth/me", newToken).andExpect(status().isOk());
    }

    @Test
    void resetToSamePasswordIsRejected() throws Exception {
        String code = body(postJson("/api/auth/sms-code", null, Map.of("phone", PARENT_PHONE, "scene", "RESET")))
                .at("/data/devCode").asText();
        postJson("/api/auth/reset-password", null, Map.of("phone", PARENT_PHONE, "code", code,
                "newPassword", DEMO_PASSWORD, "confirmPassword", DEMO_PASSWORD))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("新密码不能与原密码相同"));
    }

    @Test
    void resetForUnknownPhoneIsRejected() throws Exception {
        postJson("/api/auth/sms-code", null, Map.of("phone", "13600000001", "scene", "RESET"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("该手机号未注册"));
    }
}
