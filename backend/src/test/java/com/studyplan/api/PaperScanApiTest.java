package com.studyplan.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;

import com.studyplan.support.ApiTestBase;

/** 整卷识别：上传图片 → 返回题目草稿 → 勾选后批量入库 */
class PaperScanApiTest extends ApiTestBase {

    private static final String SCAN = "/api/teacher/classes/1/questions/paper-scan";
    private static final String BATCH = "/api/teacher/classes/1/questions/batch";
    private static final byte[] FIGURE = Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+/lU8AAAAASUVORK5CYII=");

    @Value("${app.upload.dir}")
    private String uploadDir;

    private MockMultipartFile paper() {
        // mock 识别不看内容，给个最小的 PNG 头即可通过类型校验
        byte[] png = new byte[] {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0};
        return new MockMultipartFile("file", "paper.png", "image/png", png);
    }

    @Test
    void scanReturnsDraftQuestions() throws Exception {
        mvc.perform(auth(multipart(SCAN).file(paper()), teacherToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.questions").isArray())
                .andExpect(jsonPath("$.data.questions[0].stem").isNotEmpty())
                .andExpect(jsonPath("$.data.questions[0].type").isNotEmpty());
    }

    @Test
    void nonImageFileIsRejected() throws Exception {
        MockMultipartFile txt = new MockMultipartFile("file", "paper.txt", "text/plain", "hello".getBytes());
        mvc.perform(auth(multipart(SCAN).file(txt), teacherToken()))
                .andExpect(status().isBadRequest());
    }

    @Test
    void scanRequiresTeacherRole() throws Exception {
        mvc.perform(auth(multipart(SCAN).file(paper()), studentToken()))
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

    @Test
    void batchAttachesEachImageOnlyToItsQuestionAndRequiresAuthorizationToRead() throws Exception {
        String teacher = teacherToken();
        String student = studentToken();
        var response = body(mvc.perform(auth(batchWithItems(List.of(
                        item("有配图的批量导入题", "figure_0"), item("没有配图的批量导入题", null)))
                        .file(figure("figure_0", FIGURE)), teacher))
                .andExpect(status().isOk()));
        var attached = response.at("/data/0");
        long id = attached.get("id").asLong();
        String url = attached.get("imageUrl").asText();
        assertThat(url).isEqualTo("/api/question-images/" + id);
        assertThat(response.at("/data/1/imageUrl").isNull()).isTrue();
        assertThat(jdbc.queryForObject("SELECT image_url FROM question WHERE id = ?", String.class, id))
                .startsWith("question/1/")
                .endsWith(".png");

        getWith(url, teacher).andExpect(status().isOk())
                .andExpect(content().contentType("image/png"))
                .andExpect(content().bytes(FIGURE));
        getWith(url, null).andExpect(status().isUnauthorized());
        getWith(url, student).andExpect(status().isForbidden());
        getWith(url, parentToken()).andExpect(status().isForbidden());

        String otherTeacher = registerUser("13900000007", "TEACHER");
        getWith(url, otherTeacher).andExpect(status().isForbidden());
        mvc.perform(auth(batchWithItems(List.of(item("其他老师的配图导入", "figure_0")))
                        .file(figure("figure_0", FIGURE)), otherTeacher))
                .andExpect(status().isForbidden());

        postJson("/api/student/practice", student, Map.of("subjectId", 1, "kpId", 1, "count", 50, "allowFewer", true))
                .andExpect(status().isOk());
        getWith(url, student).andExpect(status().isOk()).andExpect(content().bytes(FIGURE));
    }

    @Test
    void batchRollsBackQuestionsAndFilesWhenLaterImageIsInvalid() throws Exception {
        long before = questionImageFileCount();
        String first = "失败批量导入中的有效配图题";
        String second = "失败批量导入中的无效配图题";
        mvc.perform(auth(batchWithItems(List.of(item(first, "figure_0"), item(second, "figure_1")))
                        .file(figure("figure_0", FIGURE))
                        .file(figure("figure_1", "plain text".getBytes(StandardCharsets.UTF_8))), teacherToken()))
                .andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM question WHERE stem IN (?, ?)", Integer.class,
                first, second)).isZero();
        assertThat(questionImageFileCount()).isEqualTo(before);
    }

    @Test
    void batchRejectsMissingDuplicateAndUnreferencedImages() throws Exception {
        String teacher = teacherToken();
        Map<String, Object> item = item("配图必须与一道题关联", "figure_0");
        mvc.perform(auth(batchWithItems(List.of(item)), teacher)).andExpect(status().isBadRequest());
        mvc.perform(auth(batchWithItems(List.of(item, item("不可共享上传字段", "figure_0")))
                .file(figure("figure_0", FIGURE)), teacher)).andExpect(status().isBadRequest());
        mvc.perform(auth(batchWithItems(List.of(item)).file(figure("figure_0", FIGURE))
                .file(figure("figure_0", FIGURE)), teacher)).andExpect(status().isBadRequest());
        mvc.perform(auth(batchWithItems(List.of(item)).file(figure("figure_0", FIGURE))
                .file(figure("figure_1", FIGURE)), teacher)).andExpect(status().isBadRequest());
    }

    private MockMultipartHttpServletRequestBuilder batchWithItems(List<Map<String, Object>> items) throws Exception {
        return multipart(BATCH).file(new MockMultipartFile("items", "items.json", "application/json",
                om.writeValueAsBytes(items)));
    }

    private static MockMultipartFile figure(String part, byte[] bytes) {
        return new MockMultipartFile(part, "diagram.png", "image/png", bytes);
    }

    private static Map<String, Object> item(String stem, String imagePart) {
        Map<String, Object> item = new HashMap<>(Map.of(
                "kpId", 1, "type", "FILL", "difficulty", 3, "stem", stem, "answer", "2"));
        if (imagePart != null) {
            item.put("imagePart", imagePart);
        }
        return item;
    }

    private long questionImageFileCount() throws Exception {
        Path images = Path.of(uploadDir, "question");
        if (!Files.exists(images)) {
            return 0;
        }
        try (var files = Files.walk(images)) {
            return files.filter(Files::isRegularFile).count();
        }
    }
}
