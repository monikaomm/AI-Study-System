package com.studyplan.support;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import java.util.Map;

import javax.sql.DataSource;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * 接口级集成测试基类：真实 Spring 容器 + 真实 MySQL（study_plan_test），每个测试前重建库。
 * 演示账号见 seed.sql：学生 13800000001 / 教师 13900000002 / 家长 13700000003，密码均为 Test1234。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
public abstract class ApiTestBase {

    protected static final String STUDENT_PHONE = "13800000001";
    protected static final String TEACHER_PHONE = "13900000002";
    protected static final String PARENT_PHONE = "13700000003";
    protected static final String DEMO_PASSWORD = "Test1234";

    @Autowired
    protected MockMvc mvc;
    @Autowired
    protected ObjectMapper om;
    @Autowired
    protected JdbcTemplate jdbc;
    @Autowired
    private DataSource dataSource;

    @BeforeEach
    void resetDatabase() {
        TestDatabase.reset(dataSource);
    }

    protected ResultActions postJson(String url, String token, Object body) throws Exception {
        return mvc.perform(auth(post(url), token).contentType(MediaType.APPLICATION_JSON).content(om.writeValueAsString(body)));
    }

    protected ResultActions putJson(String url, String token, Object body) throws Exception {
        return mvc.perform(auth(put(url), token).contentType(MediaType.APPLICATION_JSON).content(om.writeValueAsString(body)));
    }

    protected ResultActions getWith(String url, String token) throws Exception {
        return mvc.perform(auth(get(url), token));
    }

    protected static MockHttpServletRequestBuilder auth(MockHttpServletRequestBuilder b, String token) {
        return token == null ? b : b.header("Authorization", "Bearer " + token);
    }

    protected JsonNode body(ResultActions result) throws Exception {
        return om.readTree(result.andReturn().getResponse().getContentAsString());
    }

    protected String login(String phone, String password) throws Exception {
        ResultActions r = postJson("/api/auth/login", null, Map.of("phone", phone, "password", password));
        JsonNode node = body(r);
        if (r.andReturn().getResponse().getStatus() != 200) {
            throw new IllegalStateException("登录失败：" + node);
        }
        return node.at("/data/token").asText();
    }

    protected String studentToken() throws Exception {
        return login(STUDENT_PHONE, DEMO_PASSWORD);
    }

    protected String teacherToken() throws Exception {
        return login(TEACHER_PHONE, DEMO_PASSWORD);
    }

    protected String parentToken() throws Exception {
        return login(PARENT_PHONE, DEMO_PASSWORD);
    }

    /** 走真实注册流程新建一个账号（验证码在测试配置下随响应返回），返回 token */
    protected String registerUser(String phone, String role) throws Exception {
        JsonNode sms = body(postJson("/api/auth/sms-code", null, Map.of("phone", phone, "scene", "REGISTER")));
        String code = sms.at("/data/devCode").asText();
        JsonNode reg = body(postJson("/api/auth/register", null, Map.of(
                "phone", phone, "code", code, "password", "Abcd1234", "confirmPassword", "Abcd1234",
                "role", role, "grade", "八年级")));
        if (!"OK".equals(reg.at("/code").asText())) {
            throw new IllegalStateException("注册失败：" + reg);
        }
        return reg.at("/data/token").asText();
    }
}
