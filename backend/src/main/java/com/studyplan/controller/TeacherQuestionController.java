package com.studyplan.controller;

import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.studyplan.common.ApiResponse;
import com.studyplan.common.PageResult;
import com.studyplan.dto.QuestionBankDtos;
import com.studyplan.dto.QuestionBankDtos.BankQuestion;
import com.studyplan.dto.QuestionBankDtos.ImportResult;
import com.studyplan.dto.QuestionBankDtos.QuestionInput;
import com.studyplan.security.RequireRole;
import com.studyplan.security.Role;
import com.studyplan.security.UserContext;
import com.studyplan.service.QuestionBankService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;

@Tag(name = "教师端 · 班级题库",
        description = "UC-T-09 班级专属题库 / UC-T-10 上传题目。只能操作本人班级，否则 403；管理员审核为 P2，新题先\"未审核可用\"")
@RestController
@RequestMapping("/api/teacher/classes/{clazzId}/questions")
@RequireRole(Role.TEACHER)
public class TeacherQuestionController {

    private final QuestionBankService bank;

    public TeacherQuestionController(QuestionBankService bank) {
        this.bank = bank;
    }

    @Operation(summary = "班级题库", description = "scope=CLASS 只看本班自建（默认），ALL 看本班可用的全部题（公共题 + 本班题）；kpId 含下级知识点")
    @GetMapping
    public ApiResponse<PageResult<BankQuestion>> list(
            @PathVariable Long clazzId,
            @RequestParam(defaultValue = "CLASS") @Pattern(regexp = "^(CLASS|ALL)$", message = "范围不正确") String scope,
            @RequestParam(required = false) Long subjectId,
            @RequestParam(required = false) Long kpId,
            @RequestParam(required = false)
            @Pattern(regexp = QuestionBankDtos.TYPE_REGEX, message = "题型不正确") String type,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "1") @Min(value = 1, message = "页码从 1 开始") long page,
            @RequestParam(defaultValue = "20")
            @Min(value = 1, message = "每页 1~50 条") @Max(value = 50, message = "每页 1~50 条") long size) {
        return ApiResponse.ok(bank.list(UserContext.userId(), clazzId, scope, subjectId, kpId, type, keyword, page, size));
    }

    @Operation(summary = "录入一道题",
            description = "必填：知识点、题型、难度、题干、答案（E1）；选择题 2~6 个选项，答案填字母。"
                    + "题干与已有题相同返回 409 DUPLICATE_STEM，确认后带 confirmDuplicate=true 重试（E3）")
    @PostMapping
    public ApiResponse<BankQuestion> create(@PathVariable Long clazzId, @Valid @RequestBody QuestionInput req) {
        return ApiResponse.ok(bank.create(UserContext.userId(), clazzId, req));
    }

    @Operation(summary = "修改本班自建题",
            description = "公共题与别班的题 403；已被试卷使用的题改题型 / 题干 / 选项 / 答案返回 409 QUESTION_IN_USE")
    @PutMapping("/{id}")
    public ApiResponse<BankQuestion> update(@PathVariable Long clazzId, @PathVariable Long id,
                                            @Valid @RequestBody QuestionInput req) {
        return ApiResponse.ok(bank.update(UserContext.userId(), clazzId, id, req));
    }

    @Operation(summary = "删除本班自建题", description = "逻辑删除：已组进的试卷不受影响，之后不再被组卷和练习抽到")
    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable Long clazzId, @PathVariable Long id) {
        bank.delete(UserContext.userId(), clazzId, id);
        return ApiResponse.ok();
    }

    @Operation(summary = "批量导入（CSV）",
            description = "表头：题型,知识点,难度,题干,选项A~选项F,答案,解析（选项与解析可省略），最多 1000 行、2MB；UTF-8 或 Excel 默认的 GBK 均可。"
                    + "任一行不合格整批不导入，返回 400 IMPORT_INVALID（data 为 [{row, message}]）；"
                    + "有疑似重复返回 409 IMPORT_DUPLICATES（data 为行号），确认后带 confirm=true 重试")
    @PostMapping("/import")
    public ApiResponse<ImportResult> importCsv(@PathVariable Long clazzId,
                                               @RequestParam(required = false) Long subjectId,
                                               @RequestParam(defaultValue = "false") boolean confirm,
                                               @RequestPart(value = "file", required = false) MultipartFile file) {
        return ApiResponse.ok(bank.importCsv(UserContext.userId(), clazzId, subjectId, file, confirm));
    }
}
