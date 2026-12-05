package com.studyplan.dto;

import java.time.LocalDateTime;
import java.util.List;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** 班级专属题库 / 上传题目（UC-T-09 / UC-T-10） */
public final class QuestionBankDtos {

    private QuestionBankDtos() {
    }

    public static final String TYPE_REGEX = "^(CHOICE|MULTI|FILL|SUBJECTIVE)$";

    /**
     * 录入 / 修改一道题。options 只填选项内容（不带 "A." 前缀，保存时按顺序补上），选择题 2~6 个；
     * answer：单选一个字母、多选两个及以上字母（如 "AC"）、填空为标准答案、主观题为参考答案。
     * confirmDuplicate：题干与已有题目相同时先返回 409 DUPLICATE_STEM，确认后带 true 重试（E3）。
     */
    /** 整卷识别返回的一道题（未入库，等老师确认）；pageNo/no 是卷面上的页码与题号 */
    public record ScanDraft(String stem, List<String> options, String answer, String analysis,
                            String type, String kpName, Integer pageNo, String no, List<String> warnings) {
    }

    /** 阅读材料：阅读理解的题离开文章没法做，单独给出来供老师对照 */
    public record ScanMaterial(String title, Integer pageFrom, Integer pageTo, String text) {
    }

    /** 上传的第 index 张图对应卷面第 pageNo 页，kind 是 passage / questions / mixed */
    public record ScanPage(int index, Integer pageNo, String kind) {
    }

    /** notice 非空时给老师一句提示（例如"没识别出题目"） */
    public record ScanResponse(List<ScanPage> pages, List<ScanMaterial> materials,
                               List<ScanDraft> questions, String notice) {
    }

    public record QuestionInput(
            @NotNull(message = "请选择知识点") Long kpId,
            @NotBlank(message = "请选择题型") @Pattern(regexp = TYPE_REGEX, message = "题型不正确") String type,
            @NotNull(message = "请选择难度") @Min(value = 1, message = "难度为 1~5") @Max(value = 5, message = "难度为 1~5") Integer difficulty,
            @NotBlank(message = "请填写题干") @Size(max = 2000, message = "题干不能超过 2000 字") String stem,
            @Size(max = 6, message = "选项最多 6 个") List<@Size(max = 100, message = "每个选项不能超过 100 字") String> options,
            @NotBlank(message = "请填写答案") @Size(max = 500, message = "答案不能超过 500 字") String answer,
            @Size(max = 2000, message = "解析不能超过 2000 字") String analysis,
            boolean confirmDuplicate,
            @Pattern(regexp = "^[a-zA-Z0-9_-]{1,64}$", message = "题目配图字段名不正确") String imagePart) {

        public QuestionInput(Long kpId, String type, Integer difficulty, String stem, List<String> options,
                             String answer, String analysis, boolean confirmDuplicate) {
            this(kpId, type, difficulty, stem, options, answer, analysis, confirmDuplicate, null);
        }
    }

    /**
     * 题库里的一道题。mine=true 表示本班自建（可改、可删）；公共题只读。
     * auditStatus：1 未审核可用 / 2 审核通过 / 0 审核拒绝（管理员审核为 P2，目前新题都是 1）。
     */
    public record BankQuestion(Long id, Long subjectId, String subjectName, Long kpId, String kpName, String chapter,
                               String type, int difficulty, String stem, String imageUrl, List<String> options, String answer,
                               String analysis, String source, boolean mine, int auditStatus, boolean inUse,
                               LocalDateTime createTime) {
    }

    /** 题干相同的已有题（409 DUPLICATE_STEM 的 data） */
    public record DuplicateHint(Long questionId, String stem) {
    }

    /** 批量导入的问题行：row 为文件里的行号（第 1 行是表头） */
    public record RowError(int row, String message) {
    }

    /** imported：导入条数；duplicateRows：确认后仍导入的疑似重复行 */
    public record ImportResult(int imported, List<Integer> duplicateRows) {
    }
}
