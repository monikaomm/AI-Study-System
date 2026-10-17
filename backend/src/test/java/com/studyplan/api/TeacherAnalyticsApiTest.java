package com.studyplan.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.fasterxml.jackson.databind.JsonNode;
import com.studyplan.config.AppProperties;
import com.studyplan.support.ApiTestBase;

/**
 * UC-T-03 班级错题集合 / UC-T-04 班级学情分析 / UC-T-05 学生个人学情 / S6。
 * seed.sql：教师 2 的班级 1（数学，邀请码 AB12CD）只有学生 1；学生 1 的已确认错题：
 * 题 2（知识点 2，错 2 次）、题 3（知识点 2，错 1 次）、题 6（知识点 3，错 1 次），知识点 2 累计 3 次 = 弱项；
 * 作业 1 今天发布到班级 1。
 */
class TeacherAnalyticsApiTest extends ApiTestBase {

    private static final String C = "/api/teacher/classes/1";

    @Autowired
    private AppProperties props;

    /** 注册一个学生并让他进班级 1（走真实的申请 / 通过接口） */
    private long joinedStudent(String phone, String teacher) throws Exception {
        String token = registerUser(phone, "STUDENT");
        postJson("/api/student/classes/join", token, Map.of("inviteCode", "AB12CD")).andExpect(status().isOk());
        long id = jdbc.queryForObject("SELECT id FROM `user` WHERE phone = ?", Long.class, phone);
        long req = jdbc.queryForObject("SELECT id FROM class_join_request WHERE clazz_id = 1 AND student_id = ? AND status = 'PENDING'",
                Long.class, id);
        postJson(C + "/join-requests/" + req + "/approve", teacher, Map.of()).andExpect(status().isOk());
        return id;
    }

    private void wrong(long studentId, long questionId, long subjectId, long kpId, int repeat) {
        jdbc.update("INSERT INTO wrong_question (student_id, question_id, subject_id, kp_id, question_type, chapter, source, "
                        + "stem_snapshot, my_answer, correct_answer, recognize_status, mastery, mastery_status, repeat_count, first_at) "
                        + "SELECT ?, q.id, ?, ?, q.type, q.chapter, 'EXAM', q.stem, 'X', q.answer, 1, 0.1, 0, ?, NOW() FROM question q WHERE q.id = ?",
                studentId, subjectId, kpId, repeat, questionId);
    }

    private static List<String> notices(JsonNode a) {
        List<String> out = new ArrayList<>();
        a.get("notices").forEach(n -> out.add(n.asText()));
        return out;
    }

    // ------------------------------------------------------------------ UC-T-04

    @Test
    void oneStudentClassUsesTheSameFormulaAsTheStudentsOwnAnalysis() throws Exception {
        JsonNode a = body(getWith(C + "/analysis?period=ALL", teacherToken()).andExpect(status().isOk())).get("data");
        assertThat(a.get("memberCount").asInt()).isEqualTo(1);
        assertThat(a.get("activeStudentCount").asInt()).isEqualTo(1);
        assertThat(a.get("sampleTooSmall").asBoolean()).isTrue();
        assertThat(notices(a)).anyMatch(n -> n.contains("样本不足"));       // E2
        assertThat(a.get("hasHomework").asBoolean()).isTrue();
        assertThat(a.get("subjectName").asText()).isEqualTo("数学");
        JsonNode kp = a.get("weakPoints").get(0);
        assertThat(kp.get("kpId").asLong()).isEqualTo(2);
        assertThat(kp.get("weakStudentCount").asInt()).isEqualTo(1);
        assertThat(kp.get("errorCount").asInt()).isEqualTo(3);
        assertThat(kp.get("suggestion").asText()).contains("「根的判别式」"); // 建议可追溯到知识点

        // 与学生自己看到的掌握度一致（同一套公式，只是范围限本班学科）
        JsonNode own = body(getWith("/api/student/analysis/weakness?period=ALL", studentToken())).get("data");
        String ownMastery = own.get("weakPoints").get(0).get("mastery").asText();
        assertThat(kp.get("avgMastery").asText()).isEqualTo(ownMastery);
        assertThat(a.get("wrongTotal").asInt()).isEqualTo(own.get("wrongTotal").asInt());
    }

    @Test
    void emptyClassAsksTheTeacherToInviteStudents() throws Exception {
        String t = teacherToken();
        long id = body(postJson("/api/teacher/classes", t, Map.of("name", "空班", "subjectId", 1))).at("/data/id").asLong();
        JsonNode a = body(getWith("/api/teacher/classes/" + id + "/analysis", t).andExpect(status().isOk())).get("data");
        assertThat(a.get("memberCount").asInt()).isZero();
        assertThat(a.get("weakPoints")).isEmpty();
        assertThat(notices(a)).anyMatch(n -> n.contains("班级还没有学生"));   // E1
        getWith("/api/teacher/classes/" + id + "/wrong-questions", t).andExpect(jsonPath("$.data.total").value(0));
    }

    @Test
    void sampleSizeBoundaryAtThreeStudents() throws Exception {
        String t = teacherToken();
        joinedStudent("13577770001", t);
        JsonNode two = body(getWith(C + "/analysis", t)).get("data");
        assertThat(two.get("memberCount").asInt()).isEqualTo(2);
        assertThat(two.get("sampleTooSmall").asBoolean()).isTrue();
        joinedStudent("13577770002", t);
        JsonNode three = body(getWith(C + "/analysis", t)).get("data");
        assertThat(three.get("memberCount").asInt()).isEqualTo(3);
        assertThat(three.get("sampleTooSmall").asBoolean()).isFalse();
        assertThat(notices(three)).noneMatch(n -> n.contains("样本不足"));
    }

    @Test
    void periodWithoutHomeworkFallsBackToWrongQuestions() throws Exception {
        String t = teacherToken();
        jdbc.update("UPDATE paper SET publish_at = DATE_SUB(NOW(), INTERVAL 40 DAY) WHERE id = 1");
        JsonNode week = body(getWith(C + "/analysis?period=WEEK", t)).get("data");
        assertThat(week.get("hasHomework").asBoolean()).isFalse();
        assertThat(notices(week)).anyMatch(n -> n.contains("没有布置作业"));   // E3
        assertThat(week.get("weakPoints").get(0).get("kpId").asLong()).isEqualTo(2); // 仍按错题统计
        assertThat(body(getWith(C + "/analysis?period=ALL", t)).at("/data/hasHomework").asBoolean()).isTrue();
        // 周期边界：错题录入在上个月，本周 / 本月都不再计入
        jdbc.update("UPDATE wrong_question SET first_at = DATE_SUB(NOW(), INTERVAL 40 DAY) WHERE student_id = 1");
        jdbc.update("UPDATE answer_record SET submit_at = DATE_SUB(NOW(), INTERVAL 40 DAY) WHERE student_id = 1");
        JsonNode month = body(getWith(C + "/analysis?period=MONTH", t)).get("data");
        assertThat(month.get("wrongTotal").asInt()).isZero();
        assertThat(month.get("activeStudentCount").asInt()).isZero();
        assertThat(notices(month)).anyMatch(n -> n.contains("全班都还没有"));
    }

    @Test
    void frequentWrongsCountDistinctStudentsAndStayInTheClassSubject() throws Exception {
        String t = teacherToken();
        long a = joinedStudent("13577770011", t);
        long b = joinedStudent("13577770012", t);
        wrong(a, 2, 1, 2, 1);
        wrong(b, 2, 1, 2, 3);
        wrong(a, 22, 2, 9, 5); // 语文题：数学班不统计
        JsonNode s = body(getWith(C + "/analysis?period=ALL&top=5", t)).get("data");
        JsonNode top = s.get("frequentWrongs").get(0);
        assertThat(top.get("questionId").asLong()).isEqualTo(2);
        assertThat(top.get("studentCount").asInt()).isEqualTo(3); // 学生 1 + a + b
        assertThat(top.get("errorCount").asInt()).isEqualTo(2 + 1 + 3);
        assertThat(s.get("frequentWrongs").findValuesAsText("questionId")).doesNotContain("22");
        assertThat(s.get("weakPoints").findValuesAsText("kpId")).doesNotContain("9");
        assertThat(s.get("suggestions").get(0).asText()).contains("根的判别式");
        assertThat(s.get("frequentWrongs").size()).isLessThanOrEqualTo(5);
        getWith(C + "/analysis?top=51", t).andExpect(status().isBadRequest());
        getWith(C + "/analysis?period=YEAR", t).andExpect(status().isBadRequest());
    }

    @Test
    void resultIsCachedForUpToFiveMinutes() throws Exception {
        String t = teacherToken();
        props.getAnalysis().setClassCacheSeconds(300);
        try {
            JsonNode first = body(getWith(C + "/analysis?period=ALL", t)).get("data");
            wrong(1, 7, 1, 8, 4); // 新错题：缓存期内看不到
            JsonNode second = body(getWith(C + "/analysis?period=ALL", t)).get("data");
            assertThat(second.get("generatedAt")).isEqualTo(first.get("generatedAt"));
            assertThat(second.get("wrongTotal")).isEqualTo(first.get("wrongTotal"));
            // 不同周期是不同的缓存项
            assertThat(body(getWith(C + "/analysis?period=MONTH", t)).at("/data/wrongTotal").asInt())
                    .isEqualTo(first.get("wrongTotal").asInt() + 1);
        } finally {
            props.getAnalysis().setClassCacheSeconds(0);
        }
        // 不缓存时立刻反映
        assertThat(body(getWith(C + "/analysis?period=ALL", t)).at("/data/wrongTotal").asInt()).isEqualTo(4);
    }

    // ------------------------------------------------------------------ UC-T-03

    @Test
    void classWrongQuestionsFilterByStudentQuestionKnowledgePointAndDate() throws Exception {
        String t = teacherToken();
        long a = joinedStudent("13577770021", t);
        wrong(a, 2, 1, 2, 1);
        wrong(a, 7, 1, 8, 1);
        wrong(a, 22, 2, 9, 1); // 其他学科：不在本班集合里

        JsonNode all = body(getWith(C + "/wrong-questions", t).andExpect(status().isOk())).get("data");
        assertThat(all.get("total").asInt()).isEqualTo(3 + 2); // 学生 1 的 3 条已确认 + a 的 2 条数学；待确认的拍照错题不算
        assertThat(body(getWith(C + "/wrong-questions?studentId=1", t)).at("/data/records/0/studentName").asText()).isEqualTo("演示学生");

        getWith(C + "/wrong-questions?studentId=" + a, t).andExpect(jsonPath("$.data.total").value(2));
        getWith(C + "/wrong-questions?questionId=2", t).andExpect(jsonPath("$.data.total").value(2));
        // 按章节（知识点 1 含下级 2、3）
        getWith(C + "/wrong-questions?kpId=1", t).andExpect(jsonPath("$.data.total").value(4));
        jdbc.update("UPDATE wrong_question SET first_at = '2026-01-10 09:00:00' WHERE student_id = ? AND question_id = 7", a);
        getWith(C + "/wrong-questions?from=2026-01-10&to=2026-01-10", t).andExpect(jsonPath("$.data.total").value(1));
        getWith(C + "/wrong-questions?from=2026-01-11&to=2026-01-31", t).andExpect(jsonPath("$.data.total").value(0));
        getWith(C + "/wrong-questions?from=2026-02-01&to=2026-01-01", t).andExpect(status().isBadRequest());
        getWith(C + "/wrong-questions?from=2026-13-01", t).andExpect(status().isBadRequest());
        // 删除的错题不出现
        jdbc.update("UPDATE wrong_question SET deleted_at = NOW() WHERE id = 1");
        getWith(C + "/wrong-questions?studentId=1", t).andExpect(jsonPath("$.data.total").value(2));
    }

    // ------------------------------------------------------------------ UC-T-05

    @Test
    void studentAnalysisMatchesWhatTheStudentSees() throws Exception {
        JsonNode s = body(getWith(C + "/students/1/analysis?period=ALL", teacherToken()).andExpect(status().isOk())).get("data");
        assertThat(s.get("studentName").asText()).isEqualTo("演示学生");
        assertThat(s.get("wrongQuestionCount").asInt()).isEqualTo(3);
        JsonNode own = body(getWith("/api/student/analysis/weakness?period=ALL", studentToken())).get("data");
        assertThat(s.at("/analysis/weakPoints")).isEqualTo(own.get("weakPoints"));
        assertThat(s.at("/analysis/suggestion")).isEqualTo(own.get("suggestion"));
    }

    @Test
    void studentWhoLeftOrNeverJoinedIsForbidden() throws Exception {
        String t = teacherToken();
        String outsider = registerUser("13577770031", "STUDENT");
        long id = body(getWith("/api/auth/me", outsider)).at("/data/id").asLong();
        String notMember = body(getWith(C + "/students/" + id + "/analysis", t).andExpect(status().isForbidden())).toString();
        getWith(C + "/wrong-questions?studentId=" + id, t).andExpect(status().isForbidden());
        // 被移除后同样 403，与从未加入一致
        mvc.perform(auth(delete(C + "/members/1?confirm=true"), t))
                .andExpect(status().isOk());
        assertThat(body(getWith(C + "/students/1/analysis", t).andExpect(status().isForbidden())).toString()).isEqualTo(notMember);
    }

    // ------------------------------------------------------------------ S6

    @Test
    void anotherTeachersClassLooksExactlyLikeAMissingOne() throws Exception {
        String other = registerUser("13577770041", "TEACHER");
        for (String path : List.of("/analysis", "/wrong-questions", "/students/1/analysis")) {
            String foreign = body(getWith(C + path, other).andExpect(status().isForbidden())).toString();
            String missing = body(getWith("/api/teacher/classes/999999" + path, other).andExpect(status().isForbidden())).toString();
            assertThat(foreign).isEqualTo(missing);
        }
        getWith(C + "/analysis", studentToken()).andExpect(status().isForbidden());
        getWith(C + "/analysis", parentToken()).andExpect(status().isForbidden());
        getWith(C + "/analysis", null).andExpect(status().isUnauthorized());
    }
}
