package com.studyplan.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.fasterxml.jackson.databind.JsonNode;
import com.studyplan.service.ReportService;
import com.studyplan.support.ApiTestBase;

/**
 * UC-S-08 弱项分析与学情报告。seed.sql 中学生 1：
 *   知识点 2（根的判别式）：错题 1（答错 2 次）+ 错题 2（1 次）= 累计 3 次；作答 Q2、Q3 均错 → 正确率 0
 *     → 掌握度 = 0.5×0 + 0.5×3/(3+3) = 0.250，是弱项
 *   知识点 3（韦达定理）：错题 3（1 次）；作答 Q1、Q6 均对 → 正确率 1
 *     → 掌握度 = 0.5×1 + 0.5×3/(3+1) = 0.875，不是弱项
 */
class AnalysisApiTest extends ApiTestBase {

    @Autowired
    private ReportService reportService;

    private JsonNode weakness(String token, String query) throws Exception {
        return body(getWith("/api/student/analysis/weakness" + query, token).andExpect(status().isOk())).get("data");
    }

    private JsonNode point(JsonNode report, long kpId) {
        for (JsonNode p : report.get("knowledgePoints")) {
            if (p.get("kpId").asLong() == kpId) return p;
        }
        throw new AssertionError("没有知识点 " + kpId);
    }

    @Test
    void masteryCombinesErrorsAccuracyAndRanksWeakPoints() throws Exception {
        JsonNode r = weakness(studentToken(), "");
        assertThat(r.get("hasData").asBoolean()).isTrue();
        assertThat(r.get("wrongTotal").asInt()).isEqualTo(3);
        assertThat(r.get("answeredTotal").asInt()).isEqualTo(4);
        assertThat(r.get("correctRate").decimalValue()).isEqualByComparingTo("50.00");
        assertThat(r.at("/bySubject/0/subjectName").asText()).isEqualTo("数学");

        JsonNode kp2 = point(r, 2);
        assertThat(kp2.get("errorCount").asInt()).isEqualTo(3);
        assertThat(kp2.get("wrongQuestionCount").asInt()).isEqualTo(2);
        assertThat(kp2.get("accuracy").decimalValue()).isEqualByComparingTo("0");
        assertThat(kp2.get("mastery").decimalValue()).isEqualByComparingTo("0.250");
        assertThat(kp2.get("weak").asBoolean()).isTrue();
        assertThat(kp2.get("chapter").asText()).isEqualTo("一元二次方程");
        assertThat(kp2.get("suggestion").asText()).contains("根的判别式");

        JsonNode kp3 = point(r, 3);
        assertThat(kp3.get("mastery").decimalValue()).isEqualByComparingTo("0.875");
        assertThat(kp3.get("weak").asBoolean()).isFalse();

        assertThat(r.get("weakPoints")).hasSize(1);
        assertThat(r.at("/weakPoints/0/kpId").asLong()).isEqualTo(2);
        // 掌握度从低到高
        assertThat(r.at("/knowledgePoints/0/kpId").asLong()).isEqualTo(2);
    }

    @Test
    void olderErrorsWeighLessThanRecentOnes() throws Exception {
        jdbc.update("UPDATE wrong_question SET first_at = DATE_SUB(NOW(), INTERVAL 14 DAY) WHERE id IN (1, 2)");
        jdbc.update("UPDATE answer_record SET submit_at = DATE_SUB(NOW(), INTERVAL 14 DAY) WHERE question_id IN (2, 3)");
        JsonNode kp2 = point(weakness(studentToken(), ""), 2);
        // 半衰期 14 天：3 次错误衰减为 1.5，掌握度 = 0.5×3/(3+1.5) = 0.333
        assertThat(kp2.get("decayedErrors").decimalValue()).isEqualByComparingTo("1.500");
        assertThat(kp2.get("mastery").decimalValue()).isEqualByComparingTo("0.333");
        // 是否弱项看累计次数，不受衰减影响
        assertThat(kp2.get("weak").asBoolean()).isTrue();
    }

    @Test
    void weakThresholdIsThreeErrors() throws Exception {
        jdbc.update("UPDATE wrong_question SET repeat_count = 2 WHERE id = 3");
        assertThat(point(weakness(studentToken(), ""), 3).get("weak").asBoolean()).isFalse();
        jdbc.update("UPDATE wrong_question SET repeat_count = 3 WHERE id = 3");
        // 达到次数阈值但正确率高时，不应仅因历史错误被永久列为弱项。
        assertThat(point(weakness(studentToken(), ""), 3).get("weak").asBoolean()).isFalse();
        jdbc.update("UPDATE answer_record SET is_correct=0 WHERE question_id IN (1,6)");
        JsonNode r = weakness(studentToken(), "");
        assertThat(point(r, 3).get("weak").asBoolean()).isTrue();
        assertThat(r.get("weakPoints")).hasSize(2);
        assertThat(body(getWith("/api/student/analysis/weakness?top=1", studentToken())).at("/data/weakPoints")).hasSize(1);
    }

    @Test
    void periodFiltersByTime() throws Exception {
        jdbc.update("UPDATE wrong_question SET first_at = DATE_SUB(NOW(), INTERVAL 40 DAY)");
        jdbc.update("UPDATE answer_record SET submit_at = DATE_SUB(NOW(), INTERVAL 40 DAY)");
        String token = studentToken();
        JsonNode week = weakness(token, "?period=WEEK");
        assertThat(week.get("hasData").asBoolean()).isFalse();
        assertThat(week.get("message").asText()).isEqualTo("暂无数据，先去做几道题吧");
        assertThat(week.get("knowledgePoints")).isEmpty();
        assertThat(weakness(token, "?period=MONTH").get("hasData").asBoolean()).isFalse();
        assertThat(weakness(token, "?period=ALL").get("wrongTotal").asInt()).isEqualTo(3);
    }

    @Test
    void unlabeledWrongQuestionsAreCountedAsUnclassified() throws Exception {
        jdbc.update("""
                INSERT INTO wrong_question (student_id, subject_id, question_type, source, stem_snapshot, recognize_status, repeat_count)
                VALUES (1, 1, 'FILL', 'MANUAL', '未标注知识点的题', 1, 1)
                """);
        JsonNode r = weakness(studentToken(), "");
        assertThat(r.get("unclassifiedCount").asInt()).isEqualTo(1);
        assertThat(r.get("message").asText()).contains("未分类");
    }

    @Test
    void invalidParametersAreRejected() throws Exception {
        String token = studentToken();
        getWith("/api/student/analysis/weakness?period=YEAR", token).andExpect(status().isBadRequest());
        getWith("/api/student/analysis/weakness?top=0", token).andExpect(status().isBadRequest());
        getWith("/api/student/analysis/weakness?top=21", token).andExpect(status().isBadRequest());
    }

    @Test
    void newStudentHasNoData() throws Exception {
        JsonNode r = weakness(registerUser("13500004444", "STUDENT"), "");
        assertThat(r.get("hasData").asBoolean()).isFalse();
        assertThat(r.get("weakPoints")).isEmpty();
    }

    @Test
    void generatedReportSnapshotsWeakPoints() throws Exception {
        String token = studentToken();
        JsonNode rep = body(postJson("/api/student/reports", token, Map.of("period", "ALL"))
                .andExpect(status().isOk())).get("data");
        assertThat(rep.get("type").asText()).isEqualTo("PERSONAL");
        assertThat(rep.get("wrongTotal").asInt()).isEqualTo(3);
        assertThat(rep.at("/weakSnapshot/0/kpName").asText()).isEqualTo("根的判别式");
        assertThat(rep.at("/weakSnapshot/0/cnt").asInt()).isEqualTo(3);
        // 当前进行中方案（seed 方案 1）还没有完成的任务
        assertThat(rep.get("planRate").decimalValue()).isEqualByComparingTo("0");

        long id = rep.get("id").asLong();
        JsonNode list = body(getWith("/api/student/reports", token)).get("data");
        assertThat(list.get(0).get("id").asLong()).isEqualTo(id);
        // seed 中的报告 1 能被解析（weak_snapshot 格式与 seed 一致）
        boolean seedFound = false;
        for (JsonNode x : list) {
            if (x.get("id").asLong() == 1) {
                seedFound = true;
                assertThat(x.at("/weakSnapshot/0/kpId").asLong()).isEqualTo(2);
            }
        }
        assertThat(seedFound).isTrue();
        getWith("/api/student/reports/" + id, token).andExpect(status().isOk());
        postJson("/api/student/reports", token, Map.of("period", "DAY")).andExpect(status().isBadRequest());
    }

    @Test
    void reportsAreOwnerOnly() throws Exception {
        String other = registerUser("13500005555", "STUDENT");
        getWith("/api/student/reports/1", other).andExpect(status().isForbidden());
        // 报告 2 是班级报告，不是学生个人报告
        getWith("/api/student/reports/2", studentToken()).andExpect(status().isForbidden());
        getWith("/api/student/analysis/weakness", parentToken()).andExpect(status().isForbidden());
    }

    @Test
    void weeklyJobGeneratesReportsAndNotifiesParents() throws Exception {
        int before = jdbc.queryForObject("SELECT COUNT(*) FROM notification WHERE receiver_id = 3 AND type = 'WEEKLY'", Integer.class);
        assertThat(reportService.generateWeeklyForAll()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM report WHERE owner_id = 1 AND type = 'PERSONAL'", Integer.class))
                .isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM notification WHERE receiver_id = 3 AND type = 'WEEKLY'", Integer.class))
                .isEqualTo(before + 1);
        List<Map<String, Object>> latest = jdbc.queryForList(
                "SELECT period, wrong_total FROM report WHERE owner_id = 1 ORDER BY id DESC LIMIT 1");
        assertThat(latest.get(0).get("period")).isEqualTo("WEEK");
        // 上周没有数据（seed 数据都是本周的）
        assertThat(latest.get(0).get("wrong_total")).isEqualTo(0);
    }

    @Test
    void rosterWrongCountFollowsTheWrongBook() throws Exception {
        String token = studentToken();
        postJson("/api/student/wrong-questions/batch-delete", token, Map.of("ids", List.of(1))).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT wrong_count FROM class_member WHERE student_id = 1", Integer.class)).isEqualTo(2);
        postJson("/api/student/wrong-questions/1/restore", token, Map.of()).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT wrong_count FROM class_member WHERE student_id = 1", Integer.class)).isEqualTo(3);
        getWith("/api/student/analysis/weakness", token).andExpect(jsonPath("$.data.wrongTotal").value(3));
    }
}
