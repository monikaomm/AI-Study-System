package com.studyplan.api;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.Date;

import org.junit.jupiter.api.Test;

import com.studyplan.support.ApiTestBase;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;

/** 用例规约 5.3 安全 / 权限测试：S1、S8 与角色路由强绑定（UC-C-02 E5/E6） */
class SecurityApiTest extends ApiTestBase {

    private static final String TEST_SECRET = "test-only-jwt-secret-not-for-production-0123456789";

    @Test
    void missingTokenIs401() throws Exception {
        getWith("/api/auth/me", null).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("请先登录"));
    }

    @Test
    void garbageTokenIs401() throws Exception {
        getWith("/api/auth/me", "not-a-jwt").andExpect(status().isUnauthorized());
    }

    @Test
    void tokenSignedWithAnotherKeyIs401() throws Exception {
        String forged = Jwts.builder().subject("2").claim("role", "TEACHER").claim("ver", 1)
                .expiration(new Date(System.currentTimeMillis() + 60_000))
                .signWith(Keys.hmacShaKeyFor("attacker-secret-attacker-secret-attacker".getBytes(StandardCharsets.UTF_8)))
                .compact();
        getWith("/api/teacher/classes", forged).andExpect(status().isUnauthorized());
    }

    @Test
    void expiredTokenIs401() throws Exception {
        String expired = Jwts.builder().subject("1").claim("role", "STUDENT").claim("ver", 1)
                .issuedAt(new Date(System.currentTimeMillis() - 7_200_000))
                .expiration(new Date(System.currentTimeMillis() - 1_000))
                .signWith(Keys.hmacShaKeyFor(TEST_SECRET.getBytes(StandardCharsets.UTF_8)))
                .compact();
        getWith("/api/auth/me", expired).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("登录已过期，请重新登录"));
    }

    @Test
    void tamperedRoleClaimDoesNotGrantAccess() throws Exception {
        // 用真密钥签发"学生 id + 教师角色"的 token：服务端以数据库角色为准，仍然 403
        String token = Jwts.builder().subject("1").claim("role", "TEACHER").claim("ver", 1)
                .expiration(new Date(System.currentTimeMillis() + 60_000))
                .signWith(Keys.hmacShaKeyFor(TEST_SECRET.getBytes(StandardCharsets.UTF_8)))
                .compact();
        getWith("/api/teacher/classes", token).andExpect(status().isForbidden());
    }

    @Test
    void studentCannotCallTeacherApi() throws Exception {
        getWith("/api/teacher/classes", studentToken()).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("资源不存在或无权访问"));
    }

    @Test
    void parentCannotCallTeacherOrStudentApi() throws Exception {
        String parent = parentToken();
        getWith("/api/teacher/classes", parent).andExpect(status().isForbidden());
        getWith("/api/student/profile", parent).andExpect(status().isForbidden());
    }

    @Test
    void teacherCannotCallParentApi() throws Exception {
        getWith("/api/parent/children", teacherToken()).andExpect(status().isForbidden());
    }

    @Test
    void teacherSeesOwnClasses() throws Exception {
        getWith("/api/teacher/classes", teacherToken()).andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].name").value("八年级 3 班"))
                .andExpect(jsonPath("$.data[0].inviteCode").value("AB12CD"));
    }

    @Test
    void parentSeesBoundChild() throws Exception {
        getWith("/api/parent/children", parentToken()).andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].studentId").value(1))
                .andExpect(jsonPath("$.data[0].relation").value("母亲"));
    }

    @Test
    void newTeacherSeesNoClasses() throws Exception {
        String token = registerUser("13512340000", "TEACHER");
        getWith("/api/teacher/classes", token).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(0));
    }
}
