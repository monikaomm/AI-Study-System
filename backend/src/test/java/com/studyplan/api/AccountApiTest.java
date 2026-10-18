package com.studyplan.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.ResultActions;

import com.fasterxml.jackson.databind.JsonNode;
import com.studyplan.support.ApiTestBase;

/**
 * UC-C-04 账号管理（三端共用）/ UC-P-09 家长管理孩子。
 * seed.sql：学生 1 在班级 1（教师 2 的班），家长 3 已绑定学生 1；三个账号密码都是 Test1234。
 */
class AccountApiTest extends ApiTestBase {

    private static final String A = "/api/account";

    private static byte[] png(int size) {
        byte[] b = new byte[Math.max(size, 16)];
        byte[] sig = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A};
        System.arraycopy(sig, 0, b, 0, sig.length);
        return b;
    }

    private ResultActions avatar(String token, byte[] bytes) throws Exception {
        return mvc.perform(auth(multipart(A + "/avatar").file(new MockMultipartFile("file", "me.png", "image/png", bytes)), token));
    }

    private ResultActions changePassword(String token, String oldPwd, String newPwd) throws Exception {
        return postJson(A + "/password", token, Map.of("oldPassword", oldPwd, "newPassword", newPwd, "confirmPassword", newPwd));
    }

    // ------------------------------------------------------------------ 资料

    @Test
    void viewAndRenameForEveryRole() throws Exception {
        for (String phone : new String[] {STUDENT_PHONE, TEACHER_PHONE, PARENT_PHONE}) {
            String t = login(phone, DEMO_PASSWORD);
            getWith(A, t).andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.phone").value(phone.substring(0, 3) + "****" + phone.substring(7)));
            putJson(A + "/nickname", t, Map.of("nickname", "  新名字  ")).andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.nickname").value("新名字"));
        }
        String t = studentToken();
        putJson(A + "/nickname", t, Map.of("nickname", " ")).andExpect(status().isBadRequest());
        putJson(A + "/nickname", t, Map.of("nickname", "一".repeat(33))).andExpect(status().isBadRequest());
        putJson(A + "/nickname", t, Map.of("nickname", "一".repeat(32))).andExpect(status().isOk());
        getWith(A, null).andExpect(status().isUnauthorized());
    }

    @Test
    void avatarIsAnImageOnlyTheOwnerCanRead() throws Exception {
        String t = studentToken();
        String url = body(avatar(t, png(1024)).andExpect(status().isOk())).at("/data/avatarUrl").asText();
        assertThat(url).startsWith("/api/files/");
        assertThat(jdbc.queryForObject("SELECT biz_type FROM file_record WHERE id = ?", String.class,
                Long.parseLong(url.substring("/api/files/".length())))).isEqualTo("AVATAR");
        getWith(url, t).andExpect(status().isOk());
        getWith(url, parentToken()).andExpect(status().isForbidden());

        avatar(t, "not an image".getBytes()).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("只支持 JPG / PNG / WEBP 图片"));
        avatar(t, png(2 * 1024 * 1024 + 1)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("头像图片不能超过 2MB"));
        avatar(t, png(2 * 1024 * 1024)).andExpect(status().isOk());
        mvc.perform(auth(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete(A + "/avatar"), t))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.avatarUrl").isEmpty());
    }

    // ------------------------------------------------------------------ 密码

    @Test
    void changePasswordInvalidatesOtherSessions() throws Exception {
        String t = studentToken();
        String other = studentToken(); // 另一台设备
        changePassword(t, "Wrong1234", "Newpass99").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("OLD_PASSWORD_WRONG"));
        changePassword(t, DEMO_PASSWORD, DEMO_PASSWORD).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("新密码不能与原密码相同"));
        changePassword(t, DEMO_PASSWORD, "short1").andExpect(status().isBadRequest());
        postJson(A + "/password", t, Map.of("oldPassword", DEMO_PASSWORD, "newPassword", "Newpass99", "confirmPassword", "Newpass98"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value("两次输入的新密码不一致"));

        String fresh = body(changePassword(t, DEMO_PASSWORD, "Newpass99").andExpect(status().isOk())).at("/data/token").asText();
        getWith(A, other).andExpect(status().isUnauthorized());
        getWith(A, t).andExpect(status().isUnauthorized());
        getWith(A, fresh).andExpect(status().isOk()).andExpect(jsonPath("$.data.pwdUpdateAt").isNotEmpty());
        postJson("/api/auth/login", null, Map.of("phone", STUDENT_PHONE, "password", DEMO_PASSWORD)).andExpect(status().isBadRequest());
        login(STUDENT_PHONE, "Newpass99");
    }

    @Test
    void wrongPasswordsInAccountSettingsShareTheLoginLockout() throws Exception {
        String t = studentToken();
        for (int i = 0; i < 4; i++) {
            changePassword(t, "Wrong1234", "Newpass99").andExpect(status().isBadRequest());
        }
        changePassword(t, "Wrong1234", "Newpass99").andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("ACCOUNT_LOCKED"));
        // 锁定期间登录与再次核对都被拒，即使密码正确
        postJson("/api/auth/login", null, Map.of("phone", STUDENT_PHONE, "password", DEMO_PASSWORD))
                .andExpect(status().isTooManyRequests());
        changePassword(t, DEMO_PASSWORD, "Newpass99").andExpect(status().isTooManyRequests());
    }

    // ------------------------------------------------------------------ 手机号

    @Test
    void changePhoneWithPasswordAndCodeFromTheNewNumber() throws Exception {
        String t = parentToken();
        postJson(A + "/phone/code", t, Map.of("newPhone", TEACHER_PHONE)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PHONE_REGISTERED"));
        postJson(A + "/phone/code", t, Map.of("newPhone", PARENT_PHONE)).andExpect(status().isBadRequest());
        postJson(A + "/phone/code", t, Map.of("newPhone", "12345")).andExpect(status().isBadRequest());

        String code = body(postJson(A + "/phone/code", t, Map.of("newPhone", "13622220001")).andExpect(status().isOk()))
                .at("/data/devCode").asText();
        putJson(A + "/phone", t, Map.of("newPhone", "13622220001", "code", code, "password", "Wrong1234"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("PASSWORD_WRONG"));
        putJson(A + "/phone", t, Map.of("newPhone", "13622220001", "code", code.equals("000000") ? "111111" : "000000",
                "password", DEMO_PASSWORD)).andExpect(status().isBadRequest());
        // 输错后重新获取一条（60 秒内不能重发，测试里把上一条的发送时间往前挪）
        jdbc.update("UPDATE sms_code SET create_time = DATE_SUB(create_time, INTERVAL 2 MINUTE) WHERE phone = '13622220001'");
        code = body(postJson(A + "/phone/code", t, Map.of("newPhone", "13622220001"))).at("/data/devCode").asText();
        putJson(A + "/phone", t, Map.of("newPhone", "13622220001", "code", code, "password", DEMO_PASSWORD))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.phone").value("136****0001"));

        getWith(A, t).andExpect(status().isOk()); // 登录态不受影响
        login("13622220001", DEMO_PASSWORD);
        postJson("/api/auth/login", null, Map.of("phone", PARENT_PHONE, "password", DEMO_PASSWORD)).andExpect(status().isBadRequest());
    }

    // ------------------------------------------------------------------ 注销

    @Test
    void deletingAStudentReleasesClassAndParentAndThePhoneNumber() throws Exception {
        String t = studentToken();
        postJson(A + "/delete", t, Map.of("password", "Wrong1234")).andExpect(status().isBadRequest());
        postJson(A + "/delete", t, Map.of("password", DEMO_PASSWORD)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONFIRM_REQUIRED"))
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("退出所有班级")));
        assertThat(jdbc.queryForObject("SELECT deleted_at IS NULL FROM `user` WHERE id = 1", Boolean.class)).isTrue();

        postJson(A + "/delete", t, Map.of("password", DEMO_PASSWORD, "confirm", true)).andExpect(status().isOk());
        getWith(A, t).andExpect(status().isUnauthorized());
        postJson("/api/auth/login", null, Map.of("phone", STUDENT_PHONE, "password", DEMO_PASSWORD)).andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("SELECT phone FROM `user` WHERE id = 1", String.class)).isEqualTo("D1");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM class_member WHERE student_id = 1", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT member_count FROM clazz WHERE id = 1", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT status FROM family_binding WHERE student_id = 1", String.class)).isEqualTo("UNBOUND");
        // 学习数据按逻辑删除保留
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM wrong_question WHERE student_id = 1", Integer.class)).isPositive();
        // 家长收到通知且不能再看
        String p = parentToken();
        getWith("/api/notifications?type=BIND", p).andExpect(jsonPath("$.data.records[0].subType").value("BIND_UNBOUND"));
        getWith("/api/parent/children/1/plan", p).andExpect(status().isForbidden());
        // 原手机号可以重新注册
        registerUser(STUDENT_PHONE, "STUDENT");
    }

    @Test
    void teacherWithClassesMustHandThemOverFirst() throws Exception {
        postJson(A + "/delete", teacherToken(), Map.of("password", DEMO_PASSWORD, "confirm", true)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("HAS_CLASSES"));
        String fresh = registerUser("13622220002", "TEACHER");
        postJson(A + "/delete", fresh, Map.of("password", "Abcd1234", "confirm", true)).andExpect(status().isOk());
    }

    @Test
    void deletingAParentUnbindsAndTellsTheChild() throws Exception {
        String p = parentToken();
        postJson(A + "/delete", p, Map.of("password", DEMO_PASSWORD, "confirm", true)).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT status FROM family_binding WHERE parent_id = 3", String.class)).isEqualTo("UNBOUND");
        JsonNode n = body(getWith("/api/notifications?type=BIND", studentToken())).at("/data/records/0");
        assertThat(n.get("title").asText()).contains("已注销账号");
    }

    // ------------------------------------------------------------------ UC-P-09 管理多个孩子

    @Test
    void parentRenamesTheRelationOfABoundChildOnly() throws Exception {
        String p = parentToken();
        long id = jdbc.queryForObject("SELECT id FROM family_binding WHERE parent_id = 3 AND student_id = 1", Long.class);
        putJson("/api/parent/bindings/" + id + "/relation", p, Map.of("relation", "外婆")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.relation").value("外婆"));
        putJson("/api/parent/bindings/" + id + "/relation", p, Map.of("relation", "一二三四五六七八九十一二三四五六七"))
                .andExpect(status().isBadRequest());
        String other = registerUser("13622220003", "PARENT");
        putJson("/api/parent/bindings/" + id + "/relation", other, Map.of("relation", "x")).andExpect(status().isForbidden());
        getWith("/api/parent/children", p).andExpect(jsonPath("$.data[0].relation").value("外婆"));
    }
}
