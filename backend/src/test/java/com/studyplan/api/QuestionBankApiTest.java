package com.studyplan.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.ResultActions;

import com.fasterxml.jackson.databind.JsonNode;
import com.studyplan.support.ApiTestBase;

/**
 * UC-T-09 班级专属题库 / UC-T-10 上传题目。
 * seed.sql：教师 2 的班级 1（数学）；数学知识点 1~8（一元二次方程 / 根的判别式 / 韦达定理 / 全等三角形 …），
 * 题 1 题干「方程 x² - 5x + 6 = 0 的两根之和是多少？」。
 */
class QuestionBankApiTest extends ApiTestBase {

    private static final String BASE = "/api/teacher/classes/1/questions";
    private static final String HEADER = "题型,知识点,难度,题干,选项A,选项B,选项C,选项D,答案,解析\n";

    private static Map<String, Object> choice(String stem, String answer) {
        Map<String, Object> m = new HashMap<>();
        m.put("kpId", 2);
        m.put("type", "CHOICE");
        m.put("difficulty", 3);
        m.put("stem", stem);
        m.put("options", List.of("有两个不相等实根", "有两个相等实根", "无实根", "无法判断"));
        m.put("answer", answer);
        m.put("analysis", "看判别式。");
        return m;
    }

    private static Map<String, Object> with(Map<String, Object> base, String key, Object value) {
        Map<String, Object> m = new HashMap<>(base);
        m.put(key, value);
        return m;
    }

    private ResultActions upload(String token, String name, byte[] bytes, String query) throws Exception {
        return mvc.perform(auth(multipart(BASE + "/import" + query)
                .file(new MockMultipartFile("file", name, "text/csv", bytes)), token));
    }

    private static byte[] utf8Bom(String text) {
        byte[] body = text.getBytes(StandardCharsets.UTF_8);
        byte[] out = new byte[body.length + 3];
        out[0] = (byte) 0xEF;
        out[1] = (byte) 0xBB;
        out[2] = (byte) 0xBF;
        System.arraycopy(body, 0, out, 3, body.length);
        return out;
    }

    private int classQuestions() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM question WHERE source = 'CLASS' AND clazz_id = 1 AND deleted_at IS NULL",
                Integer.class);
    }

    @Test
    void createChoiceQuestionNormalisesOptionsAndAnswer() throws Exception {
        String t = teacherToken();
        JsonNode q = body(postJson(BASE, t, choice("x² + 4x + 5 = 0 的根的情况？", " c "))
                .andExpect(status().isOk())).get("data");
        assertThat(q.get("answer").asText()).isEqualTo("C");
        assertThat(q.get("options").get(0).asText()).isEqualTo("A. 有两个不相等实根");
        assertThat(q.get("source").asText()).isEqualTo("CLASS");
        assertThat(q.get("mine").asBoolean()).isTrue();
        assertThat(q.get("chapter").asText()).isEqualTo("一元二次方程");
        assertThat(q.get("kpName").asText()).isEqualTo("根的判别式");
        long id = q.get("id").asLong();
        // 主知识点关联 + 一条待审核记录（管理员审核为 P2），题目照常可用
        assertThat(jdbc.queryForObject("SELECT kp_id FROM question_kp WHERE question_id = ? AND is_primary = 1", Long.class, id))
                .isEqualTo(2L);
        assertThat(jdbc.queryForObject("SELECT status FROM question_audit WHERE question_id = ?", String.class, id))
                .isEqualTo("PENDING");
        assertThat(jdbc.queryForObject("SELECT audit_status FROM question WHERE id = ?", Integer.class, id)).isEqualTo(1);
        // 本班自建列表里能看到；"全部可用"里本班题排在前面
        getWith(BASE, t).andExpect(jsonPath("$.data.records[0].id").value(id));
        int usable = jdbc.queryForObject("SELECT COUNT(*) FROM question WHERE deleted_at IS NULL AND "
                + "((source = 'PUBLIC' AND audit_status IN (1, 2)) OR (source = 'CLASS' AND clazz_id = 1))", Integer.class);
        JsonNode all = body(getWith(BASE + "?scope=ALL&size=50", t)).get("data");
        assertThat(all.get("total").asInt()).isEqualTo(usable);
        assertThat(all.get("records").get(0).get("source").asText()).isEqualTo("CLASS");
    }

    @Test
    void requiredFieldsAndAnswerFormatAreChecked() throws Exception {
        String t = teacherToken();
        Map<String, Object> ok = choice("新题：x² = 4 的根？", "A");
        postJson(BASE, t, with(ok, "stem", "  ")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("请填写题干"));
        postJson(BASE, t, with(ok, "answer", "")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("请填写答案"));
        postJson(BASE, t, with(ok, "answer", "AB")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("单选题答案只能是一个字母"));
        postJson(BASE, t, with(ok, "answer", "E")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("答案只能是 A~D 中的字母"));
        postJson(BASE, t, with(with(ok, "type", "MULTI"), "answer", "B")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("多选题答案至少两个字母"));
        postJson(BASE, t, with(ok, "options", List.of("只有一个"))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("选择题需要 2~6 个选项"));
        postJson(BASE, t, with(ok, "difficulty", 6)).andExpect(status().isBadRequest());
        // 语文知识点放进数学班
        postJson(BASE, t, with(ok, "kpId", 10)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("知识点不属于本班科目"));
        // 多选：答案里的分隔符与大小写不影响
        postJson(BASE, t, with(with(ok, "type", "MULTI"), "answer", "a、c")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.answer").value("AC"));
        // 填空题不需要选项，给了也不保存
        postJson(BASE, t, with(with(with(ok, "type", "FILL"), "stem", "3² = ____"), "answer", "9"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.options").isEmpty());
    }

    @Test
    void duplicateStemNeedsConfirmation() throws Exception {
        String t = teacherToken();
        Map<String, Object> dup = choice("方程 x²-5x+6=0 的两根之和是多少？", "A"); // 与题 1 只差空格
        postJson(BASE, t, dup).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DUPLICATE_STEM"))
                .andExpect(jsonPath("$.data.questionId").value(1));
        int before = classQuestions();
        postJson(BASE, t, with(dup, "confirmDuplicate", true)).andExpect(status().isOk());
        assertThat(classQuestions()).isEqualTo(before + 1);
    }

    @Test
    void onlyTheClassTeacherCanUseTheBank() throws Exception {
        String other = registerUser("13522223333", "TEACHER");
        getWith(BASE, other).andExpect(status().isForbidden());
        postJson(BASE, other, choice("别人的题", "A")).andExpect(status().isForbidden());
        getWith(BASE, studentToken()).andExpect(status().isForbidden());
        getWith(BASE, parentToken()).andExpect(status().isForbidden());
    }

    @Test
    void editAndDeleteOwnQuestionButNotPublicOnes() throws Exception {
        String t = teacherToken();
        long id = body(postJson(BASE, t, choice("x² - 9 = 0 的正根？", "A"))).at("/data/id").asLong();
        putJson(BASE + "/" + id, t, with(with(choice("x² - 9 = 0 的正根是？", "A"), "difficulty", 2), "kpId", 3))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.difficulty").value(2))
                .andExpect(jsonPath("$.data.kpName").value("韦达定理"));
        assertThat(jdbc.queryForObject("SELECT kp_id FROM question_kp WHERE question_id = ?", Long.class, id)).isEqualTo(3L);
        // 公共题只读
        putJson(BASE + "/1", t, choice("改公共题", "A")).andExpect(status().isForbidden());
        mvc.perform(auth(delete(BASE + "/1"), t)).andExpect(status().isForbidden());

        // 组进试卷之后，题干 / 答案不能再改，解析和难度可以
        jdbc.update("INSERT INTO paper_question (paper_id, question_id, seq, score) VALUES (1, ?, 99, 5)", id);
        putJson(BASE + "/" + id, t, choice("x² - 9 = 0 的正根是？", "B")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("QUESTION_IN_USE"));
        putJson(BASE + "/" + id, t, with(choice("x² - 9 = 0 的正根是？", "A"), "analysis", "开平方。"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.inUse").value(true));

        mvc.perform(auth(delete(BASE + "/" + id), t)).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT deleted_at IS NOT NULL FROM question WHERE id = ?", Boolean.class, id)).isTrue();
        getWith(BASE, t).andExpect(jsonPath("$.data.records[?(@.id == " + id + ")]").isEmpty());
        mvc.perform(auth(delete(BASE + "/" + id), t)).andExpect(status().isForbidden());
    }

    @Test
    void classQuestionIsPractisedByClassStudentsOnly() throws Exception {
        String t = teacherToken();
        postJson(BASE, t, with(choice("班级题：x² = 1 的根？", "A"), "kpId", 8)).andExpect(status().isOk());
        // 学生 1 在班里：按"斜率与截距"练习能抽到这道班级题
        JsonNode paper = body(postJson("/api/student/practice", studentToken(),
                Map.of("subjectId", 1, "kpId", 8, "count", 50, "allowFewer", true))).get("data");
        assertThat(paper.get("questions").findValuesAsText("stem")).contains("班级题：x² = 1 的根？");
        // 不在班里的学生抽不到
        String outsider = registerUser("13533334444", "STUDENT");
        JsonNode p2 = body(postJson("/api/student/practice", outsider,
                Map.of("subjectId", 1, "kpId", 8, "count", 50, "allowFewer", true))).get("data");
        assertThat(p2.get("questions").findValuesAsText("stem")).doesNotContain("班级题：x² = 1 的根？");
    }

    // ------------------------------------------------------------------ 批量导入

    @Test
    void importValidRowsInUtf8AndGbk() throws Exception {
        String t = teacherToken();
        int before = classQuestions();
        String csv = HEADER
                + "单选,根的判别式,2,\"x² + x + 1 = 0 的根的情况，正确的是？\",有两个不相等实根,有两个相等实根,无实根,无法判断,C,Δ < 0\n"
                + "多选,韦达定理,3,下列方程两根之和为 3 的是？,x² - 3x + 2 = 0,x² + 3x + 2 = 0,x² - 3x - 4 = 0,x² - 4 = 0,AC,\n"
                + "填空,一次函数,1,y = 2x + 1 的斜率是 ____。,,,,,2,\n"
                + ",,,,,,,,,\n"; // 末尾空行忽略
        upload(t, "bank.csv", utf8Bom(csv), "").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.imported").value(3))
                .andExpect(jsonPath("$.data.duplicateRows").isEmpty());
        assertThat(classQuestions()).isEqualTo(before + 3);

        // Excel 中文版另存的 CSV 是 GBK 编码
        String gbk = HEADER + "主观,全等三角形,4,证明两个三角形全等（自拟条件）。,,,,,写出 SAS 即可,\n";
        upload(t, "excel.csv", gbk.getBytes(Charset.forName("GB18030")), "").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.imported").value(1));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM question WHERE stem = '证明两个三角形全等（自拟条件）。'", Integer.class))
                .isEqualTo(1);
    }

    @Test
    void anyBadRowRejectsTheWholeFileWithLineNumbers() throws Exception {
        String t = teacherToken();
        int before = classQuestions();
        String csv = HEADER
                + "单选,根的判别式,2,好的一行,甲,乙,,,A,\n"
                + "单选,根的判别式,2,,甲,乙,,,A,\n"           // 第 3 行：缺题干
                + "单选,不存在的知识点,2,题干,甲,乙,,,A,\n"     // 第 4 行：知识点不存在
                + "判断,根的判别式,2,题干2,甲,乙,,,A,\n"        // 第 5 行：题型不认识
                + "单选,根的判别式,9,题干3,甲,乙,,,A,\n"        // 第 6 行：难度
                + "单选,根的判别式,2,题干4,甲,乙,,,C,\n";       // 第 7 行：答案超出选项
        JsonNode r = body(upload(t, "bad.csv", csv.getBytes(StandardCharsets.UTF_8), "")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("IMPORT_INVALID")));
        assertThat(r.get("data").findValues("row").stream().map(JsonNode::asInt).toList()).containsExactly(3, 4, 5, 6, 7);
        assertThat(r.get("data").get(0).get("message").asText()).isEqualTo("题干不能为空");
        assertThat(r.get("data").get(1).get("message").asText()).contains("不存在的知识点");
        assertThat(classQuestions()).isEqualTo(before); // 整批没有导入
    }

    @Test
    void headerAndFileFormatErrors() throws Exception {
        String t = teacherToken();
        upload(t, "bank.xlsx", new byte[] {1, 2, 3}, "").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("IMPORT_FORMAT"));
        upload(t, "bank.csv", "题目,答案\n1+1,2\n".getBytes(StandardCharsets.UTF_8), "")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("IMPORT_INVALID"))
                .andExpect(jsonPath("$.data[0].row").value(1));
        // 0 行：只有表头
        upload(t, "empty.csv", HEADER.getBytes(StandardCharsets.UTF_8), "").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("文件里没有题目"));
        mvc.perform(auth(multipart(BASE + "/import"), t)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("请选择要导入的文件"));
    }

    @Test
    void importOneThousandRowsButNotMore() throws Exception {
        String t = teacherToken();
        StringBuilder csv = new StringBuilder(HEADER);
        for (int i = 1; i <= 1001; i++) {
            csv.append("填空,一次函数,1,第 ").append(i).append(" 题：y = ").append(i).append("x 的斜率是 ____。,,,,,")
                    .append(i).append(",\n");
        }
        upload(t, "1001.csv", csv.toString().getBytes(StandardCharsets.UTF_8), "").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("一次最多导入 1000 道题，请拆成几个文件"));

        List<String> lines = new ArrayList<>(List.of(csv.toString().split("\n")));
        String thousand = String.join("\n", lines.subList(0, 1001)) + "\n"; // 表头 + 1000 行
        int before = classQuestions();
        upload(t, "1000.csv", thousand.getBytes(StandardCharsets.UTF_8), "").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.imported").value(1000));
        assertThat(classQuestions()).isEqualTo(before + 1000);

        String one = HEADER + "填空,一次函数,1,只有一行的文件,,,,,1,\n";
        upload(t, "1.csv", one.getBytes(StandardCharsets.UTF_8), "").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.imported").value(1));
    }

    @Test
    void duplicateRowsNeedConfirmation() throws Exception {
        String t = teacherToken();
        String csv = HEADER
                + "单选,韦达定理,2,方程 x² - 5x + 6 = 0 的两根之和是多少？,5,6,-5,1,A,\n" // 与题 1 相同
                + "填空,一次函数,1,全新的一道题,,,,,1,\n"
                + "填空,一次函数,1,全新的一道题,,,,,1,\n";                                // 与上一行相同
        int before = classQuestions();
        upload(t, "dup.csv", csv.getBytes(StandardCharsets.UTF_8), "").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("IMPORT_DUPLICATES"))
                .andExpect(jsonPath("$.data[0]").value(2))
                .andExpect(jsonPath("$.data[1]").value(4));
        assertThat(classQuestions()).isEqualTo(before);
        upload(t, "dup.csv", csv.getBytes(StandardCharsets.UTF_8), "?confirm=true").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.imported").value(3));
        assertThat(classQuestions()).isEqualTo(before + 3);
    }
}
