package com.studyplan.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.LongStream;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.studyplan.support.ApiTestBase;

/**
 * UC-S-04 错题整理。seed.sql 中学生 1 有 3 条已确认错题：
 *   1 = Q2 单选（根的判别式，掌握度 0.2，未掌握，概念不清，答错 2 次）
 *   2 = Q3 填空（根的判别式，掌握度 0.4，复习中）
 *   3 = Q6 填空（韦达定理，拍照录入，原图 file 1）
 * 以及 1 条待确认的拍照错题 4（不应出现在错题本）。
 */
class WrongBookApiTest extends ApiTestBase {

    private static final String BASE = "/api/student/wrong-questions";

    private List<Long> ids(JsonNode page) {
        List<Long> ids = new ArrayList<>();
        page.at("/data/records").forEach(r -> ids.add(r.get("id").asLong()));
        return ids;
    }

    @Test
    void listShowsOnlyConfirmedNewestFirst() throws Exception {
        String token = studentToken();
        JsonNode page = body(getWith(BASE, token).andExpect(status().isOk()));
        assertThat(page.at("/data/total").asLong()).isEqualTo(3);
        assertThat(ids(page)).containsExactly(3L, 2L, 1L);
        assertThat(ids(body(getWith(BASE + "?sort=oldest", token)))).containsExactly(1L, 2L, 3L);
        JsonNode first = page.at("/data/records/0");
        assertThat(first.get("subjectName").asText()).isEqualTo("数学");
        assertThat(first.get("kpName").asText()).isEqualTo("韦达定理");
        assertThat(first.get("hasImage").asBoolean()).isTrue();
    }

    @Test
    void filtersCombine() throws Exception {
        String token = studentToken();
        assertThat(ids(body(getWith(BASE + "?questionType=FILL", token)))).containsExactlyInAnyOrder(2L, 3L);
        assertThat(ids(body(getWith(BASE + "?questionType=FILL&masteryStatus=1", token)))).containsExactly(2L);
        assertThat(ids(body(getWith(BASE + "?source=PHOTO", token)))).containsExactly(3L);
        assertThat(ids(body(getWith(BASE + "?chapter=一元二次方程", token)))).hasSize(3);
        assertThat(ids(body(getWith(BASE + "?chapter=未分类", token)))).isEmpty();
        assertThat(ids(body(getWith(BASE + "?subjectId=2", token)))).isEmpty();
        JsonNode paged = body(getWith(BASE + "?size=2&page=2", token));
        assertThat(paged.at("/data/total").asLong()).isEqualTo(3);
        assertThat(ids(paged)).containsExactly(1L);
    }

    @Test
    void invalidFiltersAreRejected() throws Exception {
        String token = studentToken();
        getWith(BASE + "?questionType=ESSAY", token).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("题型不正确"));
        getWith(BASE + "?size=51", token).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("每页 1~50 条"));
    }

    @Test
    void detailIncludesAnalysisAndOriginalImage() throws Exception {
        String token = studentToken();
        getWith(BASE + "/1", token).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.options.length()").value(4))
                .andExpect(jsonPath("$.data.myAnswer").value("B"))
                .andExpect(jsonPath("$.data.correctAnswer").value("C"))
                .andExpect(jsonPath("$.data.analysis").exists())
                .andExpect(jsonPath("$.data.questionRemoved").value(false))
                .andExpect(jsonPath("$.data.kpName").value("根的判别式"))
                .andExpect(jsonPath("$.data.source").value("EXAM"));
        getWith(BASE + "/3", token).andExpect(jsonPath("$.data.imageUrl").value("/api/files/1"));
    }

    @Test
    void removedQuestionShowsSnapshotOnly() throws Exception {
        jdbc.update("UPDATE question SET deleted_at = NOW() WHERE id = 2");
        getWith(BASE + "/1", studentToken())
                .andExpect(jsonPath("$.data.questionRemoved").value(true))
                .andExpect(jsonPath("$.data.analysis").doesNotExist())
                .andExpect(jsonPath("$.data.stem").value("方程 x² + 2x + 3 = 0 的根的情况是？"));
    }

    @Test
    void pendingPhotoDraftIsNotInTheBook() throws Exception {
        getWith(BASE + "/4", studentToken()).andExpect(status().isForbidden());
    }

    @Test
    void statsMatchTheBook() throws Exception {
        JsonNode stats = body(getWith(BASE + "/stats", studentToken())).get("data");
        assertThat(stats.get("total").asInt()).isEqualTo(3);
        assertThat(stats.at("/bySubject/0/subjectName").asText()).isEqualTo("数学");
        assertThat(stats.at("/bySubject/0/cnt").asInt()).isEqualTo(3);
        assertThat(stats.get("categories")).hasSize(2);
    }

    @Test
    void reasonTagMustBeFromTheList() throws Exception {
        String token = studentToken();
        putJson(BASE + "/2/reason", token, Map.of("wrongReason", "审题错误")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.wrongReason").value("审题错误"));
        putJson(BASE + "/2/reason", token, Map.of("wrongReason", "粗心")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("错因只能是：概念不清 / 计算失误 / 审题错误 / 其他"));
    }

    @Test
    void changingKnowledgePointMovesChapterAndRecounts() throws Exception {
        String token = studentToken();
        putJson(BASE + "/1/knowledge-point", token, Map.of("kpId", 5)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.chapter").value("全等三角形"))
                .andExpect(jsonPath("$.data.kpName").value("SSS 判定"));
        assertThat(jdbc.queryForObject(
                "SELECT cnt FROM wrong_category WHERE student_id = 1 AND type = 'CHOICE' AND chapter = '全等三角形'", Integer.class))
                .isEqualTo(1);
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM wrong_category WHERE student_id = 1 AND type = 'CHOICE' AND chapter = '一元二次方程'", Integer.class))
                .isZero();
        putJson(BASE + "/1/knowledge-point", token, Map.of("kpId", 12)).andExpect(status().isBadRequest());
    }

    @Test
    void batchDeleteThenRestore() throws Exception {
        String token = studentToken();
        postJson(BASE + "/batch-delete", token, Map.of("ids", List.of(1, 2))).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.deleted").value(2));
        assertThat(ids(body(getWith(BASE, token)))).containsExactly(3L);
        assertThat(body(getWith(BASE + "/stats", token)).at("/data/total").asInt()).isEqualTo(1);
        JsonNode trash = body(getWith(BASE + "/trash", token)).get("data");
        assertThat(trash).hasSize(2);
        assertThat(trash.get(0).get("restoreDeadline").asText()).isNotBlank();

        postJson(BASE + "/1/restore", token, Map.of()).andExpect(status().isOk());
        assertThat(ids(body(getWith(BASE, token)))).containsExactlyInAnyOrder(3L, 1L);
        assertThat(body(getWith(BASE + "/stats", token)).at("/data/total").asInt()).isEqualTo(2);
        // 已恢复的不能再"恢复"
        postJson(BASE + "/1/restore", token, Map.of()).andExpect(status().isForbidden());
    }

    @Test
    void cannotRestoreAfterThirtyDays() throws Exception {
        String token = studentToken();
        jdbc.update("UPDATE wrong_question SET deleted_at = DATE_SUB(NOW(), INTERVAL 31 DAY) WHERE id = 1");
        postJson(BASE + "/1/restore", token, Map.of()).andExpect(status().isGone())
                .andExpect(jsonPath("$.code").value("RESTORE_EXPIRED"));
        assertThat(body(getWith(BASE + "/trash", token)).get("data")).isEmpty();
    }

    @Test
    void batchDeleteSizeLimits() throws Exception {
        String token = studentToken();
        List<Long> fiftyOne = LongStream.rangeClosed(1, 51).boxed().toList();
        postJson(BASE + "/batch-delete", token, Map.of("ids", fiftyOne)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("单次最多删除 50 条"));
        postJson(BASE + "/batch-delete", token, Map.of("ids", List.of())).andExpect(status().isBadRequest());
    }

    @Test
    void batchDeleteIsAllOrNothing() throws Exception {
        String token = studentToken();
        // 4 是待确认草稿、999 不存在：整批拒绝，1 也不删
        postJson(BASE + "/batch-delete", token, Map.of("ids", List.of(1, 4))).andExpect(status().isForbidden());
        postJson(BASE + "/batch-delete", token, Map.of("ids", List.of(1, 999))).andExpect(status().isForbidden());
        assertThat(jdbc.queryForObject("SELECT deleted_at IS NULL FROM wrong_question WHERE id = 1", Boolean.class)).isTrue();
    }

    @Test
    void mergingDifferentStemsNeedsConfirmation() throws Exception {
        String token = studentToken();
        postJson(BASE + "/merge", token, Map.of("targetId", 2, "sourceId", 3)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("MERGE_NEEDS_CONFIRM"))
                .andExpect(jsonPath("$.data.sourceStem").exists());
        postJson(BASE + "/merge", token, Map.of("targetId", 2, "sourceId", 3, "confirm", true))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.repeatCount").value(2))
                .andExpect(jsonPath("$.data.mergedFromId").value(3));
        assertThat(ids(body(getWith(BASE, token)))).containsExactlyInAnyOrder(2L, 1L);
        assertThat(body(getWith(BASE + "/stats", token)).at("/data/total").asInt()).isEqualTo(2);
        // 被合并的错题不出现在回收站，也不能单独恢复
        assertThat(body(getWith(BASE + "/trash", token)).get("data")).isEmpty();
        postJson(BASE + "/3/restore", token, Map.of()).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ALREADY_MERGED"));
    }

    @Test
    void mergingSameStemNeedsNoConfirmation() throws Exception {
        jdbc.update("""
                INSERT INTO wrong_question (id, student_id, subject_id, question_type, chapter, source, stem_snapshot,
                  recognize_status, repeat_count) VALUES (10, 1, 1, 'CHOICE', '一元二次方程', 'MANUAL', ' 方程 x² + 2x + 3 = 0 的根的情况是？', 1, 1)
                """);
        postJson(BASE + "/merge", studentToken(), Map.of("targetId", 1, "sourceId", 10))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.repeatCount").value(3));
    }

    @Test
    void cannotMergeWithItself() throws Exception {
        postJson(BASE + "/merge", studentToken(), Map.of("targetId", 1, "sourceId", 1))
                .andExpect(status().isBadRequest());
    }

    @Test
    void otherStudentsCannotTouchMyWrongQuestions() throws Exception {
        String other = registerUser("13500001111", "STUDENT");
        getWith(BASE + "/1", other).andExpect(status().isForbidden());
        putJson(BASE + "/1/reason", other, Map.of("wrongReason", "其他")).andExpect(status().isForbidden());
        putJson(BASE + "/1/knowledge-point", other, Map.of("kpId", 3)).andExpect(status().isForbidden());
        postJson(BASE + "/batch-delete", other, Map.of("ids", List.of(1))).andExpect(status().isForbidden());
        postJson(BASE + "/merge", other, Map.of("targetId", 1, "sourceId", 2, "confirm", true)).andExpect(status().isForbidden());
        // 不存在的 id 与别人的 id 返回完全相同（S7）
        String mine = body(getWith(BASE + "/1", other)).toString();
        String missing = body(getWith(BASE + "/999999", other)).toString();
        assertThat(mine).isEqualTo(missing);
        // 他自己的错题本是空的（E1 空状态）
        getWith(BASE, other).andExpect(jsonPath("$.data.total").value(0));
        getWith(BASE + "/stats", other).andExpect(jsonPath("$.data.total").value(0));
    }

    @Test
    void parentAndTeacherCannotUseStudentBook() throws Exception {
        getWith(BASE, parentToken()).andExpect(status().isForbidden());
        getWith(BASE, teacherToken()).andExpect(status().isForbidden());
    }
}
