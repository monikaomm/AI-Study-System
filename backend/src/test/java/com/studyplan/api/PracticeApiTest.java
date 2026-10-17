package com.studyplan.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.studyplan.support.ApiTestBase;

/**
 * UC-S-02 做题与判分。seed.sql 中知识点 2（根的判别式）正好 4 题：
 * Q2 单选 答案 C（已在错题本，id=1，掌握度 0.2，答错 2 次）、Q3 填空 答案 4（已在错题本，id=2，掌握度 0.4）、
 * Q9 单选 答案 B、Q21 多选 答案 AC。
 */
class PracticeApiTest extends ApiTestBase {

    private JsonNode start(String token, long subjectId, Long kpId, int count, boolean allowFewer) throws Exception {
        Map<String, Object> req = new HashMap<>();
        req.put("subjectId", subjectId);
        req.put("kpId", kpId);
        req.put("count", count);
        req.put("allowFewer", allowFewer);
        return body(postJson("/api/student/practice", token, req));
    }

    private static Map<String, Object> answer(long questionId, String answer) {
        Map<String, Object> m = new HashMap<>();
        m.put("questionId", questionId);
        m.put("answer", answer);
        return m;
    }

    @Test
    void startReturnsQuestionsWithoutAnswers() throws Exception {
        String token = studentToken();
        postJson("/api/student/practice", token, Map.of("subjectId", 1, "kpId", 2, "count", 4))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.questionCount").value(4))
                .andExpect(jsonPath("$.data.totalScore").value(40))
                .andExpect(jsonPath("$.data.questions.length()").value(4))
                .andExpect(jsonPath("$.data.questions[0].answer").doesNotExist())
                .andExpect(jsonPath("$.data.questions[0].analysis").doesNotExist());
    }

    @Test
    void gradesEveryVerdictAndUpdatesWrongBook() throws Exception {
        String token = studentToken();
        // 本用例只核对客观题的判分组合；主观题 101（seed 作业 1 用）的待批阅流程见 AssignmentApiTest
        jdbc.update("UPDATE question SET deleted_at = NOW() WHERE id = 101");
        long paperId = start(token, 1, 2L, 4, false).at("/data/paperId").asLong();
        List<Map<String, Object>> answers = List.of(
                answer(2, "B"),        // 错：错题本 id=1 再错一次
                answer(3, "４"),       // 全角 4，对：错题本 id=2 掌握度提升
                answer(21, "A"));      // 多选漏选：半分，新进错题本；Q9 未作答
        JsonNode r = body(postJson("/api/student/practice/" + paperId + "/submit", token,
                Map.of("batchNo", "b-test-1", "answers", answers)).andExpect(status().isOk())).get("data");

        assertThat(r.get("totalScore").asInt()).isEqualTo(40);
        assertThat(r.get("score").asInt()).isEqualTo(15);
        assertThat(r.get("correctCount").asInt()).isEqualTo(1);
        assertThat(r.get("partialCount").asInt()).isEqualTo(1);
        assertThat(r.get("wrongCount").asInt()).isEqualTo(1);
        assertThat(r.get("unansweredCount").asInt()).isEqualTo(1);
        assertThat(r.get("duplicate").asBoolean()).isFalse();

        Map<Long, JsonNode> items = new HashMap<>();
        r.get("items").forEach(i -> items.put(i.get("questionId").asLong(), i));
        assertThat(items.get(2L).get("verdict").asText()).isEqualTo("WRONG");
        assertThat(items.get(2L).get("wrongQuestionId").asLong()).isEqualTo(1);
        assertThat(items.get(2L).get("correctAnswer").asText()).isEqualTo("C");
        assertThat(items.get(2L).get("analysis").asText()).contains("判别式");
        assertThat(items.get(3L).get("verdict").asText()).isEqualTo("CORRECT");
        assertThat(items.get(9L).get("verdict").asText()).isEqualTo("UNANSWERED");
        assertThat(items.get(9L).get("wrongQuestionId").isNull()).isTrue();
        assertThat(items.get(21L).get("verdict").asText()).isEqualTo("PARTIAL");
        assertThat(items.get(21L).get("score").asInt()).isEqualTo(5);
        long newWrongId = items.get(21L).get("wrongQuestionId").asLong();

        // 错题 1：答错次数 2 → 3，掌握度 0.2 → 0.1，状态未掌握
        Map<String, Object> wq1 = jdbc.queryForMap("SELECT repeat_count, mastery, mastery_status, my_answer FROM wrong_question WHERE id = 1");
        assertThat(wq1.get("repeat_count")).isEqualTo(3);
        assertThat((BigDecimal) wq1.get("mastery")).isEqualByComparingTo("0.100");
        assertThat(wq1.get("mastery_status")).isEqualTo(0);
        assertThat(wq1.get("my_answer")).isEqualTo("B");
        // 错题 2：答对，掌握度 0.4 → 0.7，复习中
        Map<String, Object> wq2 = jdbc.queryForMap("SELECT mastery, mastery_status, repeat_count FROM wrong_question WHERE id = 2");
        assertThat((BigDecimal) wq2.get("mastery")).isEqualByComparingTo("0.700");
        assertThat(wq2.get("mastery_status")).isEqualTo(1);
        assertThat(wq2.get("repeat_count")).isEqualTo(1);
        // 新错题：来源 EXAM，已确认，带题干快照与正确答案
        Map<String, Object> created = jdbc.queryForMap(
                "SELECT source, recognize_status, question_type, chapter, correct_answer, my_answer FROM wrong_question WHERE id = ?", newWrongId);
        assertThat(created.get("source")).isEqualTo("EXAM");
        assertThat(created.get("recognize_status")).isEqualTo(1);
        assertThat(created.get("question_type")).isEqualTo("MULTI");
        assertThat(created.get("chapter")).isEqualTo("一元二次方程");
        assertThat(created.get("correct_answer")).isEqualTo("AC");
        // 分类统计同步：原 FILL 2 + CHOICE 1，新增 MULTI 1
        assertThat(jdbc.queryForObject("SELECT cnt FROM wrong_category WHERE student_id = 1 AND type = 'MULTI'", Integer.class))
                .isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT SUM(cnt) FROM wrong_category WHERE student_id = 1", Integer.class))
                .isEqualTo(4);
        // 作答记录 4 条（含未作答），批次号一致
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM answer_record WHERE paper_id = ? AND batch_no = 'b-test-1'",
                Integer.class, paperId)).isEqualTo(4);
    }

    @Test
    void resubmittingReturnsFirstResultWithoutNewRecords() throws Exception {
        String token = studentToken();
        long paperId = start(token, 1, 6L, 2, false).at("/data/paperId").asLong(); // Q15 答案 A、Q16 答案 D
        List<Map<String, Object>> answers = List.of(answer(15, "A"), answer(16, "A"));
        JsonNode first = body(postJson("/api/student/practice/" + paperId + "/submit", token,
                Map.of("batchNo", "batch-1", "answers", answers))).get("data");
        assertThat(first.get("score").asInt()).isEqualTo(10);

        // 同一批次重发（断网重试）与换批次再交，都返回首次结果
        for (String batch : new String[] {"batch-1", "batch-2"}) {
            JsonNode again = body(postJson("/api/student/practice/" + paperId + "/submit", token,
                    Map.of("batchNo", batch, "answers", List.of(answer(15, "A"), answer(16, "D"))))).get("data");
            assertThat(again.get("duplicate").asBoolean()).isTrue();
            assertThat(again.get("score").asInt()).isEqualTo(10);
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM answer_record WHERE paper_id = ?", Integer.class, paperId))
                .isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT repeat_count FROM wrong_question WHERE student_id = 1 AND question_id = 16 AND deleted_at IS NULL",
                Integer.class)).isEqualTo(1);
    }

    @Test
    void getShowsQuestionsBeforeAndResultAfterSubmit() throws Exception {
        String token = studentToken();
        long paperId = start(token, 1, 6L, 2, false).at("/data/paperId").asLong();
        getWith("/api/student/practice/" + paperId, token)
                .andExpect(jsonPath("$.data.submitted").value(false))
                .andExpect(jsonPath("$.data.questions.length()").value(2));
        postJson("/api/student/practice/" + paperId + "/submit", token,
                Map.of("batchNo", "b1", "answers", List.of(answer(15, "A"), answer(16, "D"))));
        getWith("/api/student/practice/" + paperId, token)
                .andExpect(jsonPath("$.data.submitted").value(true))
                .andExpect(jsonPath("$.data.questions.length()").value(0))
                .andExpect(jsonPath("$.data.result.score").value(20));
    }

    @Test
    void countOutsideOneToFiftyIsRejected() throws Exception {
        String token = studentToken();
        for (int count : new int[] {0, 51}) {
            postJson("/api/student/practice", token, Map.of("subjectId", 1, "count", count))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value("题量需在 1~50 之间"));
        }
        postJson("/api/student/practice", token, Map.of("subjectId", 1, "count", 1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.questionCount").value(1));
    }

    @Test
    void insufficientQuestionsAsksBeforeContinuing() throws Exception {
        String token = studentToken();
        // 数学共 22 题（21 道公共题，含主观题 101 + 学生所在班级的 1 道班级题）
        postJson("/api/student/practice", token, Map.of("subjectId", 1, "count", 50))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INSUFFICIENT_QUESTIONS"))
                .andExpect(jsonPath("$.data").value(22))
                .andExpect(jsonPath("$.message").value("该范围仅有 22 题，是否继续？"));
        postJson("/api/student/practice", token, Map.of("subjectId", 1, "count", 50, "allowFewer", true))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.questionCount").value(22));
    }

    @Test
    void chapterIncludesSubsections() throws Exception {
        // 知识点 1 "一元二次方程" 是章节，含小节 2、3：共 12 题（含主观题 101）
        postJson("/api/student/practice", studentToken(), Map.of("subjectId", 1, "kpId", 1, "count", 50))
                .andExpect(jsonPath("$.data").value(12));
    }

    @Test
    void classQuestionsOnlyForClassMembers() throws Exception {
        String outsider = registerUser("13512345678", "STUDENT");
        postJson("/api/student/practice", outsider, Map.of("subjectId", 1, "count", 50))
                .andExpect(jsonPath("$.code").value("INSUFFICIENT_QUESTIONS"))
                .andExpect(jsonPath("$.data").value(21));
    }

    @Test
    void knowledgePointFromAnotherSubjectIsRejected() throws Exception {
        postJson("/api/student/practice", studentToken(), Map.of("subjectId", 1, "kpId", 12, "count", 5))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("知识点不存在或不属于该科目"));
    }

    @Test
    void gradeMustBeFilledBeforeFirstPractice() throws Exception {
        String token = studentToken();
        jdbc.update("UPDATE student_profile SET grade = NULL WHERE user_id = 1");
        postJson("/api/student/practice", token, Map.of("subjectId", 1, "count", 5))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("PROFILE_INCOMPLETE"));
        putJson("/api/student/profile", token, Map.of("grade", "八年级")).andExpect(status().isOk());
        postJson("/api/student/practice", token, Map.of("subjectId", 1, "count", 5)).andExpect(status().isOk());
    }

    @Test
    void questionRemovedBeforeSubmitIsSkipped() throws Exception {
        String token = studentToken();
        long paperId = start(token, 1, 6L, 2, false).at("/data/paperId").asLong();
        jdbc.update("UPDATE question SET deleted_at = NOW() WHERE id = 16");
        JsonNode r = body(postJson("/api/student/practice/" + paperId + "/submit", token,
                Map.of("batchNo", "b1", "answers", List.of(answer(15, "A"), answer(16, "D"))))).get("data");
        assertThat(r.get("removedCount").asInt()).isEqualTo(1);
        assertThat(r.get("totalScore").asInt()).isEqualTo(10);
        assertThat(r.get("score").asInt()).isEqualTo(10);
        // 已下架的题不再被抽到
        postJson("/api/student/practice", token, Map.of("subjectId", 1, "kpId", 6, "count", 2))
                .andExpect(jsonPath("$.data").value(1));
    }

    @Test
    void costIsCappedAtTenMinutes() throws Exception {
        String token = studentToken();
        long paperId = start(token, 1, 6L, 2, false).at("/data/paperId").asLong();
        Map<String, Object> a = answer(15, "A");
        a.put("costMs", 99_999_999);
        a.put("uncertain", true);
        postJson("/api/student/practice/" + paperId + "/submit", token,
                Map.of("batchNo", "b1", "answers", List.of(a))).andExpect(status().isOk());
        Map<String, Object> rec = jdbc.queryForMap("SELECT cost_ms, is_uncertain FROM answer_record WHERE paper_id = ? AND question_id = 15", paperId);
        assertThat(rec.get("cost_ms")).isEqualTo(600_000);
        assertThat(rec.get("is_uncertain")).isEqualTo(1);
    }

    @Test
    void answersMustBelongToThePaperAndNotRepeat() throws Exception {
        String token = studentToken();
        long paperId = start(token, 1, 6L, 2, false).at("/data/paperId").asLong();
        postJson("/api/student/practice/" + paperId + "/submit", token,
                Map.of("batchNo", "b1", "answers", List.of(answer(1, "A"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("提交的题目不属于本次练习"));
        postJson("/api/student/practice/" + paperId + "/submit", token,
                Map.of("batchNo", "b1", "answers", List.of(answer(15, "A"), answer(15, "B"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("同一题提交了多个答案"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM answer_record WHERE paper_id = ?", Integer.class, paperId)).isZero();
    }

    @Test
    void anotherStudentsPaperIsForbidden() throws Exception {
        long paperId = start(studentToken(), 1, 6L, 2, false).at("/data/paperId").asLong();
        String other = registerUser("13587654321", "STUDENT");
        getWith("/api/student/practice/" + paperId, other).andExpect(status().isForbidden());
        postJson("/api/student/practice/" + paperId + "/submit", other,
                Map.of("batchNo", "b1", "answers", new ArrayList<>())).andExpect(status().isForbidden());
        // 教师的作业卷（id=1）不是学生的自主练习，同样 403
        getWith("/api/student/practice/1", studentToken()).andExpect(status().isForbidden());
        // 不存在的 id 与越权返回相同结果，不泄露存在性（S7）
        getWith("/api/student/practice/999999", studentToken()).andExpect(status().isForbidden());
    }

    @Test
    void catalogListsSubjectsAndKnowledgePoints() throws Exception {
        String token = parentToken();
        getWith("/api/catalog/subjects", token)
                .andExpect(jsonPath("$.data.length()").value(3))
                .andExpect(jsonPath("$.data[0].name").value("数学"));
        getWith("/api/catalog/knowledge-points?subjectId=1", token)
                .andExpect(jsonPath("$.data.length()").value(8));
    }
}
