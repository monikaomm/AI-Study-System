package com.studyplan.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.studyplan.support.ApiTestBase;

/**
 * UC-S-03 成绩查询 / UC-S-07 错题导出打印 / UC-P-05 家长错题打印 / UC-S-14 成长档案。
 * seed.sql：学生 1 交过作业 1（含一道待批阅主观题）；知识点 5 下只有两道单选题（4、14）；
 * 学生 1 的已确认错题 3 道（错题 3 为拍照录入，带原图），待确认的拍照错题 1 道。
 */
class GrowthApiTest extends ApiTestBase {

    /** 做一份知识点 5 的练习：right=true 全对，否则全错；返回试卷 id */
    private long practiseKp5(String token, boolean right, String batch) throws Exception {
        JsonNode paper = body(postJson("/api/student/practice", token,
                Map.of("subjectId", 1, "kpId", 5, "count", 2, "allowFewer", true))).get("data");
        List<Map<String, Object>> answers = new ArrayList<>();
        for (JsonNode q : paper.get("questions")) {
            long qid = q.get("questionId").asLong();
            String answer = jdbc.queryForObject("SELECT answer FROM question WHERE id = ?", String.class, qid);
            answers.add(Map.of("questionId", qid, "answer", right ? answer : (answer.equals("A") ? "B" : "A")));
        }
        postJson("/api/student/practice/" + paper.get("paperId").asLong() + "/submit", token,
                Map.of("batchNo", batch, "answers", answers)).andExpect(status().isOk());
        return paper.get("paperId").asLong();
    }

    // ------------------------------------------------------------------ UC-S-03 成绩

    @Test
    void scoresAreGradedWithEncouragingComments() throws Exception {
        String s = studentToken();
        long good = practiseKp5(s, true, "g-1");
        jdbc.update("UPDATE answer_record SET submit_at = DATE_SUB(submit_at, INTERVAL 1 HOUR) WHERE paper_id = ?", good);
        long bad = practiseKp5(s, false, "g-2");

        JsonNode page = body(getWith("/api/student/scores", s).andExpect(status().isOk())).get("data");
        JsonNode latest = page.at("/records/0");
        assertThat(latest.get("paperId").asLong()).isEqualTo(bad);
        assertThat(latest.get("level").asText()).isEqualTo("IMPROVE");
        assertThat(latest.get("levelText").asText()).isEqualTo("待提高");
        assertThat(latest.get("comment").asText()).contains("别灰心").contains("比上一次低了 100 分");
        JsonNode earlier = null;
        JsonNode homework = null;
        for (JsonNode r : page.get("records")) {
            if (r.get("paperId").asLong() == good) earlier = r;
            if (r.get("type").asText().equals("HOMEWORK")) homework = r;
        }
        assertThat(earlier.get("level").asText()).isEqualTo("EXCELLENT");
        assertThat(earlier.get("percent").asDouble()).isEqualTo(100.0);
        assertThat(earlier.get("correct").asInt()).isEqualTo(2);
        // 作业里还有主观题待批阅：不给等级，不计入平均
        assertThat(homework.get("level").asText()).isEqualTo("PENDING");
        assertThat(homework.get("pending").asInt()).isEqualTo(1);
        assertThat(page.at("/summary/count").asInt()).isEqualTo(2);
        assertThat(page.at("/summary/average").asDouble()).isEqualTo(50.0);
        assertThat(page.at("/summary/best").asDouble()).isEqualTo(100.0);
        assertThat(page.at("/summary/trend").size()).isEqualTo(2);

        getWith("/api/student/scores?type=HOMEWORK", s).andExpect(jsonPath("$.data.total").value(1));
        getWith("/api/student/scores?type=PRACTICE&size=1", s).andExpect(jsonPath("$.data.total").value(2))
                .andExpect(jsonPath("$.data.records.length()").value(1));
        getWith("/api/student/scores?type=EXAM", s).andExpect(status().isBadRequest());
        // 老师批完主观题后，作业有了等级
        jdbc.update("UPDATE answer_record SET grade_status = 2, score = 8 WHERE grade_status = 1");
        JsonNode hw = body(getWith("/api/student/scores?type=HOMEWORK", s)).at("/data/records/0");
        assertThat(hw.get("level").asText()).isNotEqualTo("PENDING");
        getWith("/api/student/scores", parentToken()).andExpect(status().isForbidden());
    }

    // ------------------------------------------------------------------ UC-S-14 成长档案

    @Test
    void streakCountsBackFromTodayOrYesterday() throws Exception {
        // 把 seed 里的学习痕迹都挪到很久以前，再按天放打卡
        jdbc.update("UPDATE answer_record SET submit_at = '2026-01-01 10:00:00'");
        jdbc.update("UPDATE qa_record SET create_time = '2026-01-01 10:00:00'");
        jdbc.update("UPDATE wrong_question SET first_at = '2026-01-01 10:00:00'");
        jdbc.update("DELETE FROM plan_checkin");
        for (int d : new int[] {1, 2, 4}) {
            jdbc.update("INSERT INTO plan_checkin (task_id, student_id, checkin_date, done_cnt) VALUES (1, 1, DATE_SUB(CURDATE(), INTERVAL ? DAY), 1)", d);
        }
        String s = studentToken();
        JsonNode g = body(getWith("/api/student/growth", s).andExpect(status().isOk())).get("data");
        assertThat(g.get("activeToday").asBoolean()).isFalse();
        assertThat(g.get("currentStreak").asInt()).isEqualTo(2); // 今天还没学：从昨天往前数
        assertThat(g.get("longestStreak").asInt()).isEqualTo(2);
        assertThat(g.get("activeDays").asInt()).isEqualTo(4);
        assertThat(g.get("calendar").size()).isEqualTo(30);
        assertThat(g.at("/calendar/29/active").asBoolean()).isFalse();
        assertThat(g.at("/calendar/28/active").asBoolean()).isTrue();

        jdbc.update("INSERT INTO plan_checkin (task_id, student_id, checkin_date, done_cnt) VALUES (1, 1, CURDATE(), 1)");
        jdbc.update("INSERT INTO plan_checkin (task_id, student_id, checkin_date, done_cnt) VALUES (1, 1, DATE_SUB(CURDATE(), INTERVAL 3 DAY), 1)");
        g = body(getWith("/api/student/growth", s)).get("data");
        assertThat(g.get("activeToday").asBoolean()).isTrue();
        assertThat(g.get("currentStreak").asInt()).isEqualTo(5);
        assertThat(g.get("longestStreak").asInt()).isEqualTo(5);

        // 隔一天没学就断
        jdbc.update("DELETE FROM plan_checkin WHERE checkin_date = DATE_SUB(CURDATE(), INTERVAL 1 DAY)");
        assertThat(body(getWith("/api/student/growth", s)).at("/data/currentStreak").asInt()).isEqualTo(1);
    }

    @Test
    void weeklyAndMonthlySeriesAndTotals() throws Exception {
        String s = studentToken();
        practiseKp5(s, true, "w-1");
        JsonNode g = body(getWith("/api/student/growth", s)).get("data");
        assertThat(g.get("weekly").size()).isEqualTo(8);
        assertThat(g.get("monthly").size()).isEqualTo(6);
        JsonNode thisWeek = g.get("weekly").get(7);
        assertThat(thisWeek.get("answered").asInt()).isGreaterThanOrEqualTo(2);
        assertThat(thisWeek.get("checkins").asInt()).isGreaterThanOrEqualTo(1);
        assertThat(g.at("/totals/papers").asInt()).isEqualTo(2);
        // 累计题数与每周口径一致（含待批阅），正确率只算已判分的
        int weekSum = 0;
        for (JsonNode w : g.get("weekly")) weekSum += w.get("answered").asInt();
        assertThat(g.at("/totals/answered").asInt()).isGreaterThanOrEqualTo(weekSum);
        assertThat(g.at("/totals/wrongCollected").asInt()).isEqualTo(3);
        assertThat(g.at("/totals/questionsAsked").asInt()).isEqualTo(1);
        assertThat(g.get("activeToday").asBoolean()).isTrue();
        getWith("/api/student/growth", teacherToken()).andExpect(status().isForbidden());
    }

    // ------------------------------------------------------------------ UC-S-07 / UC-P-05 导出打印

    @Test
    void studentExportsFilteredWrongQuestionsWithAnswers() throws Exception {
        String s = studentToken();
        JsonNode all = body(getWith("/api/student/wrong-questions/export", s).andExpect(status().isOk())).get("data");
        assertThat(all.size()).isEqualTo(3); // 待确认的拍照错题不导出
        assertThat(all.get(0).get("correctAnswer").isNull()).isFalse();
        assertThat(all.get(0).has("analysis")).isTrue();
        getWith("/api/student/wrong-questions/export?subjectId=2", s).andExpect(jsonPath("$.data.length()").value(0));
        getWith("/api/student/wrong-questions/export?questionType=FILL", s).andExpect(jsonPath("$.data.length()").value(2));

        jdbc.update("UPDATE wrong_question SET first_at = '2026-03-05 09:00:00' WHERE id = 1");
        getWith("/api/student/wrong-questions/export?from=2026-03-05&to=2026-03-05", s).andExpect(jsonPath("$.data.length()").value(1));
        getWith("/api/student/wrong-questions?from=2026-03-01&to=2026-03-31", s).andExpect(jsonPath("$.data.total").value(1));
        getWith("/api/student/wrong-questions/export?from=2026-04-01&to=2026-03-01", s).andExpect(status().isBadRequest());

        for (int i = 0; i < 198; i++) {
            jdbc.update("INSERT INTO wrong_question (student_id, subject_id, kp_id, question_type, chapter, source, stem_snapshot, "
                    + "recognize_status, mastery, mastery_status, repeat_count) VALUES (1, 1, 2, 'FILL', '一元二次方程', 'MANUAL', ?, 1, 0, 0, 1)", "批量 " + i);
        }
        getWith("/api/student/wrong-questions/export", s).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("EXPORT_TOO_MANY"))
                .andExpect(jsonPath("$.data").value(201));
        getWith("/api/student/wrong-questions/export?subjectId=1&questionType=CHOICE", s).andExpect(status().isOk());
    }

    @Test
    void parentPrintsTheChildsWrongBookReadOnly() throws Exception {
        String p = parentToken();
        JsonNode all = body(getWith("/api/parent/children/1/wrong-questions/export", p).andExpect(status().isOk())).get("data");
        assertThat(all.size()).isEqualTo(3);
        for (JsonNode d : all) {
            assertThat(d.get("imageUrl").isNull()).isTrue(); // 原图只有孩子本人能看
        }
        jdbc.update("UPDATE wrong_question SET first_at = '2026-03-05 09:00:00' WHERE id = 1");
        getWith("/api/parent/children/1/wrong-questions?from=2026-03-05&to=2026-03-05", p).andExpect(jsonPath("$.data.total").value(1));
        getWith("/api/parent/children/1/wrong-questions/export?subjectId=1&from=2026-03-01", p).andExpect(jsonPath("$.data.length()").value(3));
        // 孩子关闭了错题可见范围
        jdbc.update("UPDATE family_binding SET visibility_scope = '{\"wrong\":false}' WHERE parent_id = 3");
        getWith("/api/parent/children/1/wrong-questions/export", p).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("SCOPE_HIDDEN"));
        String other = registerUser("13666660001", "PARENT");
        // S6：没绑定的孩子与不存在的孩子返回同样的 403
        String notMine = body(getWith("/api/parent/children/1/wrong-questions/export", other).andExpect(status().isForbidden()))
                .get("code").asText();
        getWith("/api/parent/children/999999/wrong-questions/export", other).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(notMine));
        getWith("/api/student/wrong-questions/export", p).andExpect(status().isForbidden());
    }
}
