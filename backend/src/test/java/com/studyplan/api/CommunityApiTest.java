package com.studyplan.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.fasterxml.jackson.databind.JsonNode;
import com.studyplan.support.ApiTestBase;

/**
 * UC-C-06 班级社区。
 *
 * <p>数据模型：一个班一条 {@code session}(type=COMMUNITY, clazz_id=班级)，帖子写在 {@code message}。
 * seed.sql 里班级 1「八年级 3 班」属教师 2，学生 1 是成员。
 *
 * <p>覆盖：学生看自己的社区 / 发帖 / 删自己的；教师进本班并发通知 / 删任意帖；
 * 越权（家长、学生调教师接口、删别人的帖）一律 403；
 * 前置校验（空内容、超长、敏感词、频率）；被管理员拦截的帖子学生看不到、教师看得到。
 */
class CommunityApiTest extends ApiTestBase {

    private static final String S = "/api/student/community";
    private static final String T = "/api/teacher/classes/1/community";

    private ResultActions del(String url, String token) throws Exception {
        MockHttpServletRequestBuilder b = delete(url);
        return mvc.perform(auth(b, token));
    }

    // ---------------------------------------------------------------- 学生端

    @Test
    void studentSeesOwnClassCommunity() throws Exception {
        getWith(S, studentToken())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.clazzName").value("八年级 3 班"))
                .andExpect(jsonPath("$.data.teacherName").value("演示教师"))
                .andExpect(jsonPath("$.data.postCount").value(0));
    }

    @Test
    void studentCanPostThenSeeIt() throws Exception {
        postJson(S + "/posts", studentToken(), Map.of("content", "这道一次函数的题谁能讲讲？"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content").value("这道一次函数的题谁能讲讲？"))
                .andExpect(jsonPath("$.data.mine").value(true))
                .andExpect(jsonPath("$.data.blocked").value(false));

        JsonNode list = body(getWith(S + "/posts", studentToken()));
        assertThat(list.at("/data/total").asLong()).isEqualTo(1);
        assertThat(list.at("/data/records/0/senderName").asText()).isEqualTo("演示学生");
    }

    @Test
    void blankContentRejected() throws Exception {
        postJson(S + "/posts", studentToken(), Map.of("content", "   "))
                .andExpect(status().isBadRequest());
    }

    @Test
    void tooLongContentRejected() throws Exception {
        postJson(S + "/posts", studentToken(), Map.of("content", "题".repeat(501)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void sensitiveContentRejected() throws Exception {
        postJson(S + "/posts", studentToken(), Map.of("content", "你这人真是智障"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("SENSITIVE_CONTENT"));
    }

    @Test
    void postingTooFastRejected() throws Exception {
        String t = studentToken();
        for (int i = 1; i <= 10; i++) {
            postJson(S + "/posts", t, Map.of("content", "第 " + i + " 条")).andExpect(status().isOk());
        }
        postJson(S + "/posts", t, Map.of("content", "第 11 条"))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("TOO_FREQUENT"));
    }

    @Test
    void studentWithoutClassGets404() throws Exception {
        jdbc.update("DELETE FROM class_member WHERE student_id = 1");
        getWith(S, studentToken())
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_IN_CLASS"));
    }

    @Test
    void studentCannotDeleteOthersPost() throws Exception {
        String teacher = teacherToken();
        long id = body(postJson(T + "/posts", teacher, Map.of("content", "老师发的通知")))
                .at("/data/id").asLong();
        del(S + "/posts/" + id, studentToken()).andExpect(status().isForbidden());
    }

    @Test
    void studentCanDeleteOwnPost() throws Exception {
        String s = studentToken();
        long id = body(postJson(S + "/posts", s, Map.of("content", "发错了"))).at("/data/id").asLong();
        del(S + "/posts/" + id, s).andExpect(status().isOk());
        assertThat(body(getWith(S + "/posts", s)).at("/data/total").asLong()).isZero();
    }

    // ---------------------------------------------------------------- 教师端

    @Test
    void teacherSeesAndPostsToOwnClass() throws Exception {
        String t = teacherToken();
        getWith(T, t)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.clazzName").value("八年级 3 班"))
                .andExpect(jsonPath("$.data.owner").value(true));

        postJson(T + "/posts", t, Map.of("content", "今晚把第三章错题整理一下"))
                .andExpect(status().isOk());
        JsonNode list = body(getWith(T + "/posts", t));
        assertThat(list.at("/data/total").asLong()).isEqualTo(1);
        assertThat(list.at("/data/records/0/senderRole").asText()).isEqualTo("TEACHER");
    }

    @Test
    void teacherCanDeleteStudentPost() throws Exception {
        String s = studentToken();
        long id = body(postJson(S + "/posts", s, Map.of("content", "广告帖"))).at("/data/id").asLong();
        del(T + "/posts/" + id, teacherToken()).andExpect(status().isOk());
        assertThat(body(getWith(S + "/posts", s)).at("/data/total").asLong()).isZero();
    }

    // ---------------------------------------------------------------- 审核联动

    @Test
    void blockedPostHiddenFromStudentsButVisibleToTeacher() throws Exception {
        String s = studentToken();
        long id = body(postJson(S + "/posts", s, Map.of("content", "待管理员处理的帖子")))
                .at("/data/id").asLong();
        // 管理员把内容审核置 0（后台「内容审核」里的“拦截”）
        jdbc.update("UPDATE message SET audit_status = 0 WHERE id = ?", id);

        assertThat(body(getWith(S + "/posts", s)).at("/data/total").asLong()).isZero();

        JsonNode teacherView = body(getWith(T + "/posts", teacherToken()));
        assertThat(teacherView.at("/data/total").asLong()).isEqualTo(1);
        assertThat(teacherView.at("/data/records/0/blocked").asBoolean()).isTrue();
    }

    // ---------------------------------------------------------------- 越权

    @Test
    void parentCannotEnterCommunity() throws Exception {
        getWith(S, parentToken()).andExpect(status().isForbidden());
    }

    @Test
    void studentCannotCallTeacherCommunity() throws Exception {
        getWith(T, studentToken()).andExpect(status().isForbidden());
    }

    @Test
    void teacherCannotEnterSomeoneElsesClass() throws Exception {
        // 用一个不存在于该班的教师身份：把班级 1 的班主任改成别人，再访问应 403
        jdbc.update("UPDATE clazz SET teacher_id = 3 WHERE id = 1");
        getWith(T, teacherToken()).andExpect(status().isForbidden());
    }
}
