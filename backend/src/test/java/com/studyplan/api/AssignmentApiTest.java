package com.studyplan.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.studyplan.support.ApiTestBase;

/**
 * UC-T-07 分层布置作业 / UC-S-12 我的作业 / UC-T-08 作业批改与讲评。
 * 用知识点 6 组 2 题的卷：Q16（难度 2，答案 D）、Q15（难度 3，答案 A）。
 */
class AssignmentApiTest extends ApiTestBase {

    private static final String P = "/api/teacher/papers";
    private static final String S = "/api/student/assignments";

    private static LocalDateTime minuteFromNow(int minutes) {
        return LocalDateTime.now(ZoneId.of("Asia/Shanghai")).truncatedTo(ChronoUnit.MINUTES).plusMinutes(minutes);
    }

    private JsonNode draft(String teacher, long clazzId) throws Exception {
        Map<String, Object> req = new HashMap<>();
        req.put("clazzId", clazzId);
        req.put("kpIds", List.of(6));
        req.put("count", 2);
        req.put("difficulty", Map.of(2, 50, 3, 50));
        return body(postJson(P + "/generate", teacher, req).andExpect(status().isOk())).get("data");
    }

    private Map<String, Object> publishReq(LocalDateTime deadline, Map<String, List<Long>> layers, boolean confirm) {
        Map<String, Object> m = new HashMap<>();
        m.put("deadline", deadline.toString().length() == 16 ? deadline + ":00" : deadline.toString());
        m.put("layers", layers);
        m.put("confirmEmptyLayers", confirm);
        return m;
    }

    private long publishToStudent1(String teacher) throws Exception {
        long id = draft(teacher, 1).get("id").asLong();
        postJson(P + "/" + id + "/publish", teacher, publishReq(minuteFromNow(60), Map.of("BASIC", List.of(1L)), true))
                .andExpect(status().isOk());
        return id;
    }

    private static Map<String, Object> answer(long questionId, String answer) {
        Map<String, Object> m = new HashMap<>();
        m.put("questionId", questionId);
        m.put("answer", answer);
        return m;
    }

    @Test
    void deadlineMustBeInTheFutureToTheMinute() throws Exception {
        String t = teacherToken();
        long id = draft(t, 1).get("id").asLong();
        Map<String, List<Long>> layers = Map.of("BASIC", List.of(1L));
        postJson(P + "/" + id + "/publish", t, publishReq(minuteFromNow(0), layers, true)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("截止时间不能早于当前时间"));
        postJson(P + "/" + id + "/publish", t, publishReq(minuteFromNow(-1), layers, true)).andExpect(status().isBadRequest());
        postJson(P + "/" + id + "/publish", t, publishReq(minuteFromNow(30).plusSeconds(15), layers, true))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value("截止时间精确到分钟，请不要带秒"));
        // 下一分钟起都合法；用 +2 分钟避免测试恰好跨过整分钟时误判
        postJson(P + "/" + id + "/publish", t, publishReq(minuteFromNow(2), layers, true)).andExpect(status().isOk());
    }

    @Test
    void emptyClassCannotReceiveHomework() throws Exception {
        String t = teacherToken();
        long clazz = body(postJson("/api/teacher/classes", t, Map.of("name", "空班级"))).at("/data/id").asLong();
        long id = draft(t, clazz).get("id").asLong();
        postJson(P + "/" + id + "/publish", t, publishReq(minuteFromNow(60), Map.of("BASIC", List.of(1L)), true))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CLASS_EMPTY"));
    }

    @Test
    void layersAreValidatedAndEmptyLayersNeedConfirmation() throws Exception {
        String t = teacherToken();
        long id = draft(t, 1).get("id").asLong();
        String url = P + "/" + id + "/publish";
        postJson(url, t, publishReq(minuteFromNow(60), Map.of("BASIC", List.of(1L)), false)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EMPTY_LAYER_CONFIRM"))
                .andExpect(jsonPath("$.message").value("「提升」「挑战」层未选中任何学生，将被跳过，确认发布？"));
        postJson(url, t, publishReq(minuteFromNow(60), Map.of("BASIC", List.of()), true)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("请至少选择 1 名学生"));
        postJson(url, t, publishReq(minuteFromNow(60), Map.of("BASIC", List.of(1L), "PLUS", List.of(1L)), true))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value("同一学生只能分在一个层"));
        postJson(url, t, publishReq(minuteFromNow(60), Map.of("BASIC", List.of(2L)), true)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("所选学生不在本班"));
        postJson(url, t, publishReq(minuteFromNow(60), Map.of("EXPERT", List.of(1L)), true)).andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("SELECT status FROM paper WHERE id = ?", Integer.class, id)).isZero();
    }

    @Test
    void publishNotifiesStudentAndParentAndIsIdempotent() throws Exception {
        String t = teacherToken();
        long id = draft(t, 1).get("id").asLong();
        JsonNode r = body(postJson(P + "/" + id + "/publish", t,
                publishReq(minuteFromNow(60), Map.of("BASIC", List.of(1L)), true)).andExpect(status().isOk())).get("data");
        assertThat(r.get("newlyAssigned").asInt()).isEqualTo(1);
        assertThat(r.get("skippedLayers").toString()).contains("PLUS", "CHALLENGE");
        Map<String, Object> paper = jdbc.queryForMap("SELECT status, layer, student_total, deadline FROM paper WHERE id = ?", id);
        assertThat(paper.get("status")).isEqualTo(1);
        assertThat(paper.get("layer")).isEqualTo("BASIC");
        assertThat(paper.get("student_total")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM notification WHERE type = 'HOMEWORK' AND biz_id = ? AND receiver_id = 1", Integer.class, id))
                .isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM notification WHERE type = 'HOMEWORK' AND biz_id = ? AND receiver_id = 3", Integer.class, id))
                .isEqualTo(1);

        // 重复发布同一份作业给同一学生：幂等（E4）
        JsonNode again = body(postJson(P + "/" + id + "/publish", t,
                publishReq(minuteFromNow(90), Map.of("BASIC", List.of(1L)), true)).andExpect(status().isOk())).get("data");
        assertThat(again.get("newlyAssigned").asInt()).isZero();
        assertThat(again.get("alreadyAssigned").asInt()).isEqualTo(1);
        assertThat(again.get("message").asText()).contains("不会重复发送");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM paper_student WHERE paper_id = ?", Integer.class, id)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM notification WHERE type = 'HOMEWORK' AND biz_id = ?", Integer.class, id))
                .isEqualTo(2);
        // 已发布的试卷不可改
        String version = body(getWith(P + "/" + id, t)).at("/data/version").asText();
        postJson(P + "/" + id + "/questions/15/replace", t, Map.of("version", version)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PAPER_LOCKED"));
    }

    @Test
    void studentDoesHomeworkOnceAndSeesResult() throws Exception {
        long id = publishToStudent1(teacherToken());
        String s = studentToken();
        JsonNode list = body(getWith(S, s)).get("data");
        assertThat(list.get(0).get("paperId").asLong()).isEqualTo(id);
        assertThat(list.get(0).get("status").asText()).isEqualTo("TODO");
        assertThat(list.get(0).get("className").asText()).isEqualTo("八年级 3 班");
        JsonNode view = body(getWith(S + "/" + id, s)).get("data");
        assertThat(view.get("questions")).hasSize(2);
        assertThat(view.at("/questions/0/answer").isMissingNode()).isTrue();

        JsonNode result = body(postJson(S + "/" + id + "/submit", s,
                Map.of("batchNo", "hw-1", "answers", List.of(answer(15, "A"), answer(16, "A")))).andExpect(status().isOk())).get("data");
        assertThat(result.get("score").asInt()).isEqualTo(50);
        assertThat(result.get("totalScore").asInt()).isEqualTo(100);
        Map<String, Object> ps = jdbc.queryForMap("SELECT submit_status, score FROM paper_student WHERE paper_id = ? AND student_id = 1", id);
        assertThat(ps.get("submit_status")).isEqualTo(2); // 全是客观题，自动判完即已批阅
        assertThat(ps.get("score")).isEqualTo(50);
        assertThat(jdbc.queryForObject("SELECT submit_count FROM paper WHERE id = ?", Integer.class, id)).isEqualTo(1);
        // 答错的题进错题本（来源 EXAM）
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM wrong_question WHERE student_id = 1 AND question_id = 16 AND source = 'EXAM'",
                Integer.class)).isEqualTo(1);

        // 只能提交一次：重复提交返回首次结果
        JsonNode dup = body(postJson(S + "/" + id + "/submit", s,
                Map.of("batchNo", "hw-2", "answers", List.of(answer(15, "A"), answer(16, "D"))))).get("data");
        assertThat(dup.get("duplicate").asBoolean()).isTrue();
        assertThat(dup.get("score").asInt()).isEqualTo(50);
        getWith(S, s).andExpect(jsonPath("$.data[?(@.paperId == " + id + ")].status").value("GRADED"));
    }

    @Test
    void questionImageIsAvailableInPaperHomeworkAndPracticeViews() throws Exception {
        jdbc.update("UPDATE question SET image_url = ? WHERE id = 8",
                "question/1/202612/0123456789abcdef0123456789abcdef.png");
        String figureUrl = "/api/question-images/8";
        String teacher = teacherToken();
        String student = studentToken();
        JsonNode paper = body(postJson(P + "/generate", teacher, Map.of("clazzId", 1, "kpIds", List.of(8),
                "count", 1, "difficulty", Map.of(3, 100))).andExpect(status().isOk())).get("data");
        long homeworkId = paper.get("id").asLong();
        assertThat(paper.at("/questions/0/questionId").asLong()).isEqualTo(8);
        assertThat(paper.at("/questions/0/imageUrl").asText()).isEqualTo(figureUrl);

        postJson(P + "/" + homeworkId + "/publish", teacher, publishReq(minuteFromNow(60), Map.of("BASIC", List.of(1L)), true))
                .andExpect(status().isOk());
        getWith(S + "/" + homeworkId, student).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.questions[0].imageUrl").value(figureUrl))
                .andExpect(jsonPath("$.data.questions[0].answer").doesNotExist());
        postJson(S + "/" + homeworkId + "/submit", student, Map.of("batchNo", "homework-figure", "answers", List.of(answer(8, "B"))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.items[0].imageUrl").value(figureUrl));
        postJson(P + "/" + homeworkId + "/withdraw?confirm=true", teacher, Map.of()).andExpect(status().isOk());
        getWith(S + "/" + homeworkId, student).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.result.items[0].imageUrl").value(figureUrl));

        String practicePath = "/api/student/practice";
        JsonNode practice = body(postJson(practicePath, student, Map.of("subjectId", 1, "kpId", 8, "count", 4))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.questions[?(@.questionId == 8)].imageUrl").value(figureUrl))).get("data");
        postJson(practicePath + "/" + practice.get("paperId").asLong() + "/submit", student,
                Map.of("batchNo", "practice-figure", "answers", List.of(answer(8, "B"))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.items[?(@.questionId == 8)].imageUrl").value(figureUrl));
    }

    @Test
    void onlyAssignedStudentsSeeHomeworkAndDraftsAreHidden() throws Exception {
        String t = teacherToken();
        long draftId = draft(t, 1).get("id").asLong();
        getWith(S + "/" + draftId, studentToken()).andExpect(status().isForbidden());
        long id = publishToStudent1(t);
        String other = registerUser("13511110007", "STUDENT");
        getWith(S + "/" + id, other).andExpect(status().isForbidden());
        postJson(S + "/" + id + "/submit", other, Map.of("batchNo", "x", "answers", List.of())).andExpect(status().isForbidden());
        assertThat(body(getWith(S, other)).get("data")).isEmpty();
    }

    @Test
    void cannotSubmitAfterDeadline() throws Exception {
        long id = publishToStudent1(teacherToken());
        jdbc.update("UPDATE paper SET deadline = DATE_SUB(NOW(), INTERVAL 1 MINUTE) WHERE id = ?", id);
        String s = studentToken();
        getWith(S, s).andExpect(jsonPath("$.data[?(@.paperId == " + id + ")].status").value("OVERDUE"));
        postJson(S + "/" + id + "/submit", s, Map.of("batchNo", "late", "answers", List.of(answer(15, "A"))))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("DEADLINE_PASSED"));
    }

    @Test
    void withdrawKeepsSubmissionsAndAllowsRepublish() throws Exception {
        String t = teacherToken();
        long id = publishToStudent1(t);
        String s = studentToken();
        postJson(S + "/" + id + "/submit", s, Map.of("batchNo", "w1", "answers", List.of(answer(15, "A"), answer(16, "D"))));

        postJson(P + "/" + id + "/withdraw", t, Map.of()).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONFIRM_REQUIRED"));
        postJson(P + "/" + id + "/withdraw?confirm=true", t, Map.of()).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT status FROM paper WHERE id = ?", Integer.class, id)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM answer_record WHERE paper_id = ?", Integer.class, id)).isEqualTo(2);
        getWith(S, s).andExpect(jsonPath("$.data[?(@.paperId == " + id + ")].statusText").value("已批改（作业已撤回）"));
        postJson(P + "/" + id + "/withdraw?confirm=true", t, Map.of()).andExpect(status().isConflict());

        // 撤回后新加入班级的学生拿不到题；未提交的学生也不能再提交
        String newcomer = registerUser("13511110008", "STUDENT");
        long newcomerId = jdbc.queryForObject("SELECT id FROM `user` WHERE phone = '13511110008'", Long.class);
        jdbc.update("INSERT INTO class_member (clazz_id, student_id, join_status) VALUES (1, ?, 1)", newcomerId);
        jdbc.update("INSERT INTO paper_student (paper_id, student_id, layer, submit_status) VALUES (?, ?, 'BASIC', 0)", id, newcomerId);
        postJson(S + "/" + id + "/submit", newcomer, Map.of("batchNo", "w2", "answers", List.of(answer(15, "A"))))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ASSIGNMENT_WITHDRAWN"));
        getWith(S + "/" + id, newcomer).andExpect(jsonPath("$.data.questions.length()").value(0));

        // 撤回重发：同一份卷再次发布，已布置过的学生不重复
        JsonNode r = body(postJson(P + "/" + id + "/publish", t,
                publishReq(minuteFromNow(120), Map.of("BASIC", List.of(1L, newcomerId)), true)).andExpect(status().isOk())).get("data");
        assertThat(r.get("newlyAssigned").asInt()).isZero();
        assertThat(jdbc.queryForObject("SELECT status FROM paper WHERE id = ?", Integer.class, id)).isEqualTo(1);
        postJson(S + "/" + id + "/submit", newcomer, Map.of("batchNo", "w3", "answers", List.of(answer(15, "A"))))
                .andExpect(status().isOk());
    }

    @Test
    void subjectiveAnswersWaitForTeacherGrading() throws Exception {
        String t = teacherToken();
        // 先组卷再插入主观题：否则主观题会参与随机抽题，可能已经在卷里
        JsonNode d = draft(t, 1);
        jdbc.update("""
                INSERT INTO question (id, subject_id, kp_id, chapter, type, difficulty, stem, answer, source)
                VALUES (100, 1, 6, '全等三角形', 'SUBJECTIVE', 3, '写出 SAS 判定的完整证明步骤。', '参考答案：两边及其夹角对应相等……', 'PUBLIC')
                """);
        jdbc.update("INSERT INTO question_kp (question_id, kp_id, is_primary) VALUES (100, 6, 1)");
        long id = d.get("id").asLong();
        postJson(P + "/" + id + "/questions", t, Map.of("questionId", 100, "version", d.get("version").asText())).andExpect(status().isOk());
        postJson(P + "/" + id + "/publish", t, publishReq(minuteFromNow(60), Map.of("BASIC", List.of(1L)), true)).andExpect(status().isOk());
        int full = jdbc.queryForObject("SELECT score FROM paper_question WHERE paper_id = ? AND question_id = 100", Integer.class, id);

        String s = studentToken();
        JsonNode result = body(postJson(S + "/" + id + "/submit", s, Map.of("batchNo", "subj",
                "answers", List.of(answer(15, "A"), answer(16, "D"), answer(100, "我的证明……")))).andExpect(status().isOk())).get("data");
        JsonNode subj = null;
        for (JsonNode i : result.get("items")) if (i.get("questionId").asLong() == 100) subj = i;
        assertThat(subj.get("verdict").asText()).isEqualTo("PENDING");
        assertThat(subj.get("score").isNull()).isTrue();
        assertThat(subj.get("correctAnswer").asText()).startsWith("参考答案"); // 显示参考答案
        assertThat(result.get("pendingCount").asInt()).isEqualTo(1);
        Map<String, Object> rec = jdbc.queryForMap("SELECT id, grade_status, is_correct, score FROM answer_record WHERE paper_id = ? AND question_id = 100", id);
        assertThat(rec.get("grade_status")).isEqualTo(1);
        assertThat(rec.get("is_correct")).isNull();
        assertThat(rec.get("score")).isNull();
        assertThat(jdbc.queryForObject("SELECT submit_status FROM paper_student WHERE paper_id = ? AND student_id = 1", Integer.class, id)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM wrong_question WHERE question_id = 100", Integer.class)).isZero();

        JsonNode queue = body(getWith(P + "/" + id + "/grading", t)).get("data");
        assertThat(queue).hasSize(1);
        assertThat(queue.get(0).get("gradeStatus").asInt()).isEqualTo(1);
        long answerId = queue.get(0).get("answerId").asLong();
        postJson("/api/teacher/answers/" + answerId + "/grade", t, Map.of("score", full + 1)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("得分需在 0~" + full + " 分之间"));
        postJson("/api/teacher/answers/" + answerId + "/grade", t, Map.of("score", -1)).andExpect(status().isBadRequest());
        postJson("/api/teacher/answers/" + answerId + "/grade", t, Map.of("score", 20)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.gradeStatus").value(2)).andExpect(jsonPath("$.data.score").value(20));

        Map<String, Object> graded = jdbc.queryForMap("SELECT grade_status, is_correct, score, graded_at, grader_id FROM answer_record WHERE id = ?", answerId);
        assertThat(graded.get("grade_status")).isEqualTo(2);
        assertThat(graded.get("score")).isEqualTo(20);
        assertThat(graded.get("graded_at")).isNotNull();
        assertThat(((Number) graded.get("grader_id")).longValue()).isEqualTo(2);
        assertThat(graded.get("is_correct")).isNull(); // 批阅只写分数，不判对错
        Map<String, Object> ps = jdbc.queryForMap("SELECT submit_status, score FROM paper_student WHERE paper_id = ? AND student_id = 1", id);
        assertThat(ps.get("submit_status")).isEqualTo(2);
        int objective = jdbc.queryForObject("SELECT SUM(score) FROM answer_record WHERE paper_id = ? AND question_id <> 100", Integer.class, id);
        assertThat(ps.get("score")).isEqualTo(objective + 20);
        JsonNode mine = body(getWith(S + "/" + id, s)).get("data");
        assertThat(mine.at("/assignment/status").asText()).isEqualTo("GRADED");
        for (JsonNode i : mine.at("/result/items")) if (i.get("questionId").asLong() == 100) assertThat(i.get("verdict").asText()).isEqualTo("GRADED");

        // 客观题不需要批阅；别的教师不能批阅
        long objectiveAnswer = jdbc.queryForObject("SELECT id FROM answer_record WHERE paper_id = ? AND question_id = 15", Long.class, id);
        postJson("/api/teacher/answers/" + objectiveAnswer + "/grade", t, Map.of("score", 1)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("客观题已自动判分，无需批阅"));
        String other = registerUser("13511110009", "TEACHER");
        postJson("/api/teacher/answers/" + answerId + "/grade", other, Map.of("score", 0)).andExpect(status().isForbidden());
    }

    @Test
    void submissionsAndReviewList() throws Exception {
        String t = teacherToken();
        long id = publishToStudent1(t);
        JsonNode before = body(getWith(P + "/" + id + "/submissions", t)).get("data");
        assertThat(before.get("assigned").asInt()).isEqualTo(1);
        assertThat(before.get("notSubmitted").asInt()).isEqualTo(1);
        postJson(S + "/" + id + "/submit", studentToken(), Map.of("batchNo", "r1", "answers", List.of(answer(15, "A"), answer(16, "B"))));
        JsonNode after = body(getWith(P + "/" + id + "/submissions", t)).get("data");
        assertThat(after.get("submitted").asInt()).isEqualTo(1);
        assertThat(after.get("graded").asInt()).isEqualTo(1);
        assertThat(after.at("/items/0/submitStatusText").asText()).isEqualTo("已批阅");

        JsonNode review = body(getWith(P + "/" + id + "/review", t)).get("data");
        assertThat(review.get("submitted").asInt()).isEqualTo(1);
        JsonNode first = review.at("/items/0"); // 正确率最低的排最前
        assertThat(first.get("questionId").asLong()).isEqualTo(16);
        assertThat(first.get("correctRate").decimalValue()).isEqualByComparingTo("0");
        assertThat(first.at("/commonWrongAnswers/0/answer").asText()).isEqualTo("B");
        assertThat(review.at("/items/1/correctRate").decimalValue()).isEqualByComparingTo("100");
    }

    @Test
    void layerSuggestionUsesAccuracy() throws Exception {
        String t = teacherToken();
        long id = draft(t, 1).get("id").asLong();
        JsonNode s = body(getWith(P + "/" + id + "/layer-suggestion", t)).get("data");
        // 学生 1 seed 作答 4 题对 2 题 = 50% → 基础
        assertThat(s.at("/layers/BASIC/0/studentId").asLong()).isEqualTo(1);
        assertThat(s.at("/layers/BASIC/0/correctRate").decimalValue()).isEqualByComparingTo("50");
        assertThat(s.at("/layers/PLUS")).isEmpty();
        postJson(P + "/" + id + "/publish", t, Map.of("deadline", minuteFromNow(60) + ":00",
                "layers", Map.of("BASIC", List.of(1L)), "autoLayered", true, "confirmEmptyLayers", true)).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT assign_type FROM paper_student WHERE paper_id = ?", String.class, id)).isEqualTo("AUTO");
    }
}
