package com.studyplan.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import com.fasterxml.jackson.databind.JsonNode;
import com.studyplan.service.AnalysisService;
import com.studyplan.service.ReportService;
import com.studyplan.support.ApiTestBase;

class ReviewRegressionApiTest extends ApiTestBase {
    @Autowired AnalysisService analysis;
    @Autowired ReportService reports;
    @Autowired com.studyplan.service.AnswerSheetService sheets;
    @Autowired com.studyplan.mapper.PaperMapper paperMapper;

    private void answer(String batch, LocalDateTime at, boolean correct) {
        jdbc.update("INSERT INTO answer_record (student_id,question_id,answer,is_correct,score,grade_status,batch_no,submit_at) "
                + "VALUES (1,2,'A',?,?,0,?,?)", correct ? 1 : 0, correct ? 10 : 0, batch, Timestamp.valueOf(at));
    }

    @Test
    void answerTimesNearMidnightDoNotRoundIntoTheNextWeek() {
        LocalDateTime end = analysis.lastWeek().to();
        LocalDateTime submitted = end.minusNanos(100_000_000);
        sheets.gradeAndSave(1L, sheets.load(paperMapper.selectById(1L)), java.util.List.of(),
                "review-midnight", submitted);
        var stored = jdbc.queryForObject("SELECT MAX(submit_at) FROM answer_record WHERE batch_no='review-midnight'",
                java.sql.Timestamp.class).toLocalDateTime();
        assertThat(stored).isEqualTo(submitted.withNano(0));
        assertThat(stored).isBefore(end);
    }

    @Test
    void oldQuestionWrongAgainThisWeekIsNotANewWrongQuestion() {
        jdbc.update("UPDATE wrong_question SET first_at=DATE_SUB(NOW(), INTERVAL 40 DAY)");
        jdbc.update("UPDATE answer_record SET submit_at=DATE_SUB(NOW(), INTERVAL 40 DAY)");
        answer("review-current", LocalDateTime.now().minusSeconds(1), false);
        var report = analysis.analyze(1L, AnalysisService.Period.WEEK, 20);
        assertThat(report.wrongTotal()).isZero();
        assertThat(report.errorTotal()).isEqualTo(1);
        assertThat(report.answeredTotal()).isEqualTo(1);
        assertThat(report.knowledgePoints()).anySatisfy(k -> {
            assertThat(k.kpId()).isEqualTo(2L);
            assertThat(k.errorCount()).isEqualTo(1);
            assertThat(k.decayedErrors()).isGreaterThan(new java.math.BigDecimal("0.99"));
        });
    }

    @Test
    void weeklyWindowIncludesStartAndExcludesEndAndDoesNotUseFutureAnswers() {
        jdbc.update("DELETE FROM answer_record");
        jdbc.update("UPDATE wrong_question SET first_at='2020-01-01 00:00:00', repeat_count=0");
        var range = analysis.lastWeek();
        answer("review-before", range.from().minusSeconds(1), false);
        answer("review-start", range.from(), false);
        answer("review-end", range.to(), false);
        var report = analysis.analyze(1L, range, 20);
        assertThat(report.errorTotal()).isEqualTo(1);
        assertThat(report.answeredTotal()).isEqualTo(1);
        assertThat(report.wrongTotal()).isZero();
        assertThat(report.knowledgePoints().get(0).decayedErrors()).isBetween(
                new java.math.BigDecimal("0.70"), new java.math.BigDecimal("0.71"));
    }

    @Test
    void threeLatestCorrectAnswersClearHistoricalWeakness() {
        LocalDateTime now = LocalDateTime.now();
        jdbc.update("UPDATE answer_record SET submit_at=DATE_SUB(NOW(), INTERVAL 1 DAY)");
        answer("review-correct-1", now.minusSeconds(3), true);
        answer("review-correct-2", now.minusSeconds(2), true);
        answer("review-correct-3", now.minusSeconds(1), true);
        var kp = analysis.analyze(1L, AnalysisService.Period.ALL, 20).knowledgePoints().stream()
                .filter(k -> k.kpId() == 2L).findFirst().orElseThrow();
        assertThat(kp.errorCount()).isEqualTo(3);
        assertThat(kp.weak()).isFalse();
        assertThat(kp.mastery()).isGreaterThanOrEqualTo(new java.math.BigDecimal("0.8"));
    }

    @Test
    void weeklyReportAndNotificationAreIdempotentAndHaveAnExplicitWindow() {
        assertThat(reports.generateWeeklyForAll()).isEqualTo(1);
        int count = jdbc.queryForObject("SELECT COUNT(*) FROM notification WHERE type='WEEKLY'", Integer.class);
        assertThat(reports.generateWeeklyForAll()).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM notification WHERE type='WEEKLY'", Integer.class)).isEqualTo(count);
        var saved = jdbc.queryForMap("SELECT period_start,period_end,scheduled_key FROM report WHERE scheduled_key IS NOT NULL");
        assertThat(saved.get("period_start")).isNotNull();
        assertThat(saved.get("period_end")).isNotNull();
        assertThat(saved.get("scheduled_key")).isEqualTo(analysis.lastWeek().from().toLocalDate().toString());
    }

    @Test
    void hiddenParentGetsNoWeeklySummaryButStudentStillGetsReport() {
        jdbc.update("UPDATE family_binding SET visibility_scope=NULL WHERE parent_id=3");
        jdbc.update("UPDATE user_visibility SET scope_json='{\"report\":false}' WHERE student_id=1 AND parent_id IS NULL");
        int before = jdbc.queryForObject("SELECT COUNT(*) FROM notification WHERE type='WEEKLY'", Integer.class);
        assertThat(reports.generateWeeklyForAll()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM notification WHERE type='WEEKLY'", Integer.class)).isEqualTo(before);
    }

    @Test
    void adjustmentRequestTeacherReplyAndDuplicateProtection() throws Exception {
        String student = studentToken();
        JsonNode request = body(postJson("/api/student/plans/1/adjust-request", student,
                Map.of("content", "每天题量太多，请给建议"))).get("data");
        String path = "/api/teacher/classes/1/students/1/plan/1/adjust-reply";
        getWith("/api/teacher/classes/1/students/1/plan", teacherToken())
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.adjustRequest").value("每天题量太多，请给建议"))
                .andExpect(jsonPath("$.data.tasks").doesNotExist());
        var reply = Map.of("content", "建议先降低每日时长再重新生成", "requestedAt", request.get("adjustRequestedAt").asText());
        postJson(path, parentToken(), reply).andExpect(status().isForbidden());
        postJson(path, teacherToken(), reply).andExpect(status().isOk());
        postJson(path, teacherToken(), reply).andExpect(status().isConflict());
        getWith("/api/student/plans/current", student).andExpect(jsonPath("$.data.adjustReply").value("建议先降低每日时长再重新生成"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM notification WHERE receiver_id=1 AND sub_type='PLAN_ADJUST'", Integer.class))
                .isEqualTo(1);
    }

    @Test
    void studentsCanChooseTheirSecondCommunityButCannotEnterAnotherClass() throws Exception {
        jdbc.update("INSERT INTO clazz (name,teacher_id,invite_code) VALUES ('第二班',2,'ZZ1122')");
        Long clazz = jdbc.queryForObject("SELECT id FROM clazz WHERE invite_code='ZZ1122'", Long.class);
        String student = studentToken();
        getWith("/api/student/community?clazzId=" + clazz, student).andExpect(status().isForbidden());
        jdbc.update("INSERT INTO class_member (clazz_id,student_id,join_status) VALUES (?,1,1)", clazz);
        postJson("/api/student/community/posts?clazzId=" + clazz, student, Map.of("content", "第二班的讨论"))
                .andExpect(status().isOk());
        getWith("/api/student/community/posts?clazzId=" + clazz, student)
                .andExpect(jsonPath("$.data.total").value(1));
        getWith("/api/student/community/posts?clazzId=1", student)
                .andExpect(jsonPath("$.data.total").value(0));
    }

    @Test
    void adminPasswordResetInvalidatesOldTokenAndOnlyAcceptsStrongPasswords() throws Exception {
        String student = studentToken();
        String admin = login("13600000004", DEMO_PASSWORD);
        String path = "/api/admin/users/1/reset-password";
        postJson(path, student, Map.of("password", "Newpass123")).andExpect(status().isForbidden());
        postJson(path, admin, Map.of("password", "123")).andExpect(status().isBadRequest());
        postJson(path, admin, Map.of("password", "Newpass123")).andExpect(status().isOk());
        getWith("/api/student/plans/current", student).andExpect(status().isUnauthorized());
        assertThat(login(STUDENT_PHONE, "Newpass123")).isNotBlank();
        postJson("/api/admin/users/4/reset-password", admin, Map.of("password", "Newpass123"))
                .andExpect(status().isConflict());
    }

    @Test
    void publicQuestionImportIsValidatedAuditedAndAvailable() throws Exception {
        String admin = login("13600000004", DEMO_PASSWORD);
        var input = Map.of("kpId", 2, "type", "FILL", "difficulty", 2,
                "stem", "回归测试公共题：判别式的符号是什么？", "answer", "Δ");
        postJson("/api/admin/public-questions", teacherToken(), input).andExpect(status().isForbidden());
        JsonNode created = body(postJson("/api/admin/public-questions", admin, input).andExpect(status().isOk())).get("data");
        assertThat(created.get("source").asText()).isEqualTo("PUBLIC");
        assertThat(created.get("auditStatus").asInt()).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT status FROM question_audit WHERE question_id=?", String.class,
                created.get("id").asLong())).isEqualTo("APPROVED");
        postJson("/api/admin/public-questions", admin, input).andExpect(status().isConflict());
    }

    @Test
    void adminCanMaintainSchoolButCannotBeCalledByTeachers() throws Exception {
        var input = Map.of("name", "八年级新班名", "grade", "八年级", "school", "示例中学");
        putJson("/api/admin/classes/1", teacherToken(), input).andExpect(status().isForbidden());
        String admin = login("13600000004", DEMO_PASSWORD);
        putJson("/api/admin/classes/1", admin, input).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.school").value("示例中学"));
        getWith("/api/admin/classes?keyword=示例中学", admin).andExpect(jsonPath("$.data.total").value(1));
        assertThat(jdbc.queryForObject("SELECT teacher_id FROM clazz WHERE id=1", Long.class)).isEqualTo(2L);
    }
}
