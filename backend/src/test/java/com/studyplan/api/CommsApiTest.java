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
 * UC-T-11 通讯（师生私聊、师生群）与 UC-P-10 消息反馈（确认收到）。
 * 种子：教师 2 的班级 1 里有学生 1；家长 3 绑定学生 1；会话 1 = 教师 2 ↔ 家长 3 私聊（老师先发一条卡片），会话 2 = 家校群（成员 2、3）。
 */
class CommsApiTest extends ApiTestBase {

    private long teacherToStudent(String t, String content) throws Exception {
        return body(postJson("/api/teacher/student-messages", t, Map.of("studentId", 1, "content", content))
                .andExpect(status().isOk())).at("/data/conversationId").asLong();
    }

    // ------------------------------------------------------------------ 私聊

    @Test
    void teacherAndStudentTalkPrivately() throws Exception {
        String t = teacherToken();
        String s = studentToken();
        getWith("/api/student/teachers", s).andExpect(jsonPath("$.data[0].teacherId").value(2))
                .andExpect(jsonPath("$.data[0].className").value("八年级 3 班"));
        long cid = teacherToStudent(t, "周末记得订正第 3 题");
        // 学生发起也落在同一个会话
        long again = body(postJson("/api/student/messages", s, Map.of("teacherId", 2, "content", "好的老师")))
                .at("/data/conversationId").asLong();
        assertThat(again).isEqualTo(cid);

        JsonNode mine = body(getWith("/api/conversations", s)).get("data");
        JsonNode row = null;
        for (JsonNode c : mine) {
            if (c.get("id").asLong() == cid) row = c;
        }
        assertThat(row.get("title").asText()).isEqualTo("演示教师 老师");
        assertThat(row.get("canSend").asBoolean()).isTrue();
        JsonNode teacherRow = body(getWith("/api/conversations/" + cid + "/messages", t)).at("/data/conversation");
        assertThat(teacherRow.get("title").asText()).isEqualTo("演示学生（学生）");
        postJson("/api/conversations/" + cid + "/messages", t, Map.of("content", "收到")).andExpect(status().isOk());
        // 学生收到老师消息的通知
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM notification WHERE receiver_id = 1 AND sub_type = 'TEACHER_MESSAGE'",
                Integer.class)).isPositive();
    }

    @Test
    void studentsOnlyReachTheirOwnTeachersS6() throws Exception {
        String t = teacherToken();
        String s = studentToken();
        // 老师 → 不在本班的学生 / 不存在的学生：同样 403
        registerUser("13800009999", "STUDENT");
        long outsider = jdbc.queryForObject("SELECT id FROM user WHERE phone = '13800009999'", Long.class);
        String code = body(postJson("/api/teacher/student-messages", t, Map.of("studentId", outsider, "content", "hi"))
                .andExpect(status().isForbidden())).get("code").asText();
        postJson("/api/teacher/student-messages", t, Map.of("studentId", 999999, "content", "hi"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value(code));
        // 学生 → 不教自己的老师 / 不存在的老师：同样 403
        registerUser("13900009999", "TEACHER");
        long otherTeacher = jdbc.queryForObject("SELECT id FROM user WHERE phone = '13900009999'", Long.class);
        postJson("/api/student/messages", s, Map.of("teacherId", otherTeacher, "content", "hi")).andExpect(status().isForbidden());
        postJson("/api/student/messages", s, Map.of("teacherId", 999999, "content", "hi"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value(code));
        // 角色
        postJson("/api/teacher/student-messages", parentToken(), Map.of("studentId", 1, "content", "hi")).andExpect(status().isForbidden());
        postJson("/api/student/messages", t, Map.of("teacherId", 2, "content", "hi")).andExpect(status().isForbidden());
        // 长度
        postJson("/api/student/messages", s, Map.of("teacherId", 2, "content", "字".repeat(501))).andExpect(status().isBadRequest());
        postJson("/api/student/messages", s, Map.of("teacherId", 2, "content", "字".repeat(500))).andExpect(status().isOk());
    }

    @Test
    void studentMessagesAreScreenedAndLeavingTheClassStopsDelivery() throws Exception {
        String t = teacherToken();
        String s = studentToken();
        long cid = teacherToStudent(t, "在吗");
        int before = jdbc.queryForObject("SELECT COUNT(*) FROM message", Integer.class);
        postJson("/api/conversations/" + cid + "/messages", s, Map.of("content", "你去死吧")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("SENSITIVE_CONTENT"));
        postJson("/api/student/messages", s, Map.of("teacherId", 2, "content", "帮我找人代考")).andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM message", Integer.class)).isEqualTo(before);

        // 学生离开班级后，双方都不能再往这个私聊里发（历史仍可看）
        jdbc.update("DELETE FROM class_member WHERE clazz_id = 1 AND student_id = 1");
        postJson("/api/conversations/" + cid + "/messages", t, Map.of("content", "还在吗")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("NOT_IN_CLASS"));
        postJson("/api/conversations/" + cid + "/messages", s, Map.of("content", "在")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("NOT_IN_CLASS"));
        getWith("/api/conversations/" + cid + "/messages", s).andExpect(status().isOk());
        getWith("/api/student/teachers", s).andExpect(jsonPath("$.data.length()").value(0));
    }

    // ------------------------------------------------------------------ 师生群

    @Test
    void teacherCreatesAClassGroupAndStudentsCanTalk() throws Exception {
        String t = teacherToken();
        String s = studentToken();
        JsonNode g = body(postJson("/api/teacher/groups", t, Map.of("clazzId", 1)).andExpect(status().isOk())).get("data");
        long gid = g.get("id").asLong();
        assertThat(g.get("type").asText()).isEqualTo("GROUP");
        assertThat(g.get("title").asText()).isEqualTo("八年级 3 班 班级群");
        JsonNode members = body(getWith("/api/teacher/groups/" + gid + "/members", t)).get("data");
        assertThat(members.size()).isEqualTo(2);
        assertThat(members.get(0).get("owner").asBoolean()).isTrue();
        assertThat(members.get(1).get("name").asText()).isEqualTo("演示学生");

        postJson("/api/conversations/" + gid + "/messages", t, Map.of("content", "明天带直尺")).andExpect(status().isOk());
        postJson("/api/conversations/" + gid + "/messages", s, Map.of("content", "收到")).andExpect(status().isOk());
        JsonNode inList = null;
        for (JsonNode c : body(getWith("/api/conversations", s)).get("data")) {
            if (c.get("id").asLong() == gid) inList = c;
        }
        assertThat(inList.get("canSend").asBoolean()).isTrue();
        assertThat(body(getWith("/api/conversations/" + gid + "/messages", s)).at("/data/messages").size()).isEqualTo(2);
        assertThat(inList.get("unread").asLong()).isEqualTo(1);
        // 学生打开后清除自己的提醒，老师仍有一条未读提醒。
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM notification
                WHERE biz_id = ? AND sub_type = 'GROUP_MESSAGE' AND read_flag = 0
                """, Integer.class, gid)).isEqualTo(1);
        // 家长不是成员
        getWith("/api/conversations/" + gid + "/messages", parentToken()).andExpect(status().isForbidden());
        // 家校群里家长仍然只读
        postJson("/api/conversations/2/messages", parentToken(), Map.of("content", "收到")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("READ_ONLY"));

        // 学生离开班级：群从列表消失，看不到也发不了
        jdbc.update("DELETE FROM class_member WHERE clazz_id = 1 AND student_id = 1");
        for (JsonNode c : body(getWith("/api/conversations", s)).get("data")) {
            assertThat(c.get("id").asLong()).isNotEqualTo(gid);
        }
        getWith("/api/conversations/" + gid + "/messages", s).andExpect(status().isForbidden());
        postJson("/api/conversations/" + gid + "/messages", s, Map.of("content", "我还在")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("NOT_IN_CLASS"));
    }

    @Test
    void groupMembershipRulesS6() throws Exception {
        String t = teacherToken();
        long gid = body(postJson("/api/teacher/groups", t, Map.of("clazzId", 1, "title", "数学兴趣小组", "studentIds", List.of(1))))
                .at("/data/id").asLong();
        assertThat(jdbc.queryForObject("SELECT title FROM session WHERE id = ?", String.class, gid)).isEqualTo("数学兴趣小组");
        // 群名 30 / 31 字、班外学生、空班
        postJson("/api/teacher/groups", t, Map.of("clazzId", 1, "title", "群".repeat(30))).andExpect(status().isOk());
        postJson("/api/teacher/groups", t, Map.of("clazzId", 1, "title", "群".repeat(31))).andExpect(status().isBadRequest());
        registerUser("13800009998", "STUDENT");
        long outsider = jdbc.queryForObject("SELECT id FROM user WHERE phone = '13800009998'", Long.class);
        postJson("/api/teacher/groups", t, Map.of("clazzId", 1, "studentIds", List.of(1, outsider))).andExpect(status().isBadRequest());
        long empty = body(postJson("/api/teacher/classes", t, Map.of("name", "空班"))).at("/data/id").asLong();
        postJson("/api/teacher/groups", t, Map.of("clazzId", empty)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CLASS_EMPTY"));
        // 拉人 / 移人
        postJson("/api/teacher/groups/" + gid + "/members", t, Map.of("studentIds", List.of(outsider))).andExpect(status().isBadRequest());
        postJson("/api/teacher/groups/" + gid + "/members", t, Map.of("studentIds", List.of(1))).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2));
        mvc.perform(auth(delete("/api/teacher/groups/" + gid + "/members/2"), t)).andExpect(status().isBadRequest());
        mvc.perform(auth(delete("/api/teacher/groups/" + gid + "/members/1"), t)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1));
        mvc.perform(auth(delete("/api/teacher/groups/" + gid + "/members/1"), t)).andExpect(status().isBadRequest());
        // 别的老师：别人的班建群、看别人的群、不存在的群，同样 403
        String other = registerUser("13900009998", "TEACHER");
        postJson("/api/teacher/groups", other, Map.of("clazzId", 1)).andExpect(status().isForbidden());
        String code = body(getWith("/api/teacher/groups/" + gid + "/members", other).andExpect(status().isForbidden()))
                .get("code").asText();
        getWith("/api/teacher/groups/999999/members", other).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value(code));
        getWith("/api/teacher/groups/1/members", t).andExpect(status().isForbidden()); // 私聊会话不是群
        postJson("/api/teacher/groups", studentToken(), Map.of("clazzId", 1)).andExpect(status().isForbidden());
    }

    // ------------------------------------------------------------------ UC-P-10 确认收到

    @Test
    void parentConfirmsTeacherFeedback() throws Exception {
        String p = parentToken();
        String t = teacherToken();
        jdbc.update("DELETE FROM notification");
        JsonNode r = body(postJson("/api/conversations/1/ack", p, Map.of()).andExpect(status().isOk())).get("data");
        assertThat(r.get("created").asBoolean()).isTrue();
        assertThat(r.at("/ack/contentType").asText()).isEqualTo("ACK");
        assertThat(r.at("/ack/content").asText()).isEqualTo("已确认收到");
        // 幂等：没有新消息时返回上一次确认
        JsonNode again = body(postJson("/api/conversations/1/ack", p, Map.of())).get("data");
        assertThat(again.get("created").asBoolean()).isFalse();
        assertThat(again.at("/ack/id").asLong()).isEqualTo(r.at("/ack/id").asLong());
        // 老师看到"已确认"并收到通知
        JsonNode msgs = body(getWith("/api/conversations/1/messages", t)).at("/data/messages");
        assertThat(msgs.get(0).get("confirmed").asBoolean()).isTrue();
        assertThat(msgs.get(msgs.size() - 1).get("contentType").asText()).isEqualTo("ACK");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM notification WHERE receiver_id = 2 AND sub_type = 'ACK'", Integer.class))
                .isEqualTo(1);
        // 会话列表预览
        for (JsonNode c : body(getWith("/api/conversations", t)).get("data")) {
            if (c.get("id").asLong() == 1) assertThat(c.get("lastMessage").asText()).isEqualTo("[已确认收到]");
        }
        // 老师再发一条：新消息未确认，旧的仍已确认；再确认一次
        postJson("/api/conversations/1/messages", t, Map.of("content", "下周还有一次小测")).andExpect(status().isOk());
        msgs = body(getWith("/api/conversations/1/messages", t)).at("/data/messages");
        assertThat(msgs.get(msgs.size() - 1).get("confirmed").asBoolean()).isFalse();
        assertThat(msgs.get(0).get("confirmed").asBoolean()).isTrue();
        assertThat(body(postJson("/api/conversations/1/ack", p, Map.of())).at("/data/created").asBoolean()).isTrue();
        msgs = body(getWith("/api/conversations/1/messages", t)).at("/data/messages");
        assertThat(msgs.get(msgs.size() - 2).get("confirmed").asBoolean()).isTrue();
        // 家长自己的消息不算"已确认"
        for (JsonNode m : msgs) {
            if (m.get("senderId").asLong() == 3) assertThat(m.get("confirmed").asBoolean()).isFalse();
        }
    }

    @Test
    void confirmRules() throws Exception {
        String p = parentToken();
        String t = teacherToken();
        String s = studentToken();
        postJson("/api/conversations/1/ack", t, Map.of()).andExpect(status().isBadRequest());   // 老师不能确认
        postJson("/api/conversations/2/ack", p, Map.of()).andExpect(status().isBadRequest());   // 群消息不需要确认
        postJson("/api/conversations/1/ack", s, Map.of()).andExpect(status().isForbidden());    // 不是成员
        postJson("/api/conversations/999999/ack", s, Map.of()).andExpect(status().isForbidden());
        // 只有学生自己发过消息的私聊：没有可确认的
        long cid = body(postJson("/api/student/messages", s, Map.of("teacherId", 2, "content", "老师好"))).at("/data/conversationId").asLong();
        postJson("/api/conversations/" + cid + "/ack", s, Map.of()).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("NOTHING_TO_CONFIRM"));
        // 学生也可以确认老师的消息
        postJson("/api/conversations/" + cid + "/messages", t, Map.of("content", "你好")).andExpect(status().isOk());
        postJson("/api/conversations/" + cid + "/ack", s, Map.of()).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.created").value(true));
        // 家长解绑后不能再确认（不投递）
        postJson("/api/conversations/1/messages", t, Map.of("content", "新消息")).andExpect(status().isOk());
        jdbc.update("UPDATE family_binding SET status = 'UNBOUND' WHERE parent_id = 3");
        postJson("/api/conversations/1/ack", p, Map.of()).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PARENT_UNBOUND"));
    }
}
