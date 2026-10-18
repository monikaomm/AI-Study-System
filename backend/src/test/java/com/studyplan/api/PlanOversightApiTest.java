package com.studyplan.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.studyplan.support.ApiTestBase;

/**
 * UC-P-06 学习方案监督（不可调整）：docs/03 测试要点——无方案、提醒时间边界、修改计划接口越权（403）、建议消息投递。
 * 另覆盖 S6：别的家长的孩子、不存在的孩子 / 提醒返回同样的 403。
 */
class PlanOversightApiTest extends ApiTestBase {

    private static final String C = "/api/parent/children/1";

    private static LocalDateTime minuteFromNow(long minutes) {
        return LocalDateTime.now(ZoneId.of("Asia/Shanghai")).truncatedTo(ChronoUnit.MINUTES).plusMinutes(minutes);
    }

    private static Map<String, Object> remind(LocalDateTime at, String target, String content) {
        Map<String, Object> m = new HashMap<>();
        m.put("remindAt", at.toString().length() == 16 ? at + ":00" : at.toString());
        if (target != null) m.put("target", target);
        if (content != null) m.put("content", content);
        return m;
    }

    @Test
    void parentSeesThePlanOrNoPlanAndCannotChangeIt() throws Exception {
        String p = parentToken();
        getWith(C + "/plan", p).andExpect(status().isOk()).andExpect(jsonPath("$.data.totalTasks").isNumber());
        // E1：孩子没有进行中的方案
        jdbc.update("UPDATE study_plan SET status = 0 WHERE student_id = 1");
        getWith(C + "/plan", p).andExpect(status().isOk()).andExpect(jsonPath("$.data").doesNotExist());
        // E3：家长直接调用修改计划的接口一律 403（决策 D1）
        jdbc.update("UPDATE study_plan SET status = 1 WHERE student_id = 1");
        postJson("/api/student/plans", p, Map.of("replaceExisting", true)).andExpect(status().isForbidden());
        postJson("/api/student/plans/1/abandon", p, Map.of()).andExpect(status().isForbidden());
        postJson("/api/student/plans/preview", p, Map.of("dailyMinutes", 60)).andExpect(status().isForbidden());
        postJson("/api/student/plans/1/adjust-request", p, Map.of("content", "想改")).andExpect(status().isForbidden());
        postJson("/api/student/plan-tasks/1/checkin", p, Map.of("doneCnt", 5)).andExpect(status().isForbidden());
        assertThat(jdbc.queryForObject("SELECT status FROM study_plan WHERE student_id = 1", Integer.class)).isEqualTo(1);
    }

    @Test
    void reminderTimeMustBeLaterThanNowAndWithin30Days() throws Exception {
        String p = parentToken();
        // E2 边界：早 1 分钟、当前这一分钟都不行；下一分钟起可以（用 +2 分钟避免测试恰好跨过整分钟）
        postJson(C + "/reminders", p, remind(minuteFromNow(-1), null, null)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("REMIND_IN_PAST"));
        postJson(C + "/reminders", p, remind(minuteFromNow(0), null, null)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("REMIND_IN_PAST"));
        postJson(C + "/reminders", p, remind(minuteFromNow(2), null, null)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].target").value("CHILD"))
                .andExpect(jsonPath("$.data[0].sent").value(false))
                .andExpect(jsonPath("$.data[0].content").value("该学习了，记得完成今天的学习任务并打卡。"));
        postJson(C + "/reminders", p, remind(minuteFromNow(29 * 24 * 60), null, null)).andExpect(status().isOk());
        postJson(C + "/reminders", p, remind(minuteFromNow(31 * 24 * 60), null, null)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("REMIND_TOO_FAR"));
        // 参数：缺时间、对象非法、内容 100 / 101 字
        postJson(C + "/reminders", p, Map.of("content", "x")).andExpect(status().isBadRequest());
        postJson(C + "/reminders", p, remind(minuteFromNow(60), "TEACHER", null)).andExpect(status().isBadRequest());
        postJson(C + "/reminders", p, remind(minuteFromNow(60), "SELF", "字".repeat(100))).andExpect(status().isOk());
        postJson(C + "/reminders", p, remind(minuteFromNow(60), "SELF", "字".repeat(101))).andExpect(status().isBadRequest());
    }

    @Test
    void reminderReachesChildAndParentOnlyAtTheTime() throws Exception {
        String p = parentToken();
        String s = studentToken();
        jdbc.update("DELETE FROM notification");
        JsonNode made = body(postJson(C + "/reminders", p, remind(minuteFromNow(30), "BOTH", "  背完第三单元单词  "))).get("data");
        assertThat(made.size()).isEqualTo(2);
        // 没到点：两边消息中心都看不到
        getWith("/api/notifications", s).andExpect(jsonPath("$.data.total").value(0));
        getWith("/api/notifications", p).andExpect(jsonPath("$.data.total").value(0));
        // 到点
        jdbc.update("UPDATE notification SET remind_at = DATE_SUB(NOW(), INTERVAL 1 MINUTE)");
        JsonNode child = body(getWith("/api/notifications", s)).at("/data/records/0");
        assertThat(child.get("type").asText()).isEqualTo("REMIND");
        assertThat(child.get("title").asText()).isEqualTo("母亲提醒你学习");
        assertThat(child.get("content").asText()).isEqualTo("背完第三单元单词");
        JsonNode self = body(getWith("/api/notifications", p)).at("/data/records/0");
        assertThat(self.get("title").asText()).isEqualTo("提醒：督促演示学生学习");
        assertThat(self.get("bizId").asLong()).isEqualTo(1);

        JsonNode list = body(getWith(C + "/reminders", p)).get("data");
        assertThat(list.size()).isEqualTo(2);
        assertThat(list.get(0).get("sent").asBoolean()).isTrue();
        // 已送达的不能撤回；没送达的可以
        long sentId = list.get(0).get("id").asLong();
        mvc.perform(auth(delete(C + "/reminders/" + sentId), p)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ALREADY_SENT"));
        long pending = body(postJson(C + "/reminders", p, remind(minuteFromNow(60), null, null))).at("/data/0/id").asLong();
        mvc.perform(auth(delete(C + "/reminders/" + pending), p)).andExpect(status().isOk());
        assertThat(body(getWith(C + "/reminders", p)).get("data").size()).isEqualTo(2);
    }

    @Test
    void atMost20PendingRemindersPerChild() throws Exception {
        String p = parentToken();
        for (int i = 0; i < 19; i++) {
            postJson(C + "/reminders", p, remind(minuteFromNow(10 + i), null, null)).andExpect(status().isOk());
        }
        postJson(C + "/reminders", p, remind(minuteFromNow(60), "BOTH", null)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("TOO_MANY_REMINDERS"));
        postJson(C + "/reminders", p, remind(minuteFromNow(60), null, null)).andExpect(status().isOk());
        postJson(C + "/reminders", p, remind(minuteFromNow(61), null, null)).andExpect(status().isBadRequest());
        // 送达的不占名额
        jdbc.update("UPDATE notification SET remind_at = DATE_SUB(NOW(), INTERVAL 1 MINUTE) WHERE sub_type = 'PARENT' LIMIT 1");
        postJson(C + "/reminders", p, remind(minuteFromNow(61), null, null)).andExpect(status().isOk());
    }

    @Test
    void suggestionIsDeliveredToTheChildsTeacherWithPlanStatus() throws Exception {
        String p = parentToken();
        String t = teacherToken();
        long sessionId = body(postJson(C + "/plan-suggestions", p, Map.of("teacherId", 2, "content", "每天任务太多，能否减到 20 分钟？")))
                .at("/data/sessionId").asLong();
        assertThat(sessionId).isPositive();
        Map<String, Object> m = jdbc.queryForMap(
                "SELECT content, content_type, ref_student_id, sender_id FROM message WHERE session_id = ? ORDER BY id DESC LIMIT 1", sessionId);
        assertThat((String) m.get("content")).startsWith("【对演示学生学习计划的建议】每天任务太多，能否减到 20 分钟？")
                .contains("已完成").contains("个任务");
        assertThat(m.get("content_type")).isEqualTo("CARD");
        assertThat(((Number) m.get("ref_student_id")).longValue()).isEqualTo(1);
        assertThat(((Number) m.get("sender_id")).longValue()).isEqualTo(3);
        // 老师在会话里看到，并带学情卡片
        JsonNode msgs = body(getWith("/api/conversations/" + sessionId + "/messages", t)).at("/data/messages");
        JsonNode last = msgs.get(msgs.size() - 1);
        assertThat(last.get("content").asText()).contains("学习计划的建议");
        assertThat(last.at("/card/studentId").asLong()).isEqualTo(1);
        // 没有方案时注明
        jdbc.update("UPDATE study_plan SET status = 0 WHERE student_id = 1");
        postJson(C + "/plan-suggestions", p, Map.of("teacherId", 2, "content", "想加一点英语")).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT content FROM message ORDER BY id DESC LIMIT 1", String.class))
                .contains("孩子目前没有进行中的学习方案");
        // 参数：空、400 / 401 字
        postJson(C + "/plan-suggestions", p, Map.of("teacherId", 2, "content", "  ")).andExpect(status().isBadRequest());
        postJson(C + "/plan-suggestions", p, Map.of("content", "x")).andExpect(status().isBadRequest());
        postJson(C + "/plan-suggestions", p, Map.of("teacherId", 2, "content", "字".repeat(401))).andExpect(status().isBadRequest());
        jdbc.update("UPDATE message SET send_time = DATE_SUB(send_time, INTERVAL 2 MINUTE)");
        postJson(C + "/plan-suggestions", p, Map.of("teacherId", 2, "content", "字".repeat(400))).andExpect(status().isOk());
    }

    @Test
    void onlyTheChildsOwnTeacherAndOwnChildS6() throws Exception {
        String p = parentToken();
        // 不教这个孩子的老师与不存在的老师同样 403
        registerUser("13955550001", "TEACHER");
        long otherTeacher = jdbc.queryForObject("SELECT id FROM user WHERE phone = '13955550001'", Long.class);
        String a = body(postJson(C + "/plan-suggestions", p, Map.of("teacherId", otherTeacher, "content", "建议")))
                .get("code").asText();
        postJson(C + "/plan-suggestions", p, Map.of("teacherId", 999999, "content", "建议")).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(a));
        postJson(C + "/plan-suggestions", p, Map.of("teacherId", otherTeacher, "content", "建议")).andExpect(status().isForbidden());

        // 别的家长：孩子 1 与不存在的孩子同样 403；也不能撤回别人设的提醒
        long mine = body(postJson(C + "/reminders", p, remind(minuteFromNow(60), null, null))).at("/data/0/id").asLong();
        String other = registerUser("13666660002", "PARENT");
        String code = body(getWith(C + "/reminders", other).andExpect(status().isForbidden())).get("code").asText();
        getWith("/api/parent/children/999999/reminders", other).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(code));
        postJson(C + "/reminders", other, remind(minuteFromNow(60), null, null)).andExpect(status().isForbidden());
        postJson(C + "/plan-suggestions", other, Map.of("teacherId", 2, "content", "建议")).andExpect(status().isForbidden());
        // 本人：别人的提醒 id 与不存在的 id 同样 403
        mvc.perform(auth(delete(C + "/reminders/999999"), p)).andExpect(status().isForbidden());
        long childNotice = jdbc.queryForObject(
                "SELECT id FROM notification WHERE receiver_id = 1 AND (sub_type IS NULL OR sub_type <> 'PARENT') LIMIT 1", Long.class);
        mvc.perform(auth(delete(C + "/reminders/" + childNotice), p)).andExpect(status().isForbidden());
        mvc.perform(auth(delete(C + "/reminders/" + mine), other)).andExpect(status().isForbidden());

        // 孩子关闭"学习方案"可见：提醒、建议都不行
        jdbc.update("UPDATE family_binding SET visibility_scope = '{\"plan\":false}' WHERE parent_id = 3");
        postJson(C + "/reminders", p, remind(minuteFromNow(60), null, null)).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("SCOPE_HIDDEN"));
        postJson(C + "/plan-suggestions", p, Map.of("teacherId", 2, "content", "建议")).andExpect(status().isForbidden());
        // 学生、教师不能调家长接口
        getWith(C + "/reminders", studentToken()).andExpect(status().isForbidden());
        getWith(C + "/reminders", teacherToken()).andExpect(status().isForbidden());
    }
}
