package com.studyplan.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import com.studyplan.support.ApiTestBase;

/** 整卷识别：上传图片 → 返回题目草稿 → 勾选后批量入库 */
class PaperScanApiTest extends ApiTestBase {

    private static final String SCAN = "/api/teacher/classes/1/questions/paper-scan";
    private static final String BATCH = "/api/teacher/classes/1/questions/batch";

    private MockMultipartFile paper() {
        // mock 识别不看内容，给个最小的 PNG 头即可通过类型校验
        byte[] png = new byte[] {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0};
        return new MockMultipartFile("file", "paper.png", "image/png", png);
    }

    @Test
    void scanReturnsDraftQuestions() throws Exception {
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .multipart(SCAN).file(paper())
                        .header("Authorization", "Bearer " + teacherToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.questions").isArray())
                .andExpect(jsonPath("$.data.questions[0].stem").isNotEmpty())
                .andExpect(jsonPath("$.data.questions[0].type").isNotEmpty());
    }

    @Test
    void nonImageFileIsRejected() throws Exception {
        MockMultipartFile txt = new MockMultipartFile("file", "paper.txt", "text/plain", "hello".getBytes());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .multipart(SCAN).file(txt)
                        .header("Authorization", "Bearer " + teacherToken()))
                .andExpect(status().isBadRequest());
    }

    @Test
    void scanRequiresTeacherRole() throws Exception {
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .multipart(SCAN).file(paper())
                        .header("Authorization", "Bearer " + studentToken()))
                .andExpect(status().isForbidden());
    }

    @Test
    void batchCreatesSelectedQuestions() throws Exception {
        Integer before = jdbc.queryForObject(
                "SELECT COUNT(*) FROM question WHERE source = 'CLASS' AND clazz_id = 1 AND deleted_at IS NULL",
                Integer.class);
        Map<String, Object> item = Map.of(
                "kpId", 1, "type", "SUBJECTIVE", "difficulty", 3,
                "stem", "整卷识别导入测试题：解方程 x² - 5x + 6 = 0",
                "answer", "x=2 或 x=3", "analysis", "因式分解得 (x-2)(x-3)=0",
                "confirmDuplicate", false);
        postJson(BATCH, teacherToken(), List.of(item))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].stem").value("整卷识别导入测试题：解方程 x² - 5x + 6 = 0"));
        Integer after = jdbc.queryForObject(
                "SELECT COUNT(*) FROM question WHERE source = 'CLASS' AND clazz_id = 1 AND deleted_at IS NULL",
                Integer.class);
        assertThat(after).isEqualTo(before + 1);
    }

    @Test
    void batchRejectsEmptyList() throws Exception {
        postJson(BATCH, teacherToken(), List.of()).andExpect(status().isBadRequest());
    }
}
