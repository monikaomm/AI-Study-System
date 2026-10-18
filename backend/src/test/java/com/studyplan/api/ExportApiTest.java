package com.studyplan.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;

import com.studyplan.support.ApiTestBase;

/**
 * UC-T-13 教学数据导出（CSV）：班级学情、班级错题；UC-T-04 E4 导出超过 1 万行提示缩小范围；S6。
 * 种子：教师 2 的班级 1（数学）里只有学生 1，学生 1 有 3 道已确认的数学错题。
 */
class ExportApiTest extends ApiTestBase {

    private static final String C = "/api/teacher/classes/1/export";
    private static final String DIGITS = "(SELECT 0 d UNION ALL SELECT 1 UNION ALL SELECT 2 UNION ALL SELECT 3 UNION ALL SELECT 4 "
            + "UNION ALL SELECT 5 UNION ALL SELECT 6 UNION ALL SELECT 7 UNION ALL SELECT 8 UNION ALL SELECT 9)";

    private MockHttpServletResponse download(String url, String token) throws Exception {
        return getWith(url, token).andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "text/csv;charset=UTF-8"))
                .andReturn().getResponse();
    }

    private static String text(MockHttpServletResponse r) {
        byte[] b = r.getContentAsByteArray();
        assertThat(Arrays.copyOf(b, 3)).containsExactly((byte) 0xEF, (byte) 0xBB, (byte) 0xBF); // BOM：Excel 不乱码
        return new String(b, 3, b.length - 3, StandardCharsets.UTF_8);
    }

    /** 给学生 1 再加 n 道数学错题 */
    private void addWrongs(int n) {
        jdbc.update("INSERT INTO wrong_question (student_id, question_id, subject_id, kp_id, question_type, chapter, source,"
                + " stem_snapshot, my_answer, correct_answer, recognize_status, repeat_count)"
                + " SELECT 1, 2, 1, 2, 'CHOICE', '一元二次方程', 'EXAM', CONCAT('批量题 ', a.d * 1000 + b.d * 100 + c.d * 10 + e.d),"
                + " 'B', 'C', 1, 1 FROM " + DIGITS + " a, " + DIGITS + " b, " + DIGITS + " c, " + DIGITS + " e LIMIT " + n);
    }

    @Test
    void classAnalysisExportsAsCsv() throws Exception {
        MockHttpServletResponse r = download(C + "/analysis?period=ALL", teacherToken());
        assertThat(r.getHeader("Content-Disposition")).startsWith("attachment;")
                .contains("filename*=UTF-8''").contains(".csv");
        String csv = text(r);
        assertThat(csv).startsWith("班级学情报告\r\n")
                .contains("班级,八年级 3 班").contains("学科,数学").contains("统计周期,全部")
                .contains("薄弱知识点\r\n知识点,章节,列为弱项的学生数")
                .contains("学生\r\n姓名,学号,新增错题,作答题数,正确率(%),弱项知识点")
                .contains("演示学生,S2026001,3,")
                .contains("提升建议");
        getWith(C + "/analysis?period=YEAR", teacherToken()).andExpect(status().isBadRequest());
    }

    @Test
    void classWrongQuestionsExportWithFilters() throws Exception {
        String t = teacherToken();
        String[] lines = text(download(C + "/wrong-questions", t)).split("\r\n");
        assertThat(lines[0]).isEqualTo("学生,学科,题型,知识点,章节,题干,当时的答案,正确答案,错因,错的次数,掌握情况,来源,录入时间");
        assertThat(lines).hasSize(4);
        assertThat(lines[1]).startsWith("演示学生,数学,");
        jdbc.update("UPDATE wrong_question SET first_at = '2026-03-05 09:00:00' WHERE id = 1");
        assertThat(text(download(C + "/wrong-questions?from=2026-03-05&to=2026-03-05", t)).split("\r\n")).hasSize(2);
        assertThat(text(download(C + "/wrong-questions?studentId=1&kpId=2", t)).split("\r\n").length).isGreaterThan(1);
        getWith(C + "/wrong-questions?from=2026-04-01&to=2026-03-01", t).andExpect(status().isBadRequest());
    }

    @Test
    void cellsAreQuotedAndFormulasNeutralised() throws Exception {
        jdbc.update("UPDATE wrong_question SET my_answer = '=HYPERLINK(\"http://x\")', wrong_reason = '粗心, 又\"看错\"了' WHERE id = 1");
        String csv = text(download(C + "/wrong-questions", teacherToken()));
        assertThat(csv).contains("\"'=HYPERLINK(\"\"http://x\"\")\"").contains("\"粗心, 又\"\"看错\"\"了\"");
    }

    @Test
    void moreThan10000RowsMustBeNarrowedE4() throws Exception {
        String t = teacherToken();
        addWrongs(9997); // 种子 3 道 + 9997 = 10000：刚好可以导出
        assertThat(text(download(C + "/wrong-questions", t)).split("\r\n")).hasSize(10001);
        addWrongs(1);    // 10001：超过上限
        getWith(C + "/wrong-questions", t).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("EXPORT_TOO_LARGE"))
                .andExpect(jsonPath("$.data").value(10001));
        // 缩小范围后又能导出
        jdbc.update("UPDATE wrong_question SET first_at = '2026-03-05 09:00:00' WHERE id = 1");
        assertThat(text(download(C + "/wrong-questions?to=2026-03-05", t)).split("\r\n")).hasSize(2);
    }

    @Test
    void onlyTheClassTeacherCanExportS6() throws Exception {
        String other = registerUser("13900009997", "TEACHER");
        String code = body(getWith(C + "/analysis", other).andExpect(status().isForbidden())).get("code").asText();
        getWith("/api/teacher/classes/999999/export/analysis", other).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(code));
        getWith(C + "/wrong-questions", other).andExpect(status().isForbidden());
        getWith(C + "/wrong-questions", studentToken()).andExpect(status().isForbidden());
        getWith(C + "/analysis", parentToken()).andExpect(status().isForbidden());
        // 学生不在本班
        getWith(C + "/wrong-questions?studentId=3", teacherToken()).andExpect(status().isForbidden());
    }
}
