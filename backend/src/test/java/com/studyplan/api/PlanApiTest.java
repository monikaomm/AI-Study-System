package com.studyplan.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.studyplan.support.ApiTestBase;

/**
 * UC-S-09 学习方案 / UC-S-10 打卡。seed.sql 中学生 1 已有进行中的方案 1：
 *   任务 1 今天、练习 5 题、已完成 3 题（今天已打卡 3）；任务 2 明天、练习；任务 3 后天、复习。
 * 学生 1 的弱项只有知识点 2（累计答错 3 次），该知识点题库有 4 题（Q2、Q3、Q9、Q21）。
 */
class PlanApiTest extends ApiTestBase {

    private JsonNode preview(String token, Integer minutes) throws Exception {
        Map<String, Object> req = new HashMap<>();
        req.put("dailyMinutes", minutes);
        return body(postJson("/api/student/plans/preview", token, req).andExpect(status().isOk())).get("data");
    }

    /** 同一知识点不能连续 3 天、同一天不能重复 */
    private static void assertSchedulingRules(JsonNode plan) {
        Map<LocalDate, Set<Long>> byDay = new HashMap<>();
        for (JsonNode t : plan.get("tasks")) {
            LocalDate d = LocalDate.parse(t.get("planDate").asText());
            assertThat(byDay.computeIfAbsent(d, k -> new HashSet<>()).add(t.get("kpId").asLong()))
                    .as("同一天重复：%s", t).isTrue();
        }
        byDay.forEach((d, kps) -> kps.forEach(kp -> assertThat(
                byDay.getOrDefault(d.minusDays(1), Set.of()).contains(kp) && byDay.getOrDefault(d.minusDays(2), Set.of()).contains(kp))
                .as("知识点 %s 在 %s 连续 3 天", kp, d).isFalse()));
    }

    /** 再造一批弱项：知识点 1~8（数学全部 8 个）每个都累计答错 3 次 */
    private void makeEightWeakPoints() {
        jdbc.update("UPDATE wrong_question SET repeat_count = 3 WHERE id = 3"); // 知识点 3
        jdbc.update("UPDATE answer_record SET is_correct=0 WHERE question_id IN (1,6)");
        for (long kp : new long[] {1, 4, 5, 6, 7, 8}) {
            jdbc.update("""
                    INSERT INTO wrong_question (student_id, subject_id, kp_id, question_type, chapter, source, stem_snapshot,
                      recognize_status, repeat_count) VALUES (1, 1, ?, 'CHOICE', '一元二次方程', 'MANUAL', ?, 1, 3)
                    """, kp, "知识点 " + kp + " 的错题");
        }
    }

    @Test
    void previewSchedulesWeakPointWithoutThreeDaysInARow() throws Exception {
        JsonNode p = preview(studentToken(), null);
        assertThat(p.get("id").isNull()).isTrue();
        assertThat(p.get("statusText").asText()).isEqualTo("预览");
        assertThat(p.get("dailyMinutes").asInt()).isEqualTo(30);
        assertThat(p.get("period").asText()).matches("\\d{4}-W\\d{2}");
        assertThat(p.get("goal").asText()).contains("根的判别式");
        // 只有 1 个弱项：7 天里排 第 1、2、4、5、7 天（不连续 3 天）
        assertThat(p.get("tasks")).hasSize(5);
        LocalDate today = LocalDate.parse(p.get("today").asText());
        List<LocalDate> dates = new ArrayList<>();
        for (JsonNode t : p.get("tasks")) {
            assertThat(t.get("kpId").asLong()).isEqualTo(2);
            assertThat(t.get("taskType").asText()).isEqualTo("PRACTICE");
            assertThat(t.get("questionCnt").asInt()).isEqualTo(5); // 知识点 2 有 5 题（含主观题 101），30 分钟正好排 5 题
            dates.add(LocalDate.parse(t.get("planDate").asText()));
        }
        assertThat(dates).containsExactly(today, today.plusDays(1), today.plusDays(3), today.plusDays(4), today.plusDays(6));
        assertSchedulingRules(p);
        // 预览不落库
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM study_plan", Integer.class)).isEqualTo(1);
    }

    @Test
    void moreThanSevenWeakPointsAreDeferred() throws Exception {
        makeEightWeakPoints();
        JsonNode p = preview(studentToken(), 60);
        Set<Long> scheduled = new HashSet<>();
        p.get("tasks").forEach(t -> scheduled.add(t.get("kpId").asLong()));
        assertThat(scheduled).hasSize(7);
        assertThat(p.get("deferredKps")).hasSize(1);
        assertThat(p.get("deferredMessage").asText()).isEqualTo("弱项较多，1 个知识点将排入下周");
        assertThat(scheduled).doesNotContain(p.at("/deferredKps/0/kpId").asLong());
        assertSchedulingRules(p);
    }

    @Test
    void knowledgePointWithoutQuestionsBecomesReviewTask() throws Exception {
        jdbc.update("INSERT INTO knowledge_point (id, subject_id, parent_id, name, level) VALUES (20, 1, NULL, '二次函数', 1)");
        jdbc.update("""
                INSERT INTO wrong_question (student_id, subject_id, kp_id, question_type, chapter, source, stem_snapshot,
                  recognize_status, repeat_count) VALUES (1, 1, 20, 'FILL', '二次函数', 'MANUAL', '抛物线顶点', 1, 5)
                """);
        JsonNode p = preview(studentToken(), 30);
        boolean sawReview = false;
        for (JsonNode t : p.get("tasks")) {
            if (t.get("kpId").asLong() == 20) {
                assertThat(t.get("taskType").asText()).isEqualTo("REVIEW");
                assertThat(t.get("questionCnt").asInt()).isZero();
                sawReview = true;
            }
        }
        assertThat(sawReview).isTrue();
    }

    @Test
    void dailyMinutesBoundaries() throws Exception {
        String token = studentToken();
        for (int bad : new int[] {9, 121}) {
            postJson("/api/student/plans/preview", token, Map.of("dailyMinutes", bad))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value("每日时长需在 10~120 分钟之间"));
        }
        makeEightWeakPoints();
        // 10 分钟 ≈ 3 题：每天 1 个任务；120 分钟 ≈ 40 题：每天 4 个任务
        JsonNode p10 = preview(token, 10);
        assertThat(p10.get("tasks")).hasSize(7);
        JsonNode p120 = preview(token, 120);
        assertThat(p120.get("tasks")).hasSize(28);
        assertSchedulingRules(p120);
    }

    @Test
    void noWeakPointsMeansPracticeFirst() throws Exception {
        String token = registerUser("13500006666", "STUDENT");
        postJson("/api/student/plans/preview", token, Map.of()).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("NO_WEAKNESS"))
                .andExpect(jsonPath("$.message").value("先做几道题，我才能了解你的薄弱点"));
    }

    @Test
    void savingAskBeforeReplacingActivePlan() throws Exception {
        String token = studentToken();
        postJson("/api/student/plans", token, Map.of()).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PLAN_EXISTS"))
                .andExpect(jsonPath("$.data").value(1));
        int seedReminders = jdbc.queryForObject(
                "SELECT COUNT(*) FROM notification WHERE type = 'REMIND' AND sub_type = 'PLAN' AND biz_id = 1", Integer.class);
        assertThat(seedReminders).isEqualTo(1);

        JsonNode saved = body(postJson("/api/student/plans", token, Map.of("replaceExisting", true))
                .andExpect(status().isOk())).get("data");
        long newId = saved.get("id").asLong();
        assertThat(saved.get("status").asInt()).isEqualTo(1);
        assertThat(saved.get("creatorType").asText()).isEqualTo("AI");
        assertThat(saved.get("tasks")).hasSize(5);
        // 旧方案标记为已放弃，其未到点的提醒撤回；新方案按天生成提醒
        assertThat(jdbc.queryForObject("SELECT status FROM study_plan WHERE id = 1", Integer.class)).isZero();
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM notification WHERE type = 'REMIND' AND sub_type = 'PLAN' AND biz_id = 1", Integer.class)).isZero();
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM notification WHERE type = 'REMIND' AND sub_type = 'PLAN' AND biz_id = ?", Integer.class, newId))
                .isEqualTo(5);
        getWith("/api/student/plans/current", token).andExpect(jsonPath("$.data.id").value(newId));
        JsonNode history = body(getWith("/api/student/plans", token)).get("data");
        assertThat(history).hasSize(2);
        assertThat(history.get(1).get("statusText").asText()).isEqualTo("已放弃");
    }

    @Test
    void studentCanAdjustTasksBeforeSaving() throws Exception {
        String token = studentToken();
        String today = LocalDate.now(java.time.ZoneId.of("Asia/Shanghai")).toString();
        String tomorrow = LocalDate.now(java.time.ZoneId.of("Asia/Shanghai")).plusDays(1).toString();
        List<Map<String, Object>> tasks = List.of(
                Map.of("planDate", today, "kpId", 2, "taskType", "PRACTICE", "questionCnt", 3),
                Map.of("planDate", today, "kpId", 3, "taskType", "REVIEW"),
                Map.of("planDate", tomorrow, "kpId", 2, "questionCnt", 2));
        JsonNode saved = body(postJson("/api/student/plans", token,
                Map.of("replaceExisting", true, "dailyMinutes", 20, "goal", "我自己调整的方案", "tasks", tasks))
                .andExpect(status().isOk())).get("data");
        assertThat(saved.get("creatorType").asText()).isEqualTo("MANUAL");
        assertThat(saved.get("goal").asText()).isEqualTo("我自己调整的方案");
        assertThat(saved.get("dailyMinutes").asInt()).isEqualTo(20);
        assertThat(saved.get("tasks")).hasSize(3);
        assertThat(saved.at("/tasks/1/seqNo").asInt()).isEqualTo(2);
        assertThat(saved.at("/tasks/1/questionCnt").asInt()).isZero();
        assertThat(saved.at("/tasks/2/taskType").asText()).isEqualTo("PRACTICE");
    }

    @Test
    void adjustedTasksAreValidated() throws Exception {
        String token = studentToken();
        LocalDate today = LocalDate.now(java.time.ZoneId.of("Asia/Shanghai"));
        Map<String, List<Map<String, Object>>> cases = new HashMap<>();
        cases.put("任务日期需在", List.of(Map.of("planDate", today.plusDays(7).toString(), "kpId", 2)));
        cases.put("同一天不能重复安排", List.of(Map.of("planDate", today.toString(), "kpId", 2),
                Map.of("planDate", today.toString(), "kpId", 2)));
        cases.put("连续 3 天", List.of(Map.of("planDate", today.toString(), "kpId", 2),
                Map.of("planDate", today.plusDays(1).toString(), "kpId", 2),
                Map.of("planDate", today.plusDays(2).toString(), "kpId", 2)));
        cases.put("知识点不存在", List.of(Map.of("planDate", today.toString(), "kpId", 999)));
        cases.put("推荐题量至少为 1", List.of(Map.of("planDate", today.toString(), "kpId", 2, "questionCnt", 0)));
        cases.put("至少要有 1 个任务", List.of());
        for (Map.Entry<String, List<Map<String, Object>>> c : cases.entrySet()) {
            JsonNode r = body(postJson("/api/student/plans", token, Map.of("replaceExisting", true, "tasks", c.getValue()))
                    .andExpect(status().isBadRequest()));
            assertThat(r.get("message").asText()).as(c.getKey()).contains(c.getKey());
        }
        // 全部被拒：方案 1 仍然进行中
        assertThat(jdbc.queryForObject("SELECT status FROM study_plan WHERE id = 1", Integer.class)).isEqualTo(1);
    }

    @Test
    void currentPlanShowsSeedProgress() throws Exception {
        JsonNode p = body(getWith("/api/student/plans/current", studentToken())).get("data");
        assertThat(p.get("id").asLong()).isEqualTo(1);
        assertThat(p.get("period").asText()).isEqualTo("2026-W38");
        assertThat(p.get("totalTasks").asInt()).isEqualTo(3);
        assertThat(p.get("completedTasks").asInt()).isZero();
        assertThat(p.get("questionDone").asInt()).isEqualTo(3);
        assertThat(p.at("/tasks/0/checkedInToday").asBoolean()).isTrue();
        assertThat(p.get("deferredKps")).hasSize(2);
        assertThat(p.at("/deferredKps/0/kpName").asText()).isEqualTo("一次函数");
    }

    @Test
    void checkinCompletesTasksAndThePlan() throws Exception {
        String token = studentToken();
        // 今天已打卡 3 题，再打一次覆盖为 5 题 → 达到推荐题量，任务完成
        JsonNode r = body(postJson("/api/student/plan-tasks/1/checkin", token, Map.of("doneCnt", 5, "costMin", 30, "remark", "全对"))
                .andExpect(status().isOk())).get("data");
        assertThat(r.get("taskStatus").asInt()).isEqualTo(2);
        assertThat(r.get("doneCnt").asInt()).isEqualTo(5);
        assertThat(r.get("planCompletionRate").decimalValue()).isEqualByComparingTo("33.33");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM plan_checkin WHERE task_id = 1", Integer.class)).isEqualTo(1);

        // 明天的任务还不能打卡
        postJson("/api/student/plan-tasks/2/checkin", token, Map.of("doneCnt", 5)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("TASK_NOT_STARTED"));

        // 把剩下两个任务挪到今天：练习任务没做够仍是进行中；复习任务打卡即完成
        jdbc.update("UPDATE plan_task SET plan_date = CURDATE() WHERE id IN (2, 3)");
        assertThat(body(postJson("/api/student/plan-tasks/2/checkin", token, Map.of("doneCnt", 2))).at("/data/taskStatus").asInt())
                .isEqualTo(1);
        postJson("/api/student/plan-tasks/3/checkin", token, Map.of("doneCnt", 0)).andExpect(jsonPath("$.data.taskStatus").value(2));
        JsonNode last = body(postJson("/api/student/plan-tasks/2/checkin", token, Map.of("doneCnt", 5))).get("data");
        assertThat(last.get("planStatus").asInt()).isEqualTo(2);
        assertThat(last.get("planCompletionRate").decimalValue()).isEqualByComparingTo("100.00");
        assertThat(jdbc.queryForObject("SELECT status FROM study_plan WHERE id = 1", Integer.class)).isEqualTo(2);
        // 方案已完成，不能再打卡；也没有进行中的方案了
        postJson("/api/student/plan-tasks/1/checkin", token, Map.of("doneCnt", 1)).andExpect(status().isConflict());
        getWith("/api/student/plans/current", token).andExpect(jsonPath("$.data").doesNotExist());
    }

    @Test
    void checkinInputLimits() throws Exception {
        String token = studentToken();
        postJson("/api/student/plan-tasks/1/checkin", token, Map.of("doneCnt", 51)).andExpect(status().isBadRequest());
        postJson("/api/student/plan-tasks/1/checkin", token, Map.of("doneCnt", -1)).andExpect(status().isBadRequest());
        postJson("/api/student/plan-tasks/1/checkin", token, Map.of()).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("请填写完成题量"));
    }

    @Test
    void taskPracticeUsesTheTaskKnowledgePoint() throws Exception {
        String token = studentToken();
        JsonNode paper = body(postJson("/api/student/plan-tasks/1/practice", token, Map.of()).andExpect(status().isOk())).get("data");
        // 推荐 5 题，知识点 2 有 4 道客观题；主观题 101 不进入自主练习
        assertThat(paper.get("questionCount").asInt()).isEqualTo(4);
        assertThat(paper.get("title").asText()).contains("根的判别式");
        postJson("/api/student/plan-tasks/3/practice", token, Map.of()).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("复习任务不需要做题，看完知识点卡片直接打卡即可"));
    }

    @Test
    void adjustmentRequestAndAbandon() throws Exception {
        String token = studentToken();
        postJson("/api/student/plans/1/adjust-request", token, Map.of("content", "周三有考试，想把任务挪到周四"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.adjustRequest").value("周三有考试，想把任务挪到周四"));
        postJson("/api/student/plans/1/adjust-request", token, Map.of("content", " ")).andExpect(status().isBadRequest());
        postJson("/api/student/plans/1/abandon", token, Map.of()).andExpect(status().isOk());
        getWith("/api/student/plans/1", token).andExpect(jsonPath("$.data.statusText").value("已放弃"));
        postJson("/api/student/plans/1/abandon", token, Map.of()).andExpect(status().isConflict());
        postJson("/api/student/plan-tasks/1/checkin", token, Map.of("doneCnt", 1)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("方案已结束，不能打卡"));
    }

    @Test
    void plansAndTasksAreOwnerOnly() throws Exception {
        String other = registerUser("13500007777", "STUDENT");
        getWith("/api/student/plans/1", other).andExpect(status().isForbidden());
        postJson("/api/student/plans/1/abandon", other, Map.of()).andExpect(status().isForbidden());
        postJson("/api/student/plan-tasks/1/checkin", other, Map.of("doneCnt", 5)).andExpect(status().isForbidden());
        postJson("/api/student/plan-tasks/1/practice", other, Map.of()).andExpect(status().isForbidden());
        // 不存在的 id 与别人的 id 返回相同（S7）
        assertThat(body(getWith("/api/student/plans/1", other)).toString())
                .isEqualTo(body(getWith("/api/student/plans/999", other)).toString());
        assertThat(jdbc.queryForObject("SELECT done_cnt FROM plan_task WHERE id = 1", Integer.class)).isEqualTo(3);
    }
}
