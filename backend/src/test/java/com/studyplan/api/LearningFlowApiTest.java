package com.studyplan.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import java.util.Map;
import org.junit.jupiter.api.Test;
import com.studyplan.support.ApiTestBase;

/** 练习判分闭环、复习内容隔离以及历史通知定位回归。 */
class LearningFlowApiTest extends ApiTestBase {
    @Test
    void practiceExcludesSubjectiveQuestionsAndNeverWaitsForTeacher() throws Exception {
        String token = studentToken();
        var paper = body(postJson("/api/student/practice", token,
                Map.of("subjectId", 1, "count", 50, "allowFewer", true)).andExpect(status().isOk())).get("data");
        for (var q : paper.get("questions")) assertThat(q.get("type").asText()).isNotEqualTo("SUBJECTIVE");
        postJson("/api/student/practice/" + paper.get("paperId").asLong() + "/submit", token,
                Map.of("batchNo", "objective-only", "answers", java.util.List.of()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.pendingCount").value(0));
    }

    @Test
    void subjectiveOnlyPoolIsNotOfferedAsPractice() throws Exception {
        jdbc.update("UPDATE question SET type='SUBJECTIVE' WHERE subject_id=1");
        postJson("/api/student/practice", studentToken(), Map.of("subjectId", 1, "count", 1))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("NO_QUESTIONS"));
    }

    @Test
    void reviewCardContainsOnlyOwnConfirmedActiveExamples() throws Exception {
        jdbc.update("UPDATE plan_task SET task_type='REVIEW',kp_id=2,question_cnt=0 WHERE id=1");
        jdbc.update("UPDATE wrong_question SET deleted_at=NOW() WHERE id=2");
        String student = studentToken();
        var card = body(getWith("/api/student/plan-tasks/1/review", student).andExpect(status().isOk())).get("data");
        assertThat(card.get("kpId").asLong()).isEqualTo(2);
        assertThat(card.get("examples").size()).isEqualTo(1);
        assertThat(card.at("/examples/0/id").asLong()).isEqualTo(1);
        assertThat(card.at("/examples/0/correctAnswer").asText()).isNotBlank();
        String other = registerUser("13512345555", "STUDENT");
        getWith("/api/student/plan-tasks/1/review", other).andExpect(status().isForbidden());
        getWith("/api/student/plan-tasks/1/review", parentToken()).andExpect(status().isForbidden());
        jdbc.update("UPDATE study_plan SET status=2 WHERE id=1");
        getWith("/api/student/plan-tasks/1/review", student).andExpect(status().isOk());
    }

    @Test
    void adjustmentNotificationResolvesOriginalPlanAndRevokedTeacherIsDenied() throws Exception {
        String student = studentToken();
        String teacher = teacherToken();
        String target = "/api/teacher/plan-adjustments/1/target";
        getWith(target, teacher).andExpect(status().isForbidden());
        postJson("/api/student/plans/1/adjust-request", student, Map.of("content", "请减少题量"))
                .andExpect(status().isOk());
        getWith(target, teacher).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.clazzId").value(1))
                .andExpect(jsonPath("$.data.studentId").value(1))
                .andExpect(jsonPath("$.data.planId").value(1));
        jdbc.update("UPDATE study_plan SET status=0 WHERE id=1");
        getWith("/api/teacher/classes/1/students/1/plan?planId=1", teacher)
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value(0))
                .andExpect(jsonPath("$.data.adjustRequest").value("请减少题量"))
                .andExpect(jsonPath("$.data.tasks").doesNotExist());
        getWith(target, parentToken()).andExpect(status().isForbidden());
        jdbc.update("DELETE FROM class_member WHERE student_id=1");
        getWith(target, teacher).andExpect(status().isForbidden());
    }

    @Test
    void completedPlanRemainsInHistoryAndCannotBeCheckedInAgain() throws Exception {
        String student = studentToken();
        jdbc.update("UPDATE study_plan SET status=2 WHERE id=1");
        getWith("/api/student/plans/current", student).andExpect(jsonPath("$.data").doesNotExist());
        getWith("/api/student/plans", student).andExpect(jsonPath("$.data[0].id").value(1));
        getWith("/api/student/plans/1", student).andExpect(jsonPath("$.data.status").value(2));
        postJson("/api/student/plan-tasks/1/checkin", student, Map.of("doneCnt", 0))
                .andExpect(status().isConflict());
    }
}
