package com.studyplan.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.studyplan.support.ApiTestBase;

/**
 * UC-T-02 班级管理 / UC-S-11 加入班级 / 安全测试 S6。
 * seed.sql：教师 2 的班级 1「八年级 3 班」，邀请码 AB12CD，成员只有学生 1。
 */
class ClassApiTest extends ApiTestBase {

    private static final String T = "/api/teacher/classes";

    private long studentId(String phone) {
        return jdbc.queryForObject("SELECT id FROM `user` WHERE phone = ?", Long.class, phone);
    }

    private JsonNode join(String token, String code) throws Exception {
        return body(postJson("/api/student/classes/join", token, Map.of("inviteCode", code)));
    }

    @Test
    void createClassWithInviteCodeAndNameLimits() throws Exception {
        String t = teacherToken();
        String twenty = "一二三四五六七八九十一二三四五六七八九十";
        JsonNode c = body(postJson(T, t, Map.of("name", twenty, "grade", "八年级", "subjectId", 1))
                .andExpect(status().isOk())).get("data");
        assertThat(c.get("inviteCode").asText()).matches("[A-Za-z0-9]{6}");
        assertThat(c.get("memberCount").asInt()).isZero();
        assertThat(c.get("subjectName").asText()).isEqualTo("数学");
        assertThat(c.get("warning").isNull()).isTrue();

        postJson(T, t, Map.of("name", twenty + "一")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("班级名称需为 1~20 字"));
        postJson(T, t, Map.of("name", "")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("请填写班级名称"));
        postJson(T, t, Map.of("name", "   ")).andExpect(status().isBadRequest());
        // 同名班级：允许，但提示（E2）
        postJson(T, t, Map.of("name", "八年级 3 班")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.warning").value("已存在同名班级"));
        getWith(T, t).andExpect(jsonPath("$.data.length()").value(3));
    }

    @Test
    void joinApproveAndIdempotentReapply() throws Exception {
        String s = registerUser("13511110001", "STUDENT");
        JsonNode r = join(s, "AB12CD").get("data");
        assertThat(r.get("status").asText()).isEqualTo("PENDING");
        assertThat(r.get("className").asText()).isEqualTo("八年级 3 班");
        // 重复申请幂等（E4）：仍只有一条待确认
        assertThat(join(s, "AB12CD").at("/data/status").asText()).isEqualTo("PENDING");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM class_join_request WHERE clazz_id = 1 AND status = 'PENDING'", Integer.class))
                .isEqualTo(1);
        getWith("/api/student/classes", s).andExpect(jsonPath("$.data[0].status").value("PENDING"));

        String t = teacherToken();
        JsonNode pending = body(getWith(T + "/1/join-requests", t)).get("data");
        assertThat(pending).hasSize(1);
        long reqId = pending.get(0).get("id").asLong();
        postJson(T + "/1/join-requests/" + reqId + "/approve", t, Map.of()).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("APPROVED"));
        postJson(T + "/1/join-requests/" + reqId + "/approve", t, Map.of()).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("REQUEST_HANDLED"));

        // 已在班级中：再申请也幂等
        assertThat(join(s, "AB12CD").at("/data/message").asText()).isEqualTo("已在班级中");
        getWith(T + "/1", t).andExpect(jsonPath("$.data.memberCount").value(2));
        JsonNode members = body(getWith(T + "/1/members", t)).get("data");
        assertThat(members).hasSize(2);
        assertThat(members.get(0).get("wrongCount").asInt()).isEqualTo(3);
        getWith("/api/student/classes", s).andExpect(jsonPath("$.data[0].status").value("MEMBER"))
                .andExpect(jsonPath("$.data[0].teacherName").value("演示教师"));
    }

    @Test
    void inviteCodeValidation() throws Exception {
        String s = registerUser("13511110002", "STUDENT");
        for (String bad : new String[] {"AB12C", "AB12CDE", "AB-12C"}) {
            postJson("/api/student/classes/join", s, Map.of("inviteCode", bad)).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value("邀请码无效"));
        }
        postJson("/api/student/classes/join", s, Map.of("inviteCode", "ZZ99ZZ")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_INVITE_CODE"));
        // 大小写不敏感（库的排序规则下邀请码不区分大小写唯一，见 README 假设）
        assertThat(join(s, "ab12cd").at("/data/status").asText()).isEqualTo("PENDING");
    }

    @Test
    void resetInviteCodeInvalidatesOldOne() throws Exception {
        String t = teacherToken();
        String code = body(postJson(T + "/1/invite-code/reset", t, Map.of()).andExpect(status().isOk())).at("/data/inviteCode").asText();
        assertThat(code).matches("[A-Za-z0-9]{6}").isNotEqualTo("AB12CD");
        assertThat(jdbc.queryForObject("SELECT code_reset_at IS NOT NULL FROM clazz WHERE id = 1", Boolean.class)).isTrue();
        String s = registerUser("13511110003", "STUDENT");
        postJson("/api/student/classes/join", s, Map.of("inviteCode", "AB12CD")).andExpect(status().isBadRequest());
        assertThat(join(s, code).at("/data/status").asText()).isEqualTo("PENDING");
    }

    @Test
    void rejectThenReapplyAndApprove() throws Exception {
        String s = registerUser("13511110004", "STUDENT");
        String t = teacherToken();
        join(s, "AB12CD");
        long req1 = body(getWith(T + "/1/join-requests", t)).at("/data/0/id").asLong();
        postJson(T + "/1/join-requests/" + req1 + "/reject", t, Map.of("reason", "不是本班学生"))
                .andExpect(jsonPath("$.data.status").value("REJECTED"));
        getWith("/api/student/classes", s).andExpect(jsonPath("$.data[0].status").value("REJECTED"))
                .andExpect(jsonPath("$.data[0].reason").value("不是本班学生"));
        join(s, "AB12CD");
        long req2 = body(getWith(T + "/1/join-requests", t)).at("/data/0/id").asLong();
        postJson(T + "/1/join-requests/" + req2 + "/reject", t, Map.of()).andExpect(status().isOk());
        join(s, "AB12CD");
        long req3 = body(getWith(T + "/1/join-requests", t)).at("/data/0/id").asLong();
        postJson(T + "/1/join-requests/" + req3 + "/approve", t, Map.of()).andExpect(status().isOk());
        getWith(T + "/1/join-requests?status=ALL", t).andExpect(status().isOk());
    }

    @Test
    void removingMemberKeepsLearningDataAndAllowsRejoin() throws Exception {
        String t = teacherToken();
        int wrongBefore = jdbc.queryForObject("SELECT COUNT(*) FROM wrong_question WHERE student_id = 1", Integer.class);
        int answersBefore = jdbc.queryForObject("SELECT COUNT(*) FROM answer_record WHERE student_id = 1", Integer.class);
        mvc.perform(auth(delete(T + "/1/members/1"), t)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONFIRM_REQUIRED"))
                .andExpect(jsonPath("$.message").value("该生历史错题仍保留，仅解除班级归属，确认移除？"));
        mvc.perform(auth(delete(T + "/1/members/1?confirm=true"), t)).andExpect(status().isOk());
        getWith(T + "/1", t).andExpect(jsonPath("$.data.memberCount").value(0));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM wrong_question WHERE student_id = 1", Integer.class)).isEqualTo(wrongBefore);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM answer_record WHERE student_id = 1", Integer.class)).isEqualTo(answersBefore);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM paper_student WHERE student_id = 1", Integer.class)).isEqualTo(1);
        mvc.perform(auth(delete(T + "/1/members/1?confirm=true"), t)).andExpect(status().isForbidden());

        // 重新申请并通过（旧的"已通过"申请记录不会撞唯一键）
        String s = studentToken();
        join(s, "AB12CD");
        long req = body(getWith(T + "/1/join-requests", t)).at("/data/0/id").asLong();
        postJson(T + "/1/join-requests/" + req + "/approve", t, Map.of()).andExpect(status().isOk());
        postJson(T + "/1/join-requests/" + req + "/approve", t, Map.of()).andExpect(status().isConflict());
        getWith(T + "/1", t).andExpect(jsonPath("$.data.memberCount").value(1));
        mvc.perform(auth(delete(T + "/1/members/1?confirm=true"), t)).andExpect(status().isOk());
        join(s, "AB12CD");
        long again = body(getWith(T + "/1/join-requests", t)).at("/data/0/id").asLong();
        postJson(T + "/1/join-requests/" + again + "/approve", t, Map.of()).andExpect(status().isOk());
    }

    @Test
    void classWeakPointsForPaperGeneration() throws Exception {
        JsonNode weak = body(getWith(T + "/1/weak-points", teacherToken())).get("data");
        assertThat(weak.get(0).get("kpName").asText()).isEqualTo("根的判别式");
        assertThat(weak.get(0).get("studentCount").asInt()).isEqualTo(1);
    }

    @Test
    void s6_otherTeachersClassLooksExactlyLikeNotFound() throws Exception {
        String other = registerUser("13511110005", "TEACHER");
        for (String path : new String[] {"/1", "/1/members", "/1/join-requests", "/1/weak-points"}) {
            String mine = body(getWith(T + path, other).andExpect(status().isForbidden())).toString();
            String missing = body(getWith(T + path.replace("/1", "/999999"), other).andExpect(status().isForbidden())).toString();
            assertThat(mine).isEqualTo(missing).contains("资源不存在或无权访问");
        }
        postJson(T + "/1/invite-code/reset", other, Map.of()).andExpect(status().isForbidden());
        mvc.perform(auth(delete(T + "/1/members/1?confirm=true"), other)).andExpect(status().isForbidden());
        assertThat(jdbc.queryForObject("SELECT invite_code FROM clazz WHERE id = 1", String.class)).isEqualTo("AB12CD");
        assertThat(studentId(STUDENT_PHONE)).isEqualTo(1);
        // 学生 / 家长不能调用教师班级接口
        getWith(T + "/1/members", studentToken()).andExpect(status().isForbidden());
        getWith(T + "/1/members", parentToken()).andExpect(status().isForbidden());
    }
}
