package com.studyplan.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.fasterxml.jackson.databind.JsonNode;
import com.studyplan.config.AppProperties;
import com.studyplan.support.ApiTestBase;

/**
 * UC-T-06 智能组卷。seed.sql 数学题库（难度）：
 *   知识点 1 "一元二次方程"（含 2、3）共 11 题：难度 1 → Q7；2 → Q1 Q3 Q9 Q10 Q12；3 → Q2 Q11 Q13 Q21；4 → Q6
 *   知识点 8 "斜率与截距"：Q5(3) Q8(3，班级 1 专属题) Q17(2) Q19(3)
 *   知识点 6 "SAS 判定"：Q15(3) Q16(2)
 */
class PaperApiTest extends ApiTestBase {

    private static final String P = "/api/teacher/papers";

    @Autowired
    private AppProperties props;

    private Map<String, Object> req(List<Integer> kpIds, int count, Map<Integer, Integer> difficulty) {
        Map<String, Object> m = new HashMap<>();
        m.put("clazzId", 1);
        m.put("kpIds", kpIds);
        m.put("count", count);
        m.put("difficulty", difficulty);
        return m;
    }

    private JsonNode generate(String token, Map<String, Object> req) throws Exception {
        return body(postJson(P + "/generate", token, req).andExpect(status().isOk())).get("data");
    }

    private static int scoreSum(JsonNode paper) {
        int sum = 0;
        for (JsonNode q : paper.get("questions")) sum += q.get("score").asInt();
        return sum;
    }

    @Test
    void generatesDraftMatchingDifficultyDistribution() throws Exception {
        JsonNode p = generate(teacherToken(), req(List.of(1), 5, Map.of(2, 60, 3, 40)));
        assertThat(p.get("status").asInt()).isZero();
        assertThat(p.get("statusText").asText()).isEqualTo("草稿");
        assertThat(p.get("questionCount").asInt()).isEqualTo(5);
        assertThat(p.get("totalScore").asInt()).isEqualTo(100);
        assertThat(scoreSum(p)).isEqualTo(100);
        assertThat(p.get("kpCoverage").decimalValue()).isEqualByComparingTo("1");
        assertThat(p.get("version").asText()).isNotBlank();
        int d2 = 0, d3 = 0;
        Set<Long> ids = new HashSet<>();
        for (JsonNode q : p.get("questions")) {
            ids.add(q.get("questionId").asLong());
            if (q.get("difficulty").asInt() == 2) d2++;
            if (q.get("difficulty").asInt() == 3) d3++;
            assertThat(q.get("answer").asText()).isNotBlank(); // 教师预览含答案
        }
        assertThat(ids).hasSize(5); // 不重复
        assertThat(d2).isEqualTo(3);
        assertThat(d3).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT type FROM paper WHERE id = ?", String.class, p.get("id").asLong())).isEqualTo("HOMEWORK");
    }

    @Test
    void countAndDistributionBoundaries() throws Exception {
        String t = teacherToken();
        for (int count : new int[] {0, 51}) {
            postJson(P + "/generate", t, req(List.of(1), count, Map.of(2, 100))).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value("题量需在 1~50 之间"));
        }
        assertThat(generate(t, req(List.of(1), 1, Map.of(2, 100))).get("questionCount").asInt()).isEqualTo(1);
        // 50 通过范围校验（题库不足是另一回事：409 而不是 400）
        postJson(P + "/generate", t, req(List.of(1), 50, Map.of(2, 100))).andExpect(status().isConflict());
        for (Map<Integer, Integer> bad : List.of(Map.of(2, 99), Map.of(2, 60, 3, 41))) {
            postJson(P + "/generate", t, req(List.of(1), 5, bad)).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.startsWith("难度分布总和需为 100%")));
        }
        postJson(P + "/generate", t, req(List.of(1), 5, Map.of(6, 100))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("难度只能是 1~5 级"));
    }

    @Test
    void insufficientQuestionsOfferThreeOptions() throws Exception {
        String t = teacherToken();
        // 知识点 1 下难度 4 只有 Q6：要 8 题缺 7 题（E1）
        JsonNode err = body(postJson(P + "/generate", t, req(List.of(1), 8, Map.of(4, 100))).andExpect(status().isConflict()));
        assertThat(err.get("code").asText()).isEqualTo("INSUFFICIENT_QUESTIONS");
        assertThat(err.get("message").asText()).isEqualTo("符合条件的题目不足，缺少 7 题");
        assertThat(err.at("/data/missing").asInt()).isEqualTo(7);
        assertThat(err.at("/data/options").toString()).contains("LOWER_DIFFICULTY", "FEWER", "CROSS_KP");

        Map<String, Object> lower = req(List.of(1), 8, Map.of(4, 100));
        lower.put("allowLowerDifficulty", true);
        JsonNode p1 = generate(t, lower);
        assertThat(p1.get("questionCount").asInt()).isEqualTo(8);
        assertThat(p1.get("notice").asText()).contains("已降低难度补充 7 题");
        for (JsonNode q : p1.get("questions")) assertThat(q.get("difficulty").asInt()).isLessThanOrEqualTo(4);

        Map<String, Object> fewer = req(List.of(1), 8, Map.of(4, 100));
        fewer.put("allowFewer", true);
        JsonNode p2 = generate(t, fewer);
        assertThat(p2.get("questionCount").asInt()).isEqualTo(1);
        assertThat(p2.get("notice").asText()).contains("已减少为 1 题");

        Map<String, Object> cross = req(List.of(1), 8, Map.of(4, 100));
        cross.put("allowCrossKp", true);
        JsonNode p3 = generate(t, cross);
        assertThat(p3.get("questionCount").asInt()).isEqualTo(8);
        assertThat(p3.get("notice").asText()).contains("其他知识点补充 7 题");
    }

    @Test
    void classBankIsPreferred() throws Exception {
        JsonNode p = generate(teacherToken(), req(List.of(8), 1, Map.of(3, 100)));
        assertThat(p.at("/questions/0/questionId").asLong()).isEqualTo(8);
        assertThat(p.at("/questions/0/source").asText()).isEqualTo("CLASS");
    }

    @Test
    void knowledgePointCoverageMustReachEightyPercent() throws Exception {
        jdbc.update("INSERT INTO knowledge_point (id, subject_id, parent_id, name, level) VALUES (20, 1, NULL, '二次函数', 1)");
        String t = teacherToken();
        JsonNode err = body(postJson(P + "/generate", t, req(List.of(1, 20), 2, Map.of(2, 100))).andExpect(status().isConflict()));
        assertThat(err.get("code").asText()).isEqualTo("KP_COVERAGE_LOW");
        assertThat(err.get("message").asText()).contains("50%").contains("二次函数");
        // 5 个知识点覆盖 4 个 = 80%：通过
        JsonNode ok = generate(t, req(List.of(1, 2, 3, 5, 20), 4, Map.of(2, 100)));
        assertThat(ok.get("kpCoverage").decimalValue()).isEqualByComparingTo("0.8");
    }

    @Test
    void knowledgePointsMustShareOneSubject() throws Exception {
        postJson(P + "/generate", teacherToken(), req(List.of(1, 12), 2, Map.of(2, 100))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("所选知识点需属于同一科目"));
    }

    @Test
    void timeoutReturnsWhatWasDrawn() throws Exception {
        Duration original = props.getPaper().getGenerateTimeout();
        try {
            props.getPaper().setGenerateTimeout(Duration.ZERO);
            postJson(P + "/generate", teacherToken(), req(List.of(1), 5, Map.of(2, 100))).andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("GENERATE_TIMEOUT"));
        } finally {
            props.getPaper().setGenerateTimeout(original);
        }
    }

    @Test
    void editDraftWithVersionCheck() throws Exception {
        String t = teacherToken();
        JsonNode p = generate(t, req(List.of(1), 3, Map.of(2, 100)));
        long id = p.get("id").asLong();
        String v1 = p.get("version").asText();
        long first = p.at("/questions/0/questionId").asLong();

        JsonNode afterReplace = body(postJson(P + "/" + id + "/questions/" + first + "/replace", t, Map.of("version", v1))
                .andExpect(status().isOk())).get("data");
        String v2 = afterReplace.get("version").asText();
        assertThat(v2).isNotEqualTo(v1);
        Set<Long> ids = new HashSet<>();
        afterReplace.get("questions").forEach(q -> ids.add(q.get("questionId").asLong()));
        assertThat(ids).hasSize(3).doesNotContain(first);

        // 旧版本号再编辑：并发冲突（E5）
        postJson(P + "/" + id + "/questions", t, Map.of("questionId", 4, "version", v1)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("VERSION_CONFLICT"));
        // 同一秒内连续编辑，版本号也各不相同
        JsonNode added = body(postJson(P + "/" + id + "/questions", t, Map.of("questionId", 4, "version", v2))
                .andExpect(status().isOk())).get("data");
        String v3 = added.get("version").asText();
        assertThat(v3).isNotEqualTo(v2);
        assertThat(added.get("questionCount").asInt()).isEqualTo(4);
        assertThat(scoreSum(added)).isEqualTo(100);

        postJson(P + "/" + id + "/questions", t, Map.of("questionId", 4, "version", v3)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DUPLICATE_QUESTION"));
        JsonNode removed = body(mvc.perform(auth(delete(P + "/" + id + "/questions/4?version=" + v3), t))
                .andExpect(status().isOk())).get("data");
        assertThat(removed.get("questionCount").asInt()).isEqualTo(3);
        assertThat(scoreSum(removed)).isEqualTo(100);
        putJson(P + "/" + id, t, Map.of("title", "新标题", "version", removed.get("version").asText()))
                .andExpect(jsonPath("$.data.title").value("新标题"));
    }

    @Test
    void draftKeepsAtLeastOneQuestion() throws Exception {
        String t = teacherToken();
        JsonNode p = generate(t, req(List.of(6), 1, Map.of(2, 100)));
        mvc.perform(auth(delete(P + "/" + p.get("id").asLong() + "/questions/" + p.at("/questions/0/questionId").asLong()
                        + "?version=" + p.get("version").asText()), t))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value("试卷至少保留 1 题"));
    }

    @Test
    void unusableQuestionsCannotBeAdded() throws Exception {
        String t = teacherToken();
        JsonNode p = generate(t, req(List.of(6), 1, Map.of(2, 100)));
        jdbc.update("UPDATE question SET deleted_at = NOW() WHERE id = 4");
        postJson(P + "/" + p.get("id").asLong() + "/questions", t, Map.of("questionId", 4, "version", p.get("version").asText()))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value("题目不存在或不可用"));
    }

    @Test
    void publishedPaperIsImmutableButCanBeCopied() throws Exception {
        String t = teacherToken();
        JsonNode seed = body(getWith(P + "/1", t)).get("data"); // seed 中已发布的作业
        assertThat(seed.get("status").asInt()).isEqualTo(1);
        postJson(P + "/1/questions/1/replace", t, Map.of("version", seed.get("version").asText()))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PAPER_LOCKED"));
        JsonNode copy = body(postJson(P + "/1/copy", t, Map.of()).andExpect(status().isOk())).get("data");
        assertThat(copy.get("status").asInt()).isZero();
        assertThat(copy.get("questionCount").asInt()).isEqualTo(5); // seed 作业 1：4 道客观题 + 主观题 101
        assertThat(copy.get("title").asText()).endsWith("（副本）");
        assertThat(body(getWith(P, t)).get("data")).hasSize(2);
    }

    @Test
    void s6_otherTeacherCannotUseMyClassOrPaper() throws Exception {
        String other = registerUser("13511110006", "TEACHER");
        postJson(P + "/generate", other, req(List.of(1), 2, Map.of(2, 100))).andExpect(status().isForbidden());
        String mine = body(getWith(P + "/1", other).andExpect(status().isForbidden())).toString();
        String missing = body(getWith(P + "/999999", other).andExpect(status().isForbidden())).toString();
        assertThat(mine).isEqualTo(missing);
        postJson(P + "/1/copy", other, Map.of()).andExpect(status().isForbidden());
        getWith(P + "/1/review", other).andExpect(status().isForbidden());
        // 学生的自主练习卷不是作业卷，教师也看不到
        getWith(P + "/1", studentToken()).andExpect(status().isForbidden());
    }
}
