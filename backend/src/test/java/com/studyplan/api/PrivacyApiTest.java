package com.studyplan.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.studyplan.support.ApiTestBase;

/**
 * UC-C-07 学情可见范围。
 * seed.sql：学生 1 的默认设置为答疑记录不开放；家长 3 的绑定上另存了一份同样的范围（单独设置）。
 */
class PrivacyApiTest extends ApiTestBase {

    private static final String P = "/api/student/privacy";
    private static final String CHILD = "/api/parent/children/1";

    private static Map<String, Object> scope(boolean wrong, boolean report, boolean plan, boolean qa) {
        return Map.of("wrong", wrong, "report", report, "plan", plan, "qa", qa);
    }

    private long bindingId() {
        return jdbc.queryForObject("SELECT id FROM family_binding WHERE parent_id = 3 AND student_id = 1", Long.class);
    }

    @Test
    void viewShowsDefaultAndEachParent() throws Exception {
        JsonNode v = body(getWith(P, studentToken()).andExpect(status().isOk())).get("data");
        assertThat(v.at("/defaultScope/qa").asBoolean()).isFalse();
        assertThat(v.at("/defaultScope/wrong").asBoolean()).isTrue();
        JsonNode p = v.get("parents").get(0);
        assertThat(p.get("bindingId").asLong()).isEqualTo(bindingId());
        assertThat(p.get("relation").asText()).isEqualTo("母亲");
        assertThat(p.get("followDefault").asBoolean()).isFalse();
    }

    @Test
    void defaultAppliesToParentsWhoFollowIt() throws Exception {
        String s = studentToken();
        String parent = parentToken();
        // 家长单独设置优先：改默认不影响这位家长
        putJson(P + "/default", s, scope(false, true, true, false)).andExpect(status().isOk());
        getWith(CHILD + "/wrong-questions", parent).andExpect(status().isOk());
        // 改回跟随默认后，错题对家长关闭
        putJson(P + "/parents/" + bindingId(), s, Map.of("followDefault", true)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.parents[0].followDefault").value(true))
                .andExpect(jsonPath("$.data.parents[0].scope.wrong").value(false));
        getWith(CHILD + "/wrong-questions", parent).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("SCOPE_HIDDEN"));
        getWith(CHILD + "/plan", parent).andExpect(status().isOk());
        // 重新打开
        putJson(P + "/default", s, scope(true, true, true, true)).andExpect(status().isOk());
        getWith(CHILD + "/wrong-questions", parent).andExpect(status().isOk());
    }

    @Test
    void perParentSettingOverridesDefaultAndNarrowingNotifiesTheParent() throws Exception {
        String s = studentToken();
        String parent = parentToken();
        putJson(P + "/parents/" + bindingId(), s, Map.of("followDefault", false, "scope", scope(true, false, true, false)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.parents[0].scope.report").value(false));
        getWith(CHILD + "/reports", parent).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("SCOPE_HIDDEN"));
        getWith(CHILD + "/weakness", parent).andExpect(status().isForbidden());
        getWith(CHILD + "/wrong-questions", parent).andExpect(status().isOk());
        JsonNode n = body(getWith("/api/notifications?type=SYSTEM", parent)).at("/data/records/0");
        assertThat(n.get("subType").asText()).isEqualTo("PRIVACY");

        // 放宽不发通知
        int before = jdbc.queryForObject("SELECT COUNT(*) FROM notification WHERE receiver_id = 3 AND sub_type = 'PRIVACY'", Integer.class);
        putJson(P + "/parents/" + bindingId(), s, Map.of("followDefault", false, "scope", scope(true, true, true, true)))
                .andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM notification WHERE receiver_id = 3 AND sub_type = 'PRIVACY'", Integer.class))
                .isEqualTo(before);
    }

    @Test
    void nothingSetMeansEverythingIsOpen() throws Exception {
        jdbc.update("DELETE FROM user_visibility WHERE student_id = 1");
        jdbc.update("UPDATE family_binding SET visibility_scope = NULL WHERE student_id = 1");
        JsonNode v = body(getWith(P, studentToken())).get("data");
        assertThat(v.at("/defaultScope/qa").asBoolean()).isTrue();
        assertThat(v.at("/parents/0/followDefault").asBoolean()).isTrue();
        // 第一次保存默认设置：新建一行
        putJson(P + "/default", studentToken(), scope(true, true, false, true)).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM user_visibility WHERE student_id = 1 AND parent_id IS NULL", Integer.class))
                .isEqualTo(1);
        getWith(CHILD + "/plan", parentToken()).andExpect(status().isForbidden());
    }

    @Test
    void invalidRequestsAndOtherPeoplesBindings() throws Exception {
        String s = studentToken();
        Map<String, Object> missing = new HashMap<>(scope(true, true, true, true));
        missing.remove("qa");
        putJson(P + "/default", s, missing).andExpect(status().isBadRequest());
        putJson(P + "/parents/" + bindingId(), s, Map.of("followDefault", false)).andExpect(status().isBadRequest());

        String other = registerUser("13633330001", "STUDENT");
        String foreign = body(putJson(P + "/parents/" + bindingId(), other, Map.of("followDefault", true))
                .andExpect(status().isForbidden())).toString();
        String none = body(putJson(P + "/parents/999999", other, Map.of("followDefault", true))
                .andExpect(status().isForbidden())).toString();
        assertThat(foreign).isEqualTo(none);
        // 已解绑的不能再设置
        jdbc.update("UPDATE family_binding SET status = 'UNBOUND' WHERE id = ?", bindingId());
        putJson(P + "/parents/" + bindingId(), s, Map.of("followDefault", true)).andExpect(status().isForbidden());
        getWith(P, s).andExpect(jsonPath("$.data.parents").isEmpty());

        getWith(P, parentToken()).andExpect(status().isForbidden());
        getWith(P, teacherToken()).andExpect(status().isForbidden());
    }
}
