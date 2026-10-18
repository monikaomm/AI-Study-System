package com.studyplan.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;

import com.fasterxml.jackson.databind.JsonNode;
import com.studyplan.service.PhotoEntryService;
import com.studyplan.support.ApiTestBase;

/**
 * UC-S-05 拍照录题（Mock OCR）与 S5 图片越权。
 * Mock 预置题：sample-1 = Q1（韦达定理，答案 A）、sample-2 = Q6（学生错题本已有，id=3）、
 * sample-3 = Q5、sample-4 = 不在题库的解方程题。
 */
class PhotoEntryApiTest extends ApiTestBase {

    @org.springframework.beans.factory.annotation.Autowired
    private com.studyplan.service.DemoUploads demoUploads;

    private static final String BASE = "/api/student/photo-entries";
    private static final int TEN_MB = 10 * 1024 * 1024;

    @Autowired
    private PhotoEntryService photoEntryService;

    private static byte[] png(int size) {
        byte[] b = new byte[Math.max(size, 16)];
        byte[] sig = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A};
        System.arraycopy(sig, 0, b, 0, sig.length);
        return b;
    }

    private static byte[] jpg() {
        byte[] b = new byte[64];
        b[0] = (byte) 0xFF;
        b[1] = (byte) 0xD8;
        b[2] = (byte) 0xFF;
        return b;
    }

    private static byte[] webp() {
        byte[] b = new byte[64];
        System.arraycopy("RIFF".getBytes(), 0, b, 0, 4);
        System.arraycopy("WEBP".getBytes(), 0, b, 8, 4);
        return b;
    }

    private static MockMultipartFile file(String name, byte[] bytes) {
        return new MockMultipartFile("files", name, "image/png", bytes);
    }

    private ResultActions upload(String token, MockMultipartFile... files) throws Exception {
        MockMultipartHttpServletRequestBuilder req = multipart(BASE);
        Arrays.stream(files).forEach(req::file);
        return mvc.perform(auth(req, token));
    }

    private JsonNode uploadOne(String token, String name, byte[] bytes) throws Exception {
        return body(upload(token, file(name, bytes)).andExpect(status().isOk())).at("/data/drafts/0");
    }

    private Map<String, Object> confirmBody(String stem, Long kpId, String type) {
        Map<String, Object> m = new HashMap<>();
        m.put("stem", stem);
        m.put("subjectId", 1);
        m.put("kpId", kpId);
        m.put("questionType", type);
        m.put("myAnswer", "B");
        m.put("correctAnswer", "A");
        m.put("wrongReason", "概念不清");
        return m;
    }

    @Test
    void recognizedPhotoMatchesQuestionBank() throws Exception {
        String token = studentToken();
        JsonNode d = uploadOne(token, "sample-1.png", png(1024));
        assertThat(d.get("status").asText()).isEqualTo("RECOGNIZED");
        assertThat(d.get("stem").asText()).isEqualTo("方程 x² - 5x + 6 = 0 的两根之和是多少？");
        assertThat(d.get("subjectName").asText()).isEqualTo("数学");
        assertThat(d.get("kpName").asText()).isEqualTo("韦达定理");
        assertThat(d.get("questionType").asText()).isEqualTo("CHOICE");
        assertThat(d.get("correctAnswer").asText()).isEqualTo("A");
        assertThat(d.get("matchedQuestionId").asLong()).isEqualTo(1);
        assertThat(d.get("duplicateOfId").isNull()).isTrue();
        assertThat(d.get("imageUrl").asText()).isEqualTo("/api/files/" + d.get("fileId").asLong());
        // 未确认：不进错题本，也不计入统计
        getWith("/api/student/wrong-questions", token).andExpect(jsonPath("$.data.total").value(3));
        getWith("/api/student/wrong-questions/stats", token).andExpect(jsonPath("$.data.total").value(3));
        assertThat(jdbc.queryForObject("SELECT recognize_status FROM wrong_question WHERE id = ?", Integer.class,
                d.get("draftId").asLong())).isZero();
    }

    @Test
    void duplicateOfExistingWrongQuestionIsFlagged() throws Exception {
        JsonNode d = uploadOne(studentToken(), "sample-2.jpg", jpg());
        assertThat(d.get("duplicateOfId").asLong()).isEqualTo(3);
        assertThat(d.get("message").asText()).contains("疑似重复");
    }

    @Test
    void unknownQuestionGetsKeywordSuggestion() throws Exception {
        JsonNode d = uploadOne(studentToken(), "sample-4.webp", webp());
        assertThat(d.get("status").asText()).isEqualTo("RECOGNIZED");
        assertThat(d.get("kpName").asText()).isEqualTo("一元二次方程");
        assertThat(d.get("questionType").asText()).isEqualTo("SUBJECTIVE");
        assertThat(d.get("matchedQuestionId").isNull()).isTrue();
    }

    @Test
    void blurryPhotoFallsBackToManualEntry() throws Exception {
        String token = studentToken();
        JsonNode d = uploadOne(token, "blur.png", png(100));
        assertThat(d.get("status").asText()).isEqualTo("NO_TEXT");
        assertThat(d.get("stem").isNull()).isTrue();
        // 手动录入题干后确认
        postJson(BASE + "/drafts/" + d.get("draftId").asLong() + "/confirm", token,
                confirmBody("手动录入：x² = 16 的解是？", 1L, "FILL"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.source").value("PHOTO"))
                .andExpect(jsonPath("$.data.chapter").value("一元二次方程"));
        getWith("/api/student/wrong-questions", token).andExpect(jsonPath("$.data.total").value(4));
    }

    @Test
    void unavailableOcrQueuesRetriesUpToThreeTimes() throws Exception {
        String token = studentToken();
        JsonNode d = uploadOne(token, "timeout.png", png(100));
        assertThat(d.get("status").asText()).isEqualTo("RETRY_QUEUED");
        long fileId = d.get("fileId").asLong();
        for (int attempt = 1; attempt <= 3; attempt++) {
            jdbc.update("UPDATE file_record SET next_retry_at = DATE_SUB(NOW(), INTERVAL 1 SECOND) WHERE id = ?", fileId);
            assertThat(photoEntryService.processRetryQueue()).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT retry_count FROM file_record WHERE id = ?", Integer.class, fileId))
                    .isEqualTo(attempt);
        }
        assertThat(jdbc.queryForObject("SELECT next_retry_at IS NULL FROM file_record WHERE id = ?", Boolean.class, fileId))
                .isTrue();
        JsonNode mine = null;
        for (JsonNode x : body(getWith(BASE + "/drafts", token)).get("data")) {
            if (x.get("fileId").asLong() == fileId) mine = x;
        }
        assertThat(mine).isNotNull();
        assertThat(mine.get("status").asText()).isEqualTo("FAILED");
        // 用完 3 次后即使被误排进队列也不会再识别
        jdbc.update("UPDATE file_record SET next_retry_at = DATE_SUB(NOW(), INTERVAL 1 SECOND) WHERE id = ?", fileId);
        assertThat(photoEntryService.processRetryQueue()).isZero();
    }

    @Test
    void draftsNeverExposeStoragePaths() throws Exception {
        // seed 的草稿 4 在 image_url 里存的是存储路径，接口必须改用鉴权地址
        for (JsonNode x : body(getWith(BASE + "/drafts", studentToken())).get("data")) {
            assertThat(x.get("imageUrl").asText()).startsWith("/api/files/");
        }
    }

    @Test
    void retrySucceedsWhenServiceRecovers() throws Exception {
        String token = studentToken();
        JsonNode d = uploadOne(token, "timeout.png", png(100));
        long fileId = d.get("fileId").asLong();
        // 模拟服务恢复：Mock 按文件名决定结果，把文件名改成能识别的
        jdbc.update("UPDATE file_record SET orig_name = 'sample-3.png', next_retry_at = DATE_SUB(NOW(), INTERVAL 1 SECOND) WHERE id = ?", fileId);
        photoEntryService.processRetryQueue();
        Map<String, Object> draft = jdbc.queryForMap("SELECT stem_snapshot, question_id, kp_id FROM wrong_question WHERE id = ?",
                d.get("draftId").asLong());
        assertThat(draft.get("stem_snapshot")).isEqualTo("一次函数 y = 2x - 3 的图象与 y 轴交点坐标为？");
        assertThat(((Number) draft.get("question_id")).longValue()).isEqualTo(5);
        assertThat(jdbc.queryForObject("SELECT next_retry_at IS NULL FROM file_record WHERE id = ?", Boolean.class, fileId))
                .isTrue();
    }

    @Test
    void imageCountLimits() throws Exception {
        String token = studentToken();
        mvc.perform(auth(multipart(BASE), token)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("请至少选择 1 张图片"));
        MockMultipartFile[] ten = new MockMultipartFile[10];
        for (int i = 0; i < 10; i++) ten[i] = file("p" + i + ".png", png(32));
        upload(token, ten).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("单次最多上传 9 张"));
        upload(token, Arrays.copyOf(ten, 9)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.drafts.length()").value(9));
    }

    @Test
    void imageSizeBoundaryIsTenMegabytes() throws Exception {
        String token = studentToken();
        upload(token, file("exact.png", png(TEN_MB))).andExpect(status().isOk());
        upload(token, file("big.png", png(TEN_MB + 1))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("单张图片不能超过 10MB：big.png"));
    }

    @Test
    void nonImagesAreRejectedByContentNotName() throws Exception {
        String token = studentToken();
        upload(token, file("fake.png", "<script>alert(1)</script>".getBytes())).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("只支持 jpg / png / webp 图片：fake.png"));
        upload(token, file("empty.png", new byte[0])).andExpect(status().isBadRequest());
    }

    @Test
    void oneBadFileRejectsTheWholeBatch() throws Exception {
        int before = jdbc.queryForObject("SELECT COUNT(*) FROM file_record", Integer.class);
        upload(studentToken(), file("ok.png", png(64)), file("bad.png", "nope".getBytes()))
                .andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM file_record", Integer.class)).isEqualTo(before);
    }

    @Test
    void confirmKeepsBankLinkAndRecounts() throws Exception {
        String token = studentToken();
        JsonNode d = uploadOne(token, "sample-1.png", png(64));
        postJson(BASE + "/drafts/" + d.get("draftId").asLong() + "/confirm", token,
                confirmBody("方程 x² - 5x + 6 = 0 的两根之和是多少？", 3L, "CHOICE"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.questionId").value(1))
                .andExpect(jsonPath("$.data.analysis").exists())
                .andExpect(jsonPath("$.data.options.length()").value(4))
                .andExpect(jsonPath("$.data.wrongReason").value("概念不清"));
        getWith("/api/student/wrong-questions/stats", token).andExpect(jsonPath("$.data.total").value(4));
        JsonNode drafts = body(getWith(BASE + "/drafts", token)).get("data");
        drafts.forEach(x -> assertThat(x.get("draftId").asLong()).isNotEqualTo(d.get("draftId").asLong()));
    }

    @Test
    void editedStemDropsBankLink() throws Exception {
        String token = studentToken();
        JsonNode d = uploadOne(token, "sample-1.png", png(64));
        postJson(BASE + "/drafts/" + d.get("draftId").asLong() + "/confirm", token,
                confirmBody("方程 x² - 5x + 7 = 0 的两根之和是多少？", 3L, "CHOICE"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.questionId").doesNotExist())
                .andExpect(jsonPath("$.data.analysis").doesNotExist());
    }

    @Test
    void confirmCanMergeIntoExistingWrongQuestion() throws Exception {
        String token = studentToken();
        JsonNode d = uploadOne(token, "sample-2.png", png(64));
        Map<String, Object> req = confirmBody(d.get("stem").asText(), 3L, "FILL");
        req.put("mergeIntoId", 3);
        postJson(BASE + "/drafts/" + d.get("draftId").asLong() + "/confirm", token, req)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(3))
                .andExpect(jsonPath("$.data.repeatCount").value(2));
        getWith("/api/student/wrong-questions/stats", token).andExpect(jsonPath("$.data.total").value(3));
    }

    @Test
    void confirmValidatesInput() throws Exception {
        String token = studentToken();
        long draftId = uploadOne(token, "sample-1.png", png(64)).get("draftId").asLong();
        Map<String, Object> wrongKp = confirmBody("题干", 12L, "CHOICE");
        postJson(BASE + "/drafts/" + draftId + "/confirm", token, wrongKp).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("知识点不存在或不属于该科目"));
        postJson(BASE + "/drafts/" + draftId + "/confirm", token, confirmBody(" ", null, "CHOICE"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value("请填写题干"));
        postJson(BASE + "/drafts/" + draftId + "/confirm", token, confirmBody("题干", null, "ESSAY"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value("题型不正确"));
    }

    @Test
    void discardRemovesDraft() throws Exception {
        String token = studentToken();
        long draftId = uploadOne(token, "sample-1.png", png(64)).get("draftId").asLong();
        mvc.perform(auth(delete(BASE + "/drafts/" + draftId), token)).andExpect(status().isOk());
        postJson(BASE + "/drafts/" + draftId + "/confirm", token, confirmBody("题干", null, "CHOICE"))
                .andExpect(status().isForbidden());
    }

    @Test
    void otherStudentsCannotTouchMyDrafts() throws Exception {
        String other = registerUser("13500002222", "STUDENT");
        // 4 是 seed 中学生 1 的待确认草稿
        postJson(BASE + "/drafts/4/confirm", other, confirmBody("题干", null, "CHOICE")).andExpect(status().isForbidden());
        mvc.perform(auth(delete(BASE + "/drafts/4"), other)).andExpect(status().isForbidden());
        assertThat(body(getWith(BASE + "/drafts", other)).get("data")).isEmpty();
    }

    @Test
    void onlyOwnerCanReadTheImage() throws Exception {
        String token = studentToken();
        byte[] bytes = png(256);
        bytes[100] = 42;
        long fileId = uploadOne(token, "sample-1.png", bytes).get("fileId").asLong();
        mvc.perform(auth(get("/api/files/" + fileId), token))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "image/png"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(content().bytes(bytes));
        String other = registerUser("13500003333", "STUDENT");
        mvc.perform(auth(get("/api/files/" + fileId), other)).andExpect(status().isForbidden());
        mvc.perform(auth(get("/api/files/" + fileId), parentToken())).andExpect(status().isForbidden());
        mvc.perform(auth(get("/api/files/" + fileId), null)).andExpect(status().isUnauthorized());
    }

    @Test
    void seededImageMissingOnDiskIs404ForOwnerOnly() throws Exception {
        java.nio.file.Files.deleteIfExists(java.nio.file.Path.of("target/test-uploads/upload/2026/09/demo-wrong-01.jpg"));
        mvc.perform(auth(get("/api/files/1"), studentToken())).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("FILE_MISSING"));
        mvc.perform(auth(get("/api/files/1"), teacherToken())).andExpect(status().isForbidden());
    }

    @Test
    void seededDemoImagesAreRestoredFromThePackage() throws Exception {
        java.nio.file.Path f1 = java.nio.file.Path.of("target/test-uploads/upload/2026/09/demo-wrong-01.jpg");
        java.nio.file.Files.deleteIfExists(f1);
        java.nio.file.Files.deleteIfExists(java.nio.file.Path.of("target/test-uploads/upload/2026/09/demo-wrong-02.jpg"));
        assertThat(demoUploads.restore()).isEqualTo(2);
        byte[] body = mvc.perform(auth(get("/api/files/1"), studentToken())).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray();
        byte[] packaged = new org.springframework.core.io.ClassPathResource("demo-uploads/upload/2026/09/demo-wrong-01.jpg")
                .getInputStream().readAllBytes();
        assertThat(body).isEqualTo(packaged);
        // 已有的文件不覆盖；再跑一次什么也不做
        java.nio.file.Files.write(f1, new byte[] { (byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 1 });
        assertThat(demoUploads.restore()).isZero();
        assertThat(java.nio.file.Files.size(f1)).isEqualTo(4);
        // 没有 file_record 指向的演示图不复制
        jdbc.update("UPDATE wrong_question SET file_id = NULL, image_url = NULL WHERE file_id IN (1, 2)");
        jdbc.update("DELETE FROM file_record WHERE id IN (1, 2)");
        java.nio.file.Files.deleteIfExists(f1);
        assertThat(demoUploads.restore()).isZero();
        assertThat(java.nio.file.Files.exists(f1)).isFalse();
    }

    @Test
    void storageKeyCannotEscapeUploadDirectory() throws Exception {
        jdbc.update("INSERT INTO file_record (id, owner_id, biz_type, url) VALUES (50, 1, 'WRONG_PHOTO', '../../pom.xml')");
        mvc.perform(auth(get("/api/files/50"), studentToken())).andExpect(status().isForbidden());
    }
}
