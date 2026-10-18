package com.studyplan.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.studyplan.support.ApiTestBase;

/**
 * UC-S-13 AI 讲解答疑 / UC-P-07 家长查看答疑记录（只读）。
 * seed.sql：学生 1 有一条已回答的答疑（题 2、知识点 2）；学生 1 对家长 3 的"答疑记录"默认不开放；
 * 错题 1 = 题 2（知识点 2 根的判别式）。测试环境 app.ai.timeout = 500ms，Mock 遇到 #timeout 不返回、#error 出错。
 */
class QaApiTest extends ApiTestBase {

    private static final String Q = "/api/student/qa";
    private static final String CHILD_QA = "/api/parent/children/1/qa";

    private static Map<String, Object> ask(String text, String key, long id) {
        Map<String, Object> m = new HashMap<>();
        m.put("askText", text);
        m.put(key, id);
        return m;
    }

    private void openQaToParent() throws Exception {
        putJson("/api/student/privacy/parents/" + jdbc.queryForObject(
                        "SELECT id FROM family_binding WHERE parent_id = 3 AND student_id = 1", Long.class), studentToken(),
                Map.of("followDefault", false, "scope", Map.of("wrong", true, "report", true, "plan", true, "qa", true)))
                .andExpect(status().isOk());
    }

    // ------------------------------------------------------------------ 主流程

    @Test
    void askAboutAWrongQuestionGetsAStepByStepLabelledAnswer() throws Exception {
        JsonNode r = body(postJson(Q, studentToken(), ask("为什么判别式小于 0 就没有实根？", "wrongQuestionId", 1))
                .andExpect(status().isOk())).get("data");
        assertThat(r.get("status").asText()).isEqualTo("ANSWERED");
        assertThat(r.get("aiAnswer").asText()).startsWith("（AI 生成，仅供参考）").contains("第 1 步").contains("根的判别式");
        assertThat(r.get("aiNotice").asText()).isEqualTo("AI 生成，仅供参考");
        assertThat(r.get("questionId").asLong()).isEqualTo(2);
        assertThat(r.get("kpName").asText()).isEqualTo("根的判别式");
        assertThat(r.get("questionStem").asText()).contains("x² + 2x + 3 = 0");
        Map<String, Object> row = jdbc.queryForMap("SELECT audit_status, answered_at, ai_answer FROM qa_record WHERE id = ?",
                r.get("id").asLong());
        assertThat(row.get("audit_status")).isEqualTo(1);
        assertThat(row.get("answered_at")).isNotNull();
        getWith(Q, studentToken()).andExpect(jsonPath("$.data.records[0].id").value(r.get("id").asLong()));
    }

    @Test
    void askByQuestionOrKnowledgePointAndCheckAccess() throws Exception {
        String s = studentToken();
        postJson(Q, s, ask("这题怎么想？", "questionId", 9)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.kpId").value(2));
        postJson(Q, s, ask("韦达定理怎么记？", "kpId", 3)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.questionId").isEmpty())
                .andExpect(jsonPath("$.data.kpName").value("韦达定理"));
        postJson(Q, s, Map.of("askText", "随便问问")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("请选择要问的题目或知识点"));
        postJson(Q, s, ask("问", "kpId", 999)).andExpect(status().isBadRequest());
        // 别人的错题、没加入的班级的班级题：与不存在一样 403
        String other = registerUser("13655550001", "STUDENT");
        postJson(Q, other, ask("这题呢", "wrongQuestionId", 1)).andExpect(status().isForbidden());
        long classQ = jdbc.queryForObject("SELECT id FROM question WHERE source = 'CLASS' AND clazz_id = 1 LIMIT 1", Long.class);
        postJson(Q, other, ask("这题呢", "questionId", classQ)).andExpect(status().isForbidden());
        postJson(Q, s, ask("这题呢", "questionId", classQ)).andExpect(status().isOk()); // 学生 1 在班里
    }

    // ------------------------------------------------------------------ E1 长度

    @Test
    void questionLengthLimits() throws Exception {
        String s = studentToken();
        postJson(Q, s, ask("", "kpId", 2)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("请输入你的问题"));
        postJson(Q, s, ask("   ", "kpId", 2)).andExpect(status().isBadRequest());
        postJson(Q, s, ask("问".repeat(500), "kpId", 2)).andExpect(status().isOk());
        postJson(Q, s, ask("问".repeat(501), "kpId", 2)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("提问不能超过 500 字"));
    }

    // ------------------------------------------------------------------ E4 限流

    @Test
    void moreThanTenQuestionsAMinuteAreThrottled() throws Exception {
        jdbc.update("UPDATE qa_record SET create_time = DATE_SUB(NOW(), INTERVAL 1 DAY)"); // seed 那条不占名额
        String s = studentToken();
        for (int i = 1; i <= 10; i++) {
            postJson(Q, s, ask("第 " + i + " 问", "kpId", 2)).andExpect(status().isOk());
        }
        postJson(Q, s, ask("第 11 问", "kpId", 2)).andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("TOO_FREQUENT"));
        jdbc.update("UPDATE qa_record SET create_time = DATE_SUB(create_time, INTERVAL 2 MINUTE) WHERE student_id = 1");
        postJson(Q, s, ask("第 11 问", "kpId", 2)).andExpect(status().isOk());
    }

    // ------------------------------------------------------------------ E3 敏感词

    @Test
    void sensitiveQuestionsAreBlockedAndKeptForAudit() throws Exception {
        String s = studentToken();
        postJson(Q, s, ask("考试 作弊有什么办法", "kpId", 2)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("SENSITIVE_CONTENT"));
        Map<String, Object> row = jdbc.queryForMap("SELECT audit_status, ai_answer, answered_at FROM qa_record WHERE ask_text = '考试 作弊有什么办法'");
        assertThat(row.get("audit_status")).isEqualTo(0);
        assertThat(row.get("ai_answer")).isNull();
        assertThat(row.get("answered_at")).isNull();
        // 学生和家长的列表里都看不到被拦截的提问
        JsonNode mine = body(getWith(Q, s)).get("data");
        assertThat(mine.get("records").findValuesAsText("askText")).doesNotContain("考试 作弊有什么办法");
        openQaToParent();
        assertThat(body(getWith(CHILD_QA, parentToken())).at("/data/records").findValuesAsText("askText"))
                .doesNotContain("考试 作弊有什么办法");
    }

    // ------------------------------------------------------------------ E2 超时降级

    @Test
    void timeoutKeepsTheQuestionAndAllowsRetry() throws Exception {
        String s = studentToken();
        long start = System.currentTimeMillis();
        JsonNode r = body(postJson(Q, s, ask("#timeout 判别式怎么用", "kpId", 2))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("AI_TIMEOUT"))
                .andExpect(jsonPath("$.message").value("AI 讲解暂时没有响应，请稍后再试")));
        assertThat(System.currentTimeMillis() - start).isLessThan(5_000); // 按 500ms 超时降级，不等 Mock 的 60 秒
        long qaId = r.at("/data/qaId").asLong();
        assertThat(jdbc.queryForObject("SELECT answered_at IS NULL FROM qa_record WHERE id = ?", Boolean.class, qaId)).isTrue();
        getWith(Q, s).andExpect(jsonPath("$.data.records[0].status").value("PENDING"));

        postJson(Q + "/" + qaId + "/retry", s, Map.of()).andExpect(status().isServiceUnavailable()); // 仍然超时
        jdbc.update("UPDATE qa_record SET ask_text = '判别式怎么用' WHERE id = ?", qaId);           // 模拟服务恢复
        postJson(Q + "/" + qaId + "/retry", s, Map.of()).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ANSWERED"));
        // 别人的记录不能重发
        postJson(Q + "/" + qaId + "/retry", registerUser("13655550002", "STUDENT"), Map.of()).andExpect(status().isForbidden());

        postJson(Q, s, ask("#error 再问一次", "kpId", 2)).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("AI_TIMEOUT"));
    }

    // ------------------------------------------------------------------ UC-P-07 家长只读

    @Test
    void parentSeesAnsweredRecordsOnlyWhenTheChildAllowsIt() throws Exception {
        String p = parentToken();
        getWith(CHILD_QA, p).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("SCOPE_HIDDEN"));
        openQaToParent();
        postJson(Q, studentToken(), ask("#timeout 这个还没回答", "kpId", 2)).andExpect(status().isServiceUnavailable());
        JsonNode list = body(getWith(CHILD_QA, p).andExpect(status().isOk())).get("data");
        assertThat(list.get("total").asInt()).isEqualTo(1); // 只有 seed 那条已回答的
        assertThat(list.at("/records/0/aiAnswer").asText()).startsWith("（AI 生成，仅供参考）");
        // 按知识点筛选：章节 1 含下级 2；知识点 7 下没有
        getWith(CHILD_QA + "?kpId=1", p).andExpect(jsonPath("$.data.total").value(1));
        getWith(CHILD_QA + "?kpId=7", p).andExpect(jsonPath("$.data.total").value(0));
    }

    @Test
    void parentCannotAskReplyOrSeeOtherChildren() throws Exception {
        String p = parentToken();
        openQaToParent();
        long seedQa = jdbc.queryForObject("SELECT id FROM qa_record WHERE student_id = 1 LIMIT 1", Long.class);
        postJson(Q, p, ask("我替孩子问", "kpId", 2)).andExpect(status().isForbidden());           // E2：家长没有提问接口
        postJson(Q + "/" + seedQa + "/retry", p, Map.of()).andExpect(status().isForbidden());
        getWith(Q, p).andExpect(status().isForbidden());

        String other = registerUser("13655550003", "STUDENT");
        long otherId = body(getWith("/api/auth/me", other)).at("/data/id").asLong();
        String foreign = body(getWith("/api/parent/children/" + otherId + "/qa", p).andExpect(status().isForbidden())).toString();
        String missing = body(getWith("/api/parent/children/999999/qa", p).andExpect(status().isForbidden())).toString();
        assertThat(foreign).isEqualTo(missing);
        getWith(CHILD_QA, teacherToken()).andExpect(status().isForbidden());
        // 解绑后不能再看
        jdbc.update("UPDATE family_binding SET status = 'UNBOUND' WHERE parent_id = 3");
        getWith(CHILD_QA, p).andExpect(status().isForbidden());
    }
}
