package com.studyplan.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.studyplan.support.ApiTestBase;

/**
 * 家长查看孩子学情（UC-P-04/05/06）与安全测试：
 *   S2 家长调用"修改学习计划"接口 → 403（决策 D1）
 *   S4 家长访问未绑定学生的学情 → 403
 * seed.sql：家长 3 已绑定学生 1，绑定上的可见范围 {"wrong","report","plan" 开放, "qa" 关闭}。
 */
class ParentChildApiTest extends ApiTestBase {

    private static final String CHILD = "/api/parent/children/1";

    @Test
    void parentReadsBoundChildData() throws Exception {
        String token = parentToken();
        getWith(CHILD + "/plan", token).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(1))
                .andExpect(jsonPath("$.data.totalTasks").value(3))
                .andExpect(jsonPath("$.data.questionDone").value(3));
        getWith(CHILD + "/weakness?period=ALL", token).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.weakPoints[0].kpName").value("根的判别式"));
        getWith(CHILD + "/reports", token).andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].type").value("PERSONAL"));
        getWith(CHILD + "/wrong-questions", token).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(3));
    }

    @Test
    void teacherWritesAndEditsAWeeklyCommentAndOnlyAuthorizedParentsCanPrintIt() throws Exception {
        String teacher = teacherToken();
        String parent = parentToken();
        String path = "/api/teacher/classes/1/students/1/weekly-comments";
        jdbc.update("UPDATE report SET teacher_comment = NULL, teacher_comment_author_id = NULL WHERE id = 1");

        getWith(path, teacher).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].editable").value(true))
                .andExpect(jsonPath("$.data[0].weakSnapshot").doesNotExist());
        putJson(path + "/1", teacher, Map.of("content", "  注意验算。  ")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.teacherComment").value("注意验算。"));
        putJson(path + "/1", teacher, Map.of("content", "巩固根的判别式。")).andExpect(status().isOk());
        getWith(CHILD + "/reports/1", parent).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.teacherComment").value("巩固根的判别式。"));
        getWith(CHILD + "/reports/2", parent).andExpect(status().isForbidden());
        putJson(path + "/2", teacher, Map.of("content", "班级报告")).andExpect(status().isForbidden());
        putJson(path + "/1", parent, Map.of("content", "家长写评语")).andExpect(status().isForbidden());
        putJson(path + "/1", teacher, Map.of("content", "字".repeat(513))).andExpect(status().isBadRequest());
        String otherTeacher = registerUser("13644440005", "TEACHER");
        getWith(path, otherTeacher).andExpect(status().isForbidden());
        putJson(path + "/1", otherTeacher, Map.of("content", "外班老师评语")).andExpect(status().isForbidden());

        jdbc.update("UPDATE report SET teacher_comment_author_id = NULL WHERE id = 1");
        putJson(path + "/1", teacher, Map.of("content", "覆盖历史评语")).andExpect(status().isConflict());
        jdbc.update("UPDATE family_binding SET visibility_scope = '{\"report\":false}' WHERE parent_id = 3");
        getWith(CHILD + "/reports/1", parent).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("SCOPE_HIDDEN"));
    }

    @Test
    void parentCannotModifyThePlan() throws Exception {
        // S2：修改方案的接口都在 /api/student 下，家长调用一律 403
        String token = parentToken();
        postJson("/api/student/plans", token, Map.of("replaceExisting", true)).andExpect(status().isForbidden());
        postJson("/api/student/plans/1/abandon", token, Map.of()).andExpect(status().isForbidden());
        postJson("/api/student/plans/1/adjust-request", token, Map.of("content", "想改")).andExpect(status().isForbidden());
        postJson("/api/student/plan-tasks/1/checkin", token, Map.of("doneCnt", 5)).andExpect(status().isForbidden());
        postJson("/api/student/wrong-questions/batch-delete", token, Map.of("ids", List.of(1))).andExpect(status().isForbidden());
        // 家长端本身没有写接口
        postJson(CHILD + "/plan", token, Map.of()).andExpect(status().isMethodNotAllowed());
        mvc.perform(auth(delete(CHILD + "/plan"), token)).andExpect(status().isMethodNotAllowed());
        assertThat(jdbc.queryForObject("SELECT status FROM study_plan WHERE id = 1", Integer.class)).isEqualTo(1);
    }

    @Test
    void parentCannotSeeUnboundStudents() throws Exception {
        // S4：未绑定的学生、不存在的学生返回相同的 403
        registerUser("13500008888", "STUDENT");
        long otherId = jdbc.queryForObject("SELECT id FROM `user` WHERE phone = '13500008888'", Long.class);
        String token = parentToken();
        for (String path : new String[] {"/plan", "/weakness", "/reports", "/wrong-questions"}) {
            getWith("/api/parent/children/" + otherId + path, token).andExpect(status().isForbidden());
        }
        assertThat(body(getWith("/api/parent/children/" + otherId + "/plan", token)).toString())
                .isEqualTo(body(getWith("/api/parent/children/999999/plan", token)).toString());
    }

    @Test
    void pendingOrUnboundBindingGivesNoAccess() throws Exception {
        jdbc.update("UPDATE family_binding SET status = 'UNBOUND' WHERE parent_id = 3 AND student_id = 1");
        getWith(CHILD + "/plan", parentToken()).andExpect(status().isForbidden());
    }

    @Test
    void childControlsWhatParentsSee() throws Exception {
        String token = parentToken();
        jdbc.update("UPDATE family_binding SET visibility_scope = '{\"wrong\":true,\"report\":true,\"plan\":false,\"qa\":false}' WHERE parent_id = 3");
        getWith(CHILD + "/plan", token).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("SCOPE_HIDDEN"));
        getWith(CHILD + "/reports", token).andExpect(status().isOk());

        // 绑定上没有设置时，看学生在 user_visibility 里的设置：针对该家长的设置优先于默认设置
        jdbc.update("UPDATE family_binding SET visibility_scope = NULL WHERE parent_id = 3");
        getWith(CHILD + "/plan", token).andExpect(status().isOk()); // 默认设置里 plan 开放
        jdbc.update("INSERT INTO user_visibility (student_id, parent_id, scope_json) VALUES (1, 3, '{\"wrong\":false}')");
        getWith(CHILD + "/wrong-questions", token).andExpect(status().isForbidden());
        getWith(CHILD + "/plan", token).andExpect(status().isOk()); // 未写明的项默认开放
    }

    @Test
    void otherRolesCannotUseParentEndpoints() throws Exception {
        getWith(CHILD + "/plan", studentToken()).andExpect(status().isForbidden());
        getWith(CHILD + "/plan", teacherToken()).andExpect(status().isForbidden());
    }
}
