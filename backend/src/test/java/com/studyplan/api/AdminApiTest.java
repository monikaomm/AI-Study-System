package com.studyplan.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.fasterxml.jackson.databind.JsonNode;
import com.studyplan.support.ApiTestBase;

/**
 * UC-C-08 / UC-A-01~06 后台管理。
 *
 * <p>seed.sql 的第四个演示账号是管理员（13600000004），密码同样 Test1234。
 * 安全要点：/api/admin/** 由 AuthInterceptor 按路径前缀强制只允许 ADMIN，这里逐角色验证越权一律 403。
 */
class AdminApiTest extends ApiTestBase {

    private static final String B = "/api/admin";
    private static final String ADMIN_PHONE = "13600000004";

    private String admin() throws Exception {
        return login(ADMIN_PHONE, DEMO_PASSWORD);
    }

    private long adminId() {
        return jdbc.queryForObject("SELECT id FROM user WHERE phone = ?", Long.class, ADMIN_PHONE);
    }

    private long studentId() {
        return jdbc.queryForObject("SELECT id FROM user WHERE phone = ?", Long.class, STUDENT_PHONE);
    }

    private ResultActions del(String url, String token) throws Exception {
        MockHttpServletRequestBuilder b = delete(url);
        return mvc.perform(auth(b, token));
    }

    // ---------------- 角色守卫 ----------------

    @Test
    void onlyAdminCanReachAdminApi() throws Exception {
        getWith(B + "/overview", studentToken()).andExpect(status().isForbidden());
        getWith(B + "/overview", teacherToken()).andExpect(status().isForbidden());
        getWith(B + "/overview", parentToken()).andExpect(status().isForbidden());
        getWith(B + "/overview", null).andExpect(status().isUnauthorized());
        getWith(B + "/overview", admin()).andExpect(status().isOk());
    }

    @Test
    void adminTokenCannotCallStudentApi() throws Exception {
        getWith("/api/student/profile", admin()).andExpect(status().isForbidden());
    }

    // ---------------- 概览 ----------------

    @Test
    void overviewCountsSeedData() throws Exception {
        JsonNode d = body(getWith(B + "/overview", admin()).andExpect(status().isOk())).get("data");
        assertThat(d.get("users").asLong()).isEqualTo(4);
        assertThat(d.get("students").asLong()).isEqualTo(1);
        assertThat(d.get("teachers").asLong()).isEqualTo(1);
        assertThat(d.get("parents").asLong()).isEqualTo(1);
        assertThat(d.get("admins").asLong()).isEqualTo(1);
        assertThat(d.get("questions").asLong()).isEqualTo(31);
        assertThat(d.get("pendingAudits").asLong()).isEqualTo(1);
        assertThat(d.get("classes").asLong()).isEqualTo(1);
        assertThat(d.get("papers").asLong()).isEqualTo(1);
    }

    // ---------------- UC-A-01 用户管理 ----------------

    @Test
    void listUsersWithFilters() throws Exception {
        JsonNode all = body(getWith(B + "/users", admin()).andExpect(status().isOk())).get("data");
        assertThat(all.get("total").asLong()).isEqualTo(4);

        JsonNode students = body(getWith(B + "/users?role=STUDENT", admin())).get("data");
        assertThat(students.get("total").asLong()).isEqualTo(1);
        assertThat(students.at("/records/0/phone").asText()).isEqualTo(STUDENT_PHONE);

        JsonNode byKeyword = body(getWith(B + "/users?keyword=136000", admin())).get("data");
        assertThat(byKeyword.get("total").asLong()).isEqualTo(1);
        assertThat(byKeyword.at("/records/0/role").asText()).isEqualTo("ADMIN");
    }

    @Test
    void userDetailShowsRelations() throws Exception {
        JsonNode d = body(getWith(B + "/users/" + studentId(), admin()).andExpect(status().isOk())).get("data");
        assertThat(d.get("role").asText()).isEqualTo("STUDENT");
        assertThat(d.get("wrongQuestions").asLong()).isEqualTo(4);
        assertThat(d.get("plans").asLong()).isEqualTo(1);
        getWith(B + "/users/999999", admin()).andExpect(status().isNotFound());
    }

    @Test
    void disabledAccountCannotLogin() throws Exception {
        long id = studentId();
        putJson(B + "/users/" + id + "/status", admin(), Map.of("status", 0))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value(0));

        postJson("/api/auth/login", null, Map.of("phone", STUDENT_PHONE, "password", DEMO_PASSWORD))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCOUNT_DISABLED"));

        putJson(B + "/users/" + id + "/status", admin(), Map.of("status", 1)).andExpect(status().isOk());
        assertThat(login(STUDENT_PHONE, DEMO_PASSWORD)).isNotBlank();
    }

    @Test
    void cannotDisableSelf() throws Exception {
        putJson(B + "/users/" + adminId() + "/status", admin(), Map.of("status", 0))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SELF_OPERATION"));
    }

    @Test
    void statusMustBeZeroOrOne() throws Exception {
        putJson(B + "/users/" + studentId() + "/status", admin(), Map.of("status", 7))
                .andExpect(status().isBadRequest());
    }

    // ---------------- UC-A-02 题源审核 ----------------

    @Test
    void reviewPendingQuestionApproves() throws Exception {
        String t = admin();
        JsonNode pending = body(getWith(B + "/question-audits?status=PENDING", t)).get("data");
        assertThat(pending.get("total").asLong()).isEqualTo(1);
        long auditId = pending.at("/records/0/id").asLong();
        long questionId = pending.at("/records/0/questionId").asLong();

        postJson(B + "/question-audits/" + auditId + "/review", t,
                Map.of("approve", true, "opinion", "题目清晰，可用")).andExpect(status().isOk());

        assertThat(auditRowStatus(auditId)).isEqualTo("APPROVED");
        assertThat(questionAuditStatus(questionId)).isEqualTo(2);

        JsonNode after = body(getWith(B + "/question-audits?status=PENDING", t)).get("data");
        assertThat(after.get("total").asLong()).isZero();

        postJson(B + "/question-audits/" + auditId + "/review", t, Map.of("approve", true))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ALREADY_REVIEWED"));
    }

    @Test
    void rejectRequiresOpinionAndMarksQuestionUnusable() throws Exception {
        String t = admin();
        JsonNode pending = body(getWith(B + "/question-audits?status=PENDING", t)).get("data");
        long auditId = pending.at("/records/0/id").asLong();
        long questionId = pending.at("/records/0/questionId").asLong();

        postJson(B + "/question-audits/" + auditId + "/review", t, Map.of("approve", false))
                .andExpect(status().isBadRequest());

        postJson(B + "/question-audits/" + auditId + "/review", t,
                Map.of("approve", false, "opinion", "题干有歧义")).andExpect(status().isOk());

        assertThat(auditRowStatus(auditId)).isEqualTo("REJECTED");
        assertThat(questionAuditStatus(questionId)).isZero();
    }

    private String auditRowStatus(long auditId) {
        return jdbc.queryForObject("SELECT status FROM question_audit WHERE id = ?", String.class, auditId);
    }

    private int questionAuditStatus(long questionId) {
        return jdbc.queryForObject("SELECT audit_status FROM question WHERE id = ?", Integer.class, questionId);
    }

    // ---------------- UC-A-03 知识点维护 ----------------

    @Test
    void knowledgePointCrudWithGuards() throws Exception {
        String t = admin();
        JsonNode created = body(postJson(B + "/knowledge-points", t,
                Map.of("subjectId", 1, "name", "测试章节")).andExpect(status().isOk())).get("data");
        long chapterId = created.get("id").asLong();
        assertThat(created.get("level").asInt()).isEqualTo(1);

        JsonNode child = body(postJson(B + "/knowledge-points", t,
                Map.of("subjectId", 1, "name", "测试小节", "parentId", chapterId)).andExpect(status().isOk())).get("data");
        long childId = child.get("id").asLong();
        assertThat(child.get("level").asInt()).isEqualTo(2);

        // 有下级不能删
        del(B + "/knowledge-points/" + chapterId, t)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("HAS_CHILDREN"));

        // 不能把章节挂到自己的子节点下面
        putJson(B + "/knowledge-points/" + chapterId, t, Map.of("parentId", childId))
                .andExpect(status().isBadRequest());

        // 改名
        putJson(B + "/knowledge-points/" + chapterId, t, Map.of("name", "测试章节改名"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("测试章节改名"));

        // 自底向上删除
        del(B + "/knowledge-points/" + childId, t).andExpect(status().isOk());
        del(B + "/knowledge-points/" + chapterId, t).andExpect(status().isOk());
    }

    @Test
    void cannotDeleteKnowledgePointInUse() throws Exception {
        long usedKp = jdbc.queryForObject("SELECT kp_id FROM question WHERE id = 8", Long.class);
        del(B + "/knowledge-points/" + usedKp, admin()).andExpect(status().isConflict());
    }

    @Test
    void topLevelCannotDeclareLevelTwo() throws Exception {
        postJson(B + "/knowledge-points", admin(), Map.of("subjectId", 1, "name", "X", "level", 2))
                .andExpect(status().isBadRequest());
    }

    // ---------------- UC-A-05 公告 ----------------

    @Test
    void announcementBroadcastAndRevoke() throws Exception {
        String t = admin();
        int before = studentNotifications();

        JsonNode sent = body(postJson(B + "/announcements", t,
                Map.of("title", "期末考试安排", "content", "1 月 10 日上午 9 点")).andExpect(status().isOk())).get("data");
        assertThat(sent.get("receivers").asInt()).isEqualTo(3); // 学生 + 教师 + 家长，不含管理员
        long groupId = sent.get("groupId").asLong();
        assertThat(studentNotifications()).isEqualTo(before + 1);

        JsonNode list = body(getWith(B + "/announcements", t)).get("data");
        assertThat(list.get("total").asLong()).isEqualTo(1);
        assertThat(list.at("/records/0/title").asText()).isEqualTo("期末考试安排");
        assertThat(list.at("/records/0/receivers").asInt()).isEqualTo(3);

        // 学生能在通知里看到这条公告
        JsonNode mine = body(getWith("/api/notifications", login(STUDENT_PHONE, DEMO_PASSWORD))).get("data");
        boolean seen = false;
        for (JsonNode n : mine.get("records")) {
            if ("期末考试安排".equals(n.get("title").asText())) {
                seen = true;
            }
        }
        assertThat(seen).isTrue();

        // 撤回：按批次删光
        del(B + "/announcements/" + groupId, t)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.deleted").value(3));
        assertThat(studentNotifications()).isEqualTo(before);
        assertThat(body(getWith(B + "/announcements", t)).get("data").get("total").asLong()).isZero();
    }

    @Test
    void announcementValidation() throws Exception {
        postJson(B + "/announcements", admin(), Map.of("title", "x", "content", "y", "role", "ADMIN"))
                .andExpect(status().isBadRequest());
        postJson(B + "/announcements", admin(), Map.of("title", "", "content", "y"))
                .andExpect(status().isBadRequest());
    }

    private int studentNotifications() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM notification WHERE receiver_id = ?",
                Integer.class, studentId());
    }

    // ---------------- UC-A-06 内容审核 ----------------

    @Test
    void contentAuditTogglesQaAndMessage() throws Exception {
        String t = admin();
        long qaId = jdbc.queryForObject("SELECT id FROM qa_record ORDER BY id LIMIT 1", Long.class);

        postJson(B + "/content/qa/" + qaId + "/audit", t, Map.of("auditStatus", 0)).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT audit_status FROM qa_record WHERE id = ?", Integer.class, qaId)).isZero();
        JsonNode blocked = body(getWith(B + "/content?kind=QA&auditStatus=0", t)).get("data");
        assertThat(blocked.get("total").asLong()).isEqualTo(1);

        postJson(B + "/content/qa/" + qaId + "/audit", t, Map.of("auditStatus", 1)).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT audit_status FROM qa_record WHERE id = ?", Integer.class, qaId))
                .isEqualTo(1);

        long msgId = jdbc.queryForObject("SELECT id FROM message ORDER BY id LIMIT 1", Long.class);
        postJson(B + "/content/message/" + msgId + "/audit", t, Map.of("auditStatus", 0)).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT audit_status FROM message WHERE id = ?", Integer.class, msgId)).isZero();

        postJson(B + "/content/qa/" + qaId + "/audit", t, Map.of("auditStatus", 5))
                .andExpect(status().isBadRequest());
        postJson(B + "/content/qa/999999/audit", t, Map.of("auditStatus", 1))
                .andExpect(status().isNotFound());
    }

    // ---------------- UC-A-04 AI 配置 ----------------

    @Test
    void aiConfigIsReadOnlyAndShowsMock() throws Exception {
        JsonNode d = body(getWith(B + "/ai-config", admin()).andExpect(status().isOk())).get("data");
        assertThat(d.get("mock").asBoolean()).isTrue();
        assertThat(d.get("provider").asText()).startsWith("Mock");
        assertThat(d.get("timeoutMillis").asLong()).isEqualTo(500); // application-test.yml 把超时压到 500ms
        assertThat(d.get("questionsPerMinute").asInt()).isEqualTo(10);
    }
}
