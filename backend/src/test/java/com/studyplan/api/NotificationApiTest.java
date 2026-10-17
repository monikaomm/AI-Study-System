package com.studyplan.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.studyplan.support.ApiTestBase;

/**
 * UC-C-05 消息中心与通知。
 * seed.sql：学生 1 有 1 条作业通知 + 1 条 1 小时后的学习提醒；家长 3 有 1 条周报 + 1 条 2 天后的提醒；教师没有通知。
 */
class NotificationApiTest extends ApiTestBase {

    private static final String N = "/api/notifications";

    private long unread(String token) throws Exception {
        return body(getWith(N + "/unread-count", token)).at("/data/count").asLong();
    }

    @Test
    void futureRemindersStayHiddenUntilDue() throws Exception {
        String s = studentToken();
        getWith(N, s).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.records[0].type").value("HOMEWORK"))
                .andExpect(jsonPath("$.data.records[0].read").value(false));
        assertThat(unread(s)).isEqualTo(1);

        // 提醒到点：出现在列表最前（按提醒时间排序），未读数加一
        jdbc.update("UPDATE notification SET create_time = DATE_SUB(NOW(), INTERVAL 1 DAY) WHERE receiver_id = 1 AND type = 'HOMEWORK'");
        jdbc.update("UPDATE notification SET remind_at = DATE_SUB(NOW(), INTERVAL 1 MINUTE) WHERE receiver_id = 1 AND type = 'REMIND'");
        getWith(N, s).andExpect(jsonPath("$.data.total").value(2))
                .andExpect(jsonPath("$.data.records[0].type").value("REMIND"))
                .andExpect(jsonPath("$.data.records[0].subType").value("PLAN"));
        assertThat(unread(s)).isEqualTo(2);
    }

    @Test
    void markOneAndAllAsReadWithoutTouchingFutureReminders() throws Exception {
        String p = parentToken();
        JsonNode first = body(getWith(N, p)).at("/data/records/0");
        assertThat(first.get("type").asText()).isEqualTo("WEEKLY");
        postJson(N + "/" + first.get("id").asLong() + "/read", p, Map.of()).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.read").value(true));
        assertThat(unread(p)).isZero();
        getWith(N + "?unreadOnly=true", p).andExpect(jsonPath("$.data.total").value(0));

        String s = studentToken();
        postJson(N + "/read-all", s, Map.of()).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.updated").value(1));
        assertThat(unread(s)).isZero();
        // 还没到点的提醒不算"已读"，到点后照常提醒
        assertThat(jdbc.queryForObject("SELECT read_flag FROM notification WHERE receiver_id = 1 AND type = 'REMIND'", Integer.class))
                .isZero();
    }

    @Test
    void cannotReadSomeoneElsesNotification() throws Exception {
        long parentsId = jdbc.queryForObject("SELECT id FROM notification WHERE receiver_id = 3 AND type = 'WEEKLY'", Long.class);
        postJson(N + "/" + parentsId + "/read", studentToken(), Map.of()).andExpect(status().isForbidden());
        postJson(N + "/999999/read", studentToken(), Map.of()).andExpect(status().isForbidden());
        assertThat(jdbc.queryForObject("SELECT read_flag FROM notification WHERE id = ?", Integer.class, parentsId)).isZero();
        getWith(N, null).andExpect(status().isUnauthorized());
    }

    @Test
    void filterByTypeAndRejectUnknownType() throws Exception {
        String p = parentToken();
        getWith(N + "?type=WEEKLY", p).andExpect(jsonPath("$.data.total").value(1));
        getWith(N + "?type=HOMEWORK", p).andExpect(jsonPath("$.data.total").value(0));
        getWith(N + "?type=SPAM", p).andExpect(status().isBadRequest());
        getWith(N + "?size=51", p).andExpect(status().isBadRequest());
    }

    @Test
    void joinRequestAndItsResultAreNotified() throws Exception {
        String teacher = teacherToken();
        assertThat(unread(teacher)).isZero();

        String a = registerUser("13544445555", "STUDENT");
        String b = registerUser("13544446666", "STUDENT");
        postJson("/api/student/classes/join", a, Map.of("inviteCode", "AB12CD")).andExpect(status().isOk());
        postJson("/api/student/classes/join", a, Map.of("inviteCode", "AB12CD")).andExpect(status().isOk()); // 重复申请不重复通知
        postJson("/api/student/classes/join", b, Map.of("inviteCode", "ab12cd")).andExpect(status().isOk());
        assertThat(unread(teacher)).isEqualTo(2);
        getWith(N, teacher).andExpect(jsonPath("$.data.records[0].type").value("SYSTEM"))
                .andExpect(jsonPath("$.data.records[0].subType").value("JOIN_REQUEST"))
                .andExpect(jsonPath("$.data.records[0].bizId").value(1));

        long aId = body(getWith("/api/auth/me", a)).at("/data/id").asLong();
        long bId = body(getWith("/api/auth/me", b)).at("/data/id").asLong();
        long ra = jdbc.queryForObject("SELECT id FROM class_join_request WHERE clazz_id = 1 AND student_id = ? AND status = 'PENDING'",
                Long.class, aId);
        long rb = jdbc.queryForObject("SELECT id FROM class_join_request WHERE clazz_id = 1 AND student_id = ? AND status = 'PENDING'",
                Long.class, bId);
        postJson("/api/teacher/classes/1/join-requests/" + ra + "/approve", teacher, Map.of()).andExpect(status().isOk());
        postJson("/api/teacher/classes/1/join-requests/" + rb + "/reject", teacher, Map.of("reason", "请用真实姓名"))
                .andExpect(status().isOk());

        getWith(N, a).andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.records[0].subType").value("JOIN_APPROVED"))
                .andExpect(jsonPath("$.data.records[0].title").value("已加入八年级 3 班"));
        getWith(N, b).andExpect(jsonPath("$.data.records[0].subType").value("JOIN_REJECTED"))
                .andExpect(jsonPath("$.data.records[0].content").value("老师留言：请用真实姓名"));
    }
}
