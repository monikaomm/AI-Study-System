package com.studyplan.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.studyplan.support.ApiTestBase;

/**
 * UC-T-12 家校沟通 / UC-P-08 家长联系老师 / UC-P-03 查看教师反馈。
 * seed.sql：会话 1 = 教师 2 与家长 3 的私聊（教师发的学情卡片未读、家长的回复已读）；
 * 会话 2 = 教师 2 建的家校群（成员 2、3）；学生 1 在教师 2 的班级 1，家长 3 已绑定学生 1。
 */
class MessageApiTest extends ApiTestBase {

    private static final String C = "/api/conversations";

    private JsonNode conversation(String token, long id) throws Exception {
        for (JsonNode c : body(getWith(C, token)).get("data")) {
            if (c.get("id").asLong() == id) {
                return c;
            }
        }
        return null;
    }

    private long unreadNotifications(long userId, String subType) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM notification WHERE receiver_id = ? AND sub_type = ? AND read_flag = 0",
                Long.class, userId, subType);
    }

    private Map<String, Object> feedback(long studentId, long parentId, String content, boolean card) {
        return Map.of("studentId", studentId, "parentId", parentId, "content", content, "withCard", card);
    }

    // ------------------------------------------------------------------ 查看

    @Test
    void bothSidesSeeTheConversationWithTheirOwnUnreadCounts() throws Exception {
        JsonNode forTeacher = conversation(teacherToken(), 1);
        assertThat(forTeacher.get("title").asText()).contains("演示学生的家长");
        assertThat(forTeacher.get("unread").asLong()).isZero();
        JsonNode forParent = conversation(parentToken(), 1);
        assertThat(forParent.get("title").asText()).endsWith("老师");
        assertThat(forParent.get("unread").asLong()).isEqualTo(1);
        assertThat(forParent.get("lastMessage").asText()).isEqualTo("好的老师，我盯着他做完。");
        getWith(C + "/unread-count", parentToken()).andExpect(jsonPath("$.data.count").value(1));
        // 群聊：只有建群的老师能发
        assertThat(conversation(teacherToken(), 2).get("canSend").asBoolean()).isTrue();
        assertThat(conversation(parentToken(), 2).get("canSend").asBoolean()).isFalse();
    }

    @Test
    void parentOpensFeedbackWithAStudentCardAndItBecomesRead() throws Exception {
        String p = parentToken();
        JsonNode page = body(getWith(C + "/1/messages", p).andExpect(status().isOk())).get("data");
        JsonNode first = page.get("messages").get(0);
        assertThat(first.get("contentType").asText()).isEqualTo("CARD");
        assertThat(first.at("/card/studentName").asText()).isEqualTo("演示学生");
        assertThat(first.at("/card/weakPoints/0/kpName").asText()).isEqualTo("根的判别式");
        assertThat(first.get("mine").asBoolean()).isFalse();
        assertThat(page.get("messages").get(1).get("mine").asBoolean()).isTrue();
        getWith(C + "/unread-count", p).andExpect(jsonPath("$.data.count").value(0));
        // 老师那边看到自己发的已读
        JsonNode t = body(getWith(C + "/1/messages", teacherToken())).get("data");
        assertThat(t.at("/messages/0/read").asBoolean()).isTrue();
    }

    // ------------------------------------------------------------------ 教师发反馈

    @Test
    void teacherFeedbackReusesTheConversationAndNotifiesOnceUntilRead() throws Exception {
        String t = teacherToken();
        getWith(C + "/1/messages", parentToken()); // 家长先读完
        long before = unreadNotifications(3, "TEACHER_MESSAGE");
        postJson("/api/teacher/feedback", t, feedback(1, 3, "这周进步很明显。", true)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.conversationId").value(1));
        assertThat(unreadNotifications(3, "TEACHER_MESSAGE")).isEqualTo(before + 1);
        postJson("/api/teacher/feedback", t, feedback(1, 3, "周末再练几道就更稳了。", false)).andExpect(status().isOk());
        assertThat(unreadNotifications(3, "TEACHER_MESSAGE")).isEqualTo(before + 1); // 对方没读之前不重复通知
        JsonNode last = body(getWith(C + "/1/messages", parentToken())).at("/data/messages");
        assertThat(last.get(last.size() - 1).get("contentType").asText()).isEqualTo("TEXT");
        assertThat(last.get(last.size() - 2).get("contentType").asText()).isEqualTo("CARD");
    }

    @Test
    void studentWithoutParentsCannotReceiveFeedback() throws Exception {
        String t = teacherToken();
        String s = registerUser("13644440001", "STUDENT");
        postJson("/api/student/classes/join", s, Map.of("inviteCode", "AB12CD"));
        long sid = body(getWith("/api/auth/me", s)).at("/data/id").asLong();
        long req = jdbc.queryForObject("SELECT id FROM class_join_request WHERE student_id = ?", Long.class, sid);
        postJson("/api/teacher/classes/1/join-requests/" + req + "/approve", t, Map.of());

        JsonNode list = body(getWith("/api/teacher/classes/1/parents", t)).get("data");
        JsonNode newcomer = null;
        for (JsonNode n : list) {
            if (n.get("studentId").asLong() == sid) newcomer = n;
        }
        assertThat(newcomer.get("parents")).isEmpty();
        postJson("/api/teacher/feedback", t, feedback(sid, 3, "你好", false)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("NO_PARENT"))
                .andExpect(jsonPath("$.message").value("该生暂无绑定家长"));
    }

    @Test
    void afterUnbindingNothingIsDeliveredButHistoryStays() throws Exception {
        jdbc.update("UPDATE family_binding SET status = 'UNBOUND', unbind_at = NOW() WHERE parent_id = 3 AND student_id = 1");
        String t = teacherToken();
        String p = parentToken();
        postJson("/api/teacher/feedback", t, feedback(1, 3, "还在吗", false)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("NO_PARENT"));
        postJson(C + "/1/messages", t, Map.of("content", "还在吗")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PARENT_UNBOUND"));
        postJson(C + "/1/messages", p, Map.of("content", "老师好")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PARENT_UNBOUND"));
        postJson("/api/parent/messages", p, Map.of("teacherId", 2, "content", "老师好")).andExpect(status().isForbidden());
        // 历史消息还能看，但学情卡片不再显示
        JsonNode first = body(getWith(C + "/1/messages", p).andExpect(status().isOk())).at("/data/messages/0");
        assertThat(first.get("card").isNull()).isTrue();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM message WHERE session_id = 1", Integer.class)).isEqualTo(2);
    }

    // ------------------------------------------------------------------ 家长联系老师

    @Test
    void parentReachesTheChildsTeacherOnly() throws Exception {
        String p = parentToken();
        JsonNode teachers = body(getWith("/api/parent/teachers", p)).get("data");
        assertThat(teachers.get(0).get("teacherId").asLong()).isEqualTo(2);
        assertThat(teachers.get(0).get("className").asText()).isEqualTo("八年级 3 班");
        long before = unreadNotifications(2, "PARENT_MESSAGE");
        postJson("/api/parent/messages", p, Map.of("teacherId", 2, "content", "老师，孩子这周作业有点多。"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.conversationId").value(1));
        assertThat(unreadNotifications(2, "PARENT_MESSAGE")).isEqualTo(before + 1);
        getWith(C + "/unread-count", teacherToken()).andExpect(jsonPath("$.data.count").value(1));

        String otherTeacher = registerUser("13644440002", "TEACHER");
        long otherId = body(getWith("/api/auth/me", otherTeacher)).at("/data/id").asLong();
        postJson("/api/parent/messages", p, Map.of("teacherId", otherId, "content", "你好")).andExpect(status().isForbidden());
    }

    // ------------------------------------------------------------------ E2 / E3

    @Test
    void lengthLimits() throws Exception {
        String t = teacherToken();
        postJson(C + "/1/messages", t, Map.of("content", "")).andExpect(status().isBadRequest());
        postJson(C + "/1/messages", t, Map.of("content", "   ")).andExpect(status().isBadRequest());
        postJson(C + "/1/messages", t, Map.of("content", "字".repeat(500))).andExpect(status().isOk());
        postJson(C + "/1/messages", t, Map.of("content", "字".repeat(501))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("消息不能超过 500 字"));
        postJson("/api/teacher/feedback", t, feedback(1, 3, "字".repeat(501), false)).andExpect(status().isBadRequest());
    }

    @Test
    void tenMessagesAMinuteThenThrottled() throws Exception {
        String p = parentToken();
        // seed 里家长那条回复的发送时间是"现在"，先挪到前一天，免得占掉名额
        jdbc.update("UPDATE message SET send_time = DATE_SUB(NOW(), INTERVAL 1 DAY)");
        for (int i = 1; i <= 10; i++) {
            postJson(C + "/1/messages", p, Map.of("content", "第 " + i + " 条")).andExpect(status().isOk());
        }
        postJson(C + "/1/messages", p, Map.of("content", "第 11 条")).andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("TOO_FREQUENT"));
        // 一分钟后恢复
        jdbc.update("UPDATE message SET send_time = DATE_SUB(send_time, INTERVAL 2 MINUTE) WHERE sender_id = 3");
        postJson(C + "/1/messages", p, Map.of("content", "第 11 条")).andExpect(status().isOk());
    }

    // ------------------------------------------------------------------ 群聊与班级通知

    @Test
    void groupIsReadOnlyForParentsAndClassNoticeReachesFamilies() throws Exception {
        postJson(C + "/2/messages", parentToken(), Map.of("content", "收到")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("READ_ONLY"));
        String t = teacherToken();
        postJson(C + "/2/messages", t, Map.of("content", "提醒：明天带量角器。")).andExpect(status().isOk());

        postJson("/api/teacher/classes/1/notices", t, Map.of("title", "期中考试安排", "content", "下周三上午第一二节。"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.parentCount").value(1))
                .andExpect(jsonPath("$.data.studentCount").value(1));
        getWith("/api/notifications?type=SYSTEM", parentToken())
                .andExpect(jsonPath("$.data.records[0].title").value("【八年级 3 班】期中考试安排"));
        getWith("/api/notifications?type=SYSTEM", studentToken())
                .andExpect(jsonPath("$.data.records[0].subType").value("CLASS_NOTICE"));
        postJson("/api/teacher/classes/1/notices", t, Map.of("title", "再发一次", "content", "测试"))
                .andExpect(status().isTooManyRequests());
        postJson("/api/teacher/classes/1/notices", t, Map.of("title", "", "content", "测试")).andExpect(status().isBadRequest());
    }

    @Test
    void groupUnreadAndNotificationsAreTrackedPerMemberAndIgnoreOldPages() throws Exception {
        String teacher = teacherToken();
        String student = studentToken();
        String parent = parentToken();
        String groupMessages = C + "/2/messages";

        postJson(groupMessages, teacher, Map.of("content", "加入前的公告")).andExpect(status().isOk());
        postJson("/api/teacher/groups/2/members", teacher, Map.of("studentIds", List.of(1)))
                .andExpect(status().isOk());
        assertThat(conversation(student, 2).get("unread").asLong()).isZero();

        long firstNewId = body(postJson(groupMessages, teacher, Map.of("content", "新公告一"))
                .andExpect(status().isOk())).at("/data/id").asLong();
        postJson(groupMessages, teacher, Map.of("content", "新公告二")).andExpect(status().isOk());
        assertThat(conversation(student, 2).get("unread").asLong()).isEqualTo(2);
        assertThat(conversation(parent, 2).get("unread").asLong()).isEqualTo(3);
        assertThat(unreadNotifications(1, "GROUP_MESSAGE")).isEqualTo(1);
        assertThat(unreadNotifications(3, "GROUP_MESSAGE")).isEqualTo(1);
        getWith(C + "/unread-count", teacher).andExpect(jsonPath("$.data.count").value(0));
        getWith(groupMessages + "?before=" + firstNewId, student).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.messages.length()").value(2));
        getWith(C + "/unread-count", student).andExpect(jsonPath("$.data.count").value(2));

        getWith(groupMessages, student).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.conversation.unread").value(0));
        assertThat(unreadNotifications(1, "GROUP_MESSAGE")).isZero();
        assertThat(conversation(parent, 2).get("unread").asLong()).isEqualTo(3);
        postJson(groupMessages, teacher, Map.of("content", "新公告三")).andExpect(status().isOk());
        assertThat(unreadNotifications(1, "GROUP_MESSAGE")).isEqualTo(1);

        mvc.perform(auth(delete("/api/teacher/groups/2/members/1"), teacher)).andExpect(status().isOk());
        assertThat(unreadNotifications(1, "GROUP_MESSAGE")).isZero();
        getWith(groupMessages, student).andExpect(status().isForbidden());
    }

    // ------------------------------------------------------------------ S6

    @Test
    void outsidersCannotReadOrWrite() throws Exception {
        String other = registerUser("13644440003", "TEACHER");
        String foreign = body(getWith(C + "/1/messages", other).andExpect(status().isForbidden())).toString();
        String missing = body(getWith(C + "/999999/messages", other).andExpect(status().isForbidden())).toString();
        assertThat(foreign).isEqualTo(missing);
        postJson(C + "/1/messages", other, Map.of("content", "hi")).andExpect(status().isForbidden());
        postJson("/api/teacher/feedback", other, feedback(1, 3, "你好", false)).andExpect(status().isForbidden());
        getWith("/api/teacher/classes/1/parents", other).andExpect(status().isForbidden());
        postJson("/api/teacher/classes/1/notices", other, Map.of("title", "x", "content", "y")).andExpect(status().isForbidden());
        // UC-T-11 起学生也有会话（与本班老师），但看不到不属于自己的会话
        getWith(C, studentToken()).andExpect(status().isOk());
        getWith(C + "/1/messages", studentToken()).andExpect(status().isForbidden());
        getWith(C + "/1/messages", null).andExpect(status().isUnauthorized());
    }
}
