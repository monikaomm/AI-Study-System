package com.studyplan.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;

import org.junit.jupiter.api.Test;

import com.studyplan.support.ApiTestBase;

/** 邮箱注册 / 登录 / 找回密码（与手机号并列的另一条账号通道） */
class EmailAuthApiTest extends ApiTestBase {

    private static final String NEW_EMAIL = "newbie@example.com";

    @Test
    void registerByEmailThenLoginWithEmail() throws Exception {
        // 1) 取邮箱验证码（测试环境 expose-code=true，验证码直接返回）
        String code = postJson("/api/auth/email-code", null, Map.of("email", NEW_EMAIL, "scene", "REGISTER"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String devCode = om.readTree(code).path("data").path("devCode").asText();
        assertThat(devCode).hasSize(6);

        // 2) 用邮箱注册
        postJson("/api/auth/register", null, Map.of(
                "email", NEW_EMAIL,
                "code", devCode,
                "password", "Mail12345",
                "confirmPassword", "Mail12345",
                "role", "STUDENT",
                "nickname", "邮箱同学"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.user.role").value("STUDENT"))
                .andExpect(jsonPath("$.data.user.email").value("n***@example.com"));

        // 3) 同一个邮箱再注册 → 冲突
        postJson("/api/auth/email-code", null, Map.of("email", NEW_EMAIL, "scene", "REGISTER"))
                .andExpect(status().isConflict());

        // 4) 用邮箱 + 密码登录
        postJson("/api/auth/login", null, Map.of("account", NEW_EMAIL, "password", "Mail12345"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.token").isNotEmpty());

        // 5) 邮箱不存在 → 统一提示账号或密码错误
        postJson("/api/auth/login", null, Map.of("account", "nobody@example.com", "password", "Mail12345"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("账号或密码错误"));
    }

    @Test
    void emailIsCaseInsensitive() throws Exception {
        String raw = postJson("/api/auth/email-code", null, Map.of("email", "Mixed.Case@Example.com", "scene", "REGISTER"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String devCode = om.readTree(raw).path("data").path("devCode").asText();

        postJson("/api/auth/register", null, Map.of(
                "email", "Mixed.Case@Example.com",
                "code", devCode,
                "password", "Mail12345",
                "confirmPassword", "Mail12345",
                "role", "PARENT")).andExpect(status().isOk());

        // 大小写不同的同一个邮箱也能登录
        postJson("/api/auth/login", null, Map.of("account", "mixed.case@example.com", "password", "Mail12345"))
                .andExpect(status().isOk());
    }

    @Test
    void invalidEmailRejected() throws Exception {
        postJson("/api/auth/email-code", null, Map.of("email", "not-an-email", "scene", "REGISTER"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void emailCodeCannotBeReused() throws Exception {
        String raw = postJson("/api/auth/email-code", null, Map.of("email", "once@example.com", "scene", "REGISTER"))
                .andReturn().getResponse().getContentAsString();
        String devCode = om.readTree(raw).path("data").path("devCode").asText();

        Map<String, Object> form = Map.of(
                "email", "once@example.com",
                "code", devCode,
                "password", "Mail12345",
                "confirmPassword", "Mail12345",
                "role", "STUDENT");
        postJson("/api/auth/register", null, form).andExpect(status().isOk());
        postJson("/api/auth/register", null, form).andExpect(status().isConflict());
    }
}
