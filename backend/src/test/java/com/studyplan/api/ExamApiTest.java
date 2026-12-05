package com.studyplan.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.studyplan.support.ApiTestBase;

/** UC-T-16 考试成绩：建考试、批量录分、统计排名与预警 */
class ExamApiTest extends ApiTestBase {

    private String base(long clazzId) {
        return "/api/teacher/classes/" + clazzId + "/exams";
    }

    private long newClass(String teacher, String name) throws Exception {
        return body(postJson("/api/teacher/classes", teacher, Map.of("name", name))).at("/data/id").asLong();
    }

    private JsonNode createExam(String teacher, long clazzId, String name, int fullScore) throws Exception {
        return body(postJson(base(clazzId), teacher,
                Map.of("name", name, "examDate", "2026-11-10", "fullScore", fullScore, "subjectId", 1)));
    }

    /** 把学生加进班级（走邀请码加入的正式流程太长，这里直接用 SQL 造一条已通过成员） */
    private void joinClass(long clazzId, long studentId) {
        jdbc.update("INSERT INTO class_member (clazz_id, student_id, join_status, joined_at) VALUES (?, ?, 1, NOW()) "
                + "ON DUPLICATE KEY UPDATE join_status = 1", clazzId, studentId);
    }

    private long studentIdByPhone(String phone) {
        return jdbc.queryForObject("SELECT id FROM user WHERE phone = ?", Long.class, phone);
    }

    @Test
    void teacherRecordsScoresAndGetsStats() throws Exception {
        String t = teacherToken();
        long clazzId = newClass(t, "成绩班A");
        long studentId = studentIdByPhone(STUDENT_PHONE);
        joinClass(clazzId, studentId);

        JsonNode exam = createExam(t, clazzId, "期中考试", 100);
        long examId = exam.at("/data/id").asLong();
        assertThat(exam.at("/data/name").asText()).isEqualTo("期中考试");
        assertThat(exam.at("/data/fullScore").asInt()).isEqualTo(100);

        putJson(base(clazzId) + "/" + examId + "/scores", t,
                Map.of("scores", List.of(Map.of("studentId", studentId, "score", 85))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.rows[0].score").value(85.0));

        getWith(base(clazzId) + "/" + examId + "/stats", t)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.entered").value(1))
                .andExpect(jsonPath("$.data.avg").value(85.0))
                .andExpect(jsonPath("$.data.passRate").value(100.0))
                .andExpect(jsonPath("$.data.ranking[0].rank").value(1))
                .andExpect(jsonPath("$.data.ranking[0].percent").value(85.0));
    }

    @Test
    void failingScoreIsFlagged() throws Exception {
        String t = teacherToken();
        long clazzId = newClass(t, "成绩班B");
        long studentId = studentIdByPhone(STUDENT_PHONE);
        joinClass(clazzId, studentId);
        long examId = createExam(t, clazzId, "月考", 100).at("/data/id").asLong();

        putJson(base(clazzId) + "/" + examId + "/scores", t,
                Map.of("scores", List.of(Map.of("studentId", studentId, "score", 45)))).andExpect(status().isOk());

        getWith(base(clazzId) + "/" + examId + "/stats", t)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.ranking[0].warning").value("不及格"))
                .andExpect(jsonPath("$.data.warningCount").value(1));
    }

    @Test
    void scoreOutOfRangeIsRejected() throws Exception {
        String t = teacherToken();
        long clazzId = newClass(t, "成绩班C");
        long studentId = studentIdByPhone(STUDENT_PHONE);
        joinClass(clazzId, studentId);
        long examId = createExam(t, clazzId, "周测", 100).at("/data/id").asLong();

        putJson(base(clazzId) + "/" + examId + "/scores", t,
                Map.of("scores", List.of(Map.of("studentId", studentId, "score", 120))))
                .andExpect(status().isBadRequest());
    }

    @Test
    void sameNameExamInOneClassIsRejected() throws Exception {
        String t = teacherToken();
        long clazzId = newClass(t, "成绩班D");
        createExam(t, clazzId, "期末", 100);
        postJson(base(clazzId), t,
                Map.of("name", "期末", "examDate", "2026-11-11", "fullScore", 100, "subjectId", 1))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EXAM_DUPLICATED"));
    }

    @Test
    void studentCannotRecordScores() throws Exception {
        String t = teacherToken();
        long clazzId = newClass(t, "成绩班E");
        long examId = createExam(t, clazzId, "期中", 100).at("/data/id").asLong();
        getWith(base(clazzId) + "/" + examId + "/stats", studentToken()).andExpect(status().isForbidden());
    }

    @Test
    void teacherOfAnotherClassCannotSeeIt() throws Exception {
        String t = teacherToken();
        long clazzId = newClass(t, "成绩班F");
        long examId = createExam(t, clazzId, "期中", 100).at("/data/id").asLong();
        // 管理员账号不是这个班的老师，访问应被拒
        String other = body(postJson("/api/auth/login", null,
                Map.of("account", "13600000004", "password", DEMO_PASSWORD))).at("/data/token").asText();
        assertThat(other).isNotBlank();
        mvc.perform(com.studyplan.support.ApiTestBase.auth(
                        org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                                .get(base(clazzId) + "/" + examId + "/stats"), other))
                .andExpect(status().isForbidden());
    }
}
