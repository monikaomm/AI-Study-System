package com.studyplan.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.studyplan.support.ApiTestBase;

/**
 * UC-S-06 错题重做与举一反三。
 * seed.sql：学生 1 的错题 1 = 题 2（知识点 2，单选，答案 C，错 2 次，掌握度 0.2）、错题 2 = 题 3（知识点 2）、
 * 错题 3 = 题 6（知识点 3）、错题 4 = 待确认的拍照错题。知识点 2 下的题：2、3、9、21（多选）、101（主观）。
 */
class WrongRedoApiTest extends ApiTestBase {

    private static final String W = "/api/student/wrong-questions/";

    private JsonNode submit(String token, long paperId, List<Map<String, Object>> answers) throws Exception {
        return body(postJson("/api/student/practice/" + paperId + "/submit", token,
                Map.of("batchNo", "redo-" + paperId, "answers", answers)).andExpect(status().isOk())).get("data");
    }

    private Map<String, Object> wq(long id) {
        return jdbc.queryForMap("SELECT mastery, mastery_status, repeat_count, last_review_at, my_answer FROM wrong_question WHERE id = ?", id);
    }

    private static List<Long> questionIds(JsonNode paper) {
        List<Long> ids = new ArrayList<>();
        paper.get("questions").forEach(q -> ids.add(q.get("questionId").asLong()));
        return ids;
    }

    // ------------------------------------------------------------------ 重做

    @Test
    void redoTheOriginalQuestionAndMasteryGoesUp() throws Exception {
        String t = studentToken();
        JsonNode paper = body(postJson(W + "1/redo", t, Map.of()).andExpect(status().isOk())).get("data");
        assertThat(questionIds(paper)).containsExactly(2L);
        assertThat(paper.get("title").asText()).startsWith("错题重做 · ");
        assertThat(paper.at("/questions/0/answer").isMissingNode()).isTrue(); // 作答时看不到答案

        JsonNode r = submit(t, paper.get("paperId").asLong(), List.of(Map.of("questionId", 2, "answer", "c")));
        assertThat(r.at("/items/0/verdict").asText()).isEqualTo("CORRECT");
        Map<String, Object> after = wq(1);
        assertThat((BigDecimal) after.get("mastery")).isEqualByComparingTo("0.500"); // 0.2 + 0.3
        assertThat(after.get("mastery_status")).isEqualTo(1);                       // 复习中
        assertThat(after.get("repeat_count")).isEqualTo(2);                         // 答对不加次数
        assertThat(after.get("last_review_at")).isNotNull();

        // 再对一次：0.8，已掌握
        long p2 = body(postJson(W + "1/redo", t, Map.of())).at("/data/paperId").asLong();
        submit(t, p2, List.of(Map.of("questionId", 2, "answer", "C")));
        assertThat((BigDecimal) wq(1).get("mastery")).isEqualByComparingTo("0.800");
        assertThat(wq(1).get("mastery_status")).isEqualTo(2);
        // 错题本列表里同步可见
        getWith(W + "1", t).andExpect(jsonPath("$.data.masteryStatus").value(2));
    }

    @Test
    void redoWrongAgainCountsAnotherMistake() throws Exception {
        String t = studentToken();
        long paperId = body(postJson(W + "1/redo", t, Map.of())).at("/data/paperId").asLong();
        JsonNode r = submit(t, paperId, List.of(Map.of("questionId", 2, "answer", "A")));
        assertThat(r.at("/items/0/verdict").asText()).isEqualTo("WRONG");
        assertThat(r.at("/items/0/wrongQuestionId").asLong()).isEqualTo(1); // 还是这道错题，没有新建
        Map<String, Object> after = wq(1);
        assertThat(after.get("repeat_count")).isEqualTo(3);
        assertThat((BigDecimal) after.get("mastery")).isEqualByComparingTo("0.100"); // 减半
        assertThat(after.get("my_answer")).isEqualTo("A");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM wrong_question WHERE student_id = 1 AND question_id = 2", Integer.class))
                .isEqualTo(1);
        // 重复交卷不会再判一次
        JsonNode again = body(postJson("/api/student/practice/" + paperId + "/submit", t,
                Map.of("batchNo", "redo-" + paperId, "answers", List.of(Map.of("questionId", 2, "answer", "A"))))).get("data");
        assertThat(again.get("duplicate").asBoolean()).isTrue();
        assertThat(wq(1).get("repeat_count")).isEqualTo(3);
    }

    @Test
    void questionsThatCannotBeRedoneExplainWhy() throws Exception {
        String t = studentToken();
        // 已确认、但题库里没有原题的拍照错题
        jdbc.update("UPDATE wrong_question SET recognize_status = 1, kp_id = 2, subject_id = 1, stem_snapshot = '拍照题' WHERE id = 4");
        postJson(W + "4/redo", t, Map.of()).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("NO_ORIGINAL"));
        postJson(W + "4/similar", t, Map.of()).andExpect(status().isOk()); // 但能练同类题
        // 原题已下架
        jdbc.update("UPDATE question SET deleted_at = NOW() WHERE id = 6");
        postJson(W + "3/redo", t, Map.of()).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("QUESTION_REMOVED"));
        // 主观题
        jdbc.update("INSERT INTO wrong_question (student_id, question_id, subject_id, kp_id, question_type, chapter, source, stem_snapshot, "
                + "recognize_status, mastery, mastery_status, repeat_count) VALUES (1, 101, 1, 2, 'SUBJECTIVE', '一元二次方程', 'EXAM', '主观题', 1, 0, 0, 1)");
        long subjective = jdbc.queryForObject("SELECT id FROM wrong_question WHERE question_id = 101", Long.class);
        postJson(W + subjective + "/redo", t, Map.of()).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("SUBJECTIVE_REDO"));
        // 没填年级（与自主练习同样的前置条件）
        jdbc.update("UPDATE student_profile SET grade = NULL WHERE user_id = 1");
        postJson(W + "1/redo", t, Map.of()).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("PROFILE_INCOMPLETE"));
    }

    // ------------------------------------------------------------------ 举一反三

    @Test
    void similarQuestionsSkipTheOriginalSubjectiveAndPreferNewOnes() throws Exception {
        String t = studentToken();
        JsonNode two = body(postJson(W + "1/similar?count=2", t, Map.of()).andExpect(status().isOk())).get("data");
        assertThat(questionIds(two)).containsExactlyInAnyOrder(9L, 21L); // 题 3 已在错题本里，排在后面
        assertThat(two.get("title").asText()).startsWith("举一反三 · 根的判别式");

        JsonNode three = body(postJson(W + "1/similar?count=3", t, Map.of())).get("data");
        assertThat(questionIds(three)).containsExactlyInAnyOrder(9L, 21L, 3L);
        assertThat(questionIds(three).get(2)).isEqualTo(3L);

        // 题不够：按现有题量出卷，不含原题 2 和主观题 101
        JsonNode all = body(postJson(W + "1/similar?count=10", t, Map.of())).get("data");
        assertThat(all.get("questionCount").asInt()).isEqualTo(3);
        assertThat(questionIds(all)).doesNotContain(2L, 101L);

        postJson(W + "1/similar?count=0", t, Map.of()).andExpect(status().isBadRequest());
        postJson(W + "1/similar?count=11", t, Map.of()).andExpect(status().isBadRequest());
    }

    @Test
    void similarNeedsAKnowledgePointAndOtherQuestions() throws Exception {
        String t = studentToken();
        jdbc.update("UPDATE question SET deleted_at = NOW() WHERE id IN (3, 9, 21)");
        postJson(W + "1/similar", t, Map.of()).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("NO_QUESTIONS"));
        jdbc.update("UPDATE wrong_question SET kp_id = NULL WHERE id = 1");
        postJson(W + "1/similar", t, Map.of()).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("NO_KNOWLEDGE_POINT"));
    }

    @Test
    void similarPracticeFeedsKnowledgePointMasteryAndNewMistakes() throws Exception {
        String t = studentToken();
        JsonNode before = body(getWith("/api/student/analysis/weakness?period=ALL", t)).get("data");
        int attemptsBefore = 0;
        for (JsonNode k : before.get("knowledgePoints")) {
            if (k.get("kpId").asLong() == 2) attemptsBefore = k.get("attempts").asInt();
        }
        JsonNode paper = body(postJson(W + "1/similar?count=2", t, Map.of())).get("data");
        // 题 9 答对、题 21 答错：答对计入知识点正确率，答错的题自动进错题本
        submit(t, paper.get("paperId").asLong(), List.of(Map.of("questionId", 9, "answer", "B"), Map.of("questionId", 21, "answer", "B")));
        JsonNode after = body(getWith("/api/student/analysis/weakness?period=ALL", t)).get("data");
        for (JsonNode k : after.get("knowledgePoints")) {
            if (k.get("kpId").asLong() == 2) assertThat(k.get("attempts").asInt()).isEqualTo(attemptsBefore + 2);
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM wrong_question WHERE student_id = 1 AND question_id = 21 AND deleted_at IS NULL",
                Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM wrong_question WHERE student_id = 1 AND question_id = 9", Integer.class))
                .isZero();
        // 原错题本身不变：只有重做原题才改它的掌握度
        assertThat((BigDecimal) wq(1).get("mastery")).isEqualByComparingTo("0.200");
    }

    // ------------------------------------------------------------------ S6

    @Test
    void someoneElsesWrongQuestionLooksLikeAMissingOne() throws Exception {
        String other = registerUser("13599990001", "STUDENT");
        for (String action : List.of("redo", "similar")) {
            String foreign = body(postJson(W + "1/" + action, other, Map.of()).andExpect(status().isForbidden())).toString();
            String missing = body(postJson(W + "999999/" + action, other, Map.of()).andExpect(status().isForbidden())).toString();
            assertThat(foreign).isEqualTo(missing);
        }
        // 已删除的错题也不能重做
        jdbc.update("UPDATE wrong_question SET deleted_at = NOW() WHERE id = 1");
        postJson(W + "1/redo", studentToken(), Map.of()).andExpect(status().isForbidden());
        postJson(W + "2/redo", teacherToken(), Map.of()).andExpect(status().isForbidden());
        postJson(W + "2/redo", parentToken(), Map.of()).andExpect(status().isForbidden());
    }
}
