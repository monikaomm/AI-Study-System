package com.studyplan.controller;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.studyplan.ai.AiUnavailableException;
import com.studyplan.ai.PaperScanService;
import com.studyplan.common.ApiResponse;
import com.studyplan.common.BizException;
import com.studyplan.config.AppProperties;
import com.studyplan.dto.QuestionBankDtos;
import com.studyplan.dto.QuestionBankDtos.BankQuestion;
import com.studyplan.dto.QuestionBankDtos.QuestionInput;
import com.studyplan.security.RequireRole;
import com.studyplan.security.Role;
import com.studyplan.security.UserContext;
import com.studyplan.service.QuestionBankService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

/**
 * 整卷识别：老师拍一张试卷 → 模型切题 → 老师勾选 → 批量入库。
 * 识别本身不落库，避免把识别错的题直接塞进题库。
 */
@Tag(name = "教师端 · 整卷识别", description = "拍照导入试卷：整页识别成多道题，老师勾选后写入班级题库")
@RestController
@RequestMapping("/api/teacher/classes/{clazzId}/questions")
@RequireRole(Role.TEACHER)
public class TeacherPaperScanController {

    private final PaperScanService scan;
    private final QuestionBankService bank;
    private final AppProperties.Upload uploadCfg;

    public TeacherPaperScanController(PaperScanService scan, QuestionBankService bank, AppProperties props) {
        this.scan = scan;
        this.bank = bank;
        this.uploadCfg = props.getUpload();
    }

    @Operation(summary = "整卷识别", description = "上传一张试卷照片，返回识别出的题目草稿（不入库）")
    @PostMapping(value = "/paper-scan", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<QuestionBankDtos.ScanResponse> paperScan(@PathVariable Long clazzId,
                                                                @RequestPart("file") MultipartFile file) {
        // 仍然要求是本人班级，避免越权触发别人班的识别消耗
        bank.assertOwnedClass(UserContext.userId(), clazzId);
        if (file == null || file.isEmpty()) {
            throw BizException.badRequest("请先选择要识别的试卷图片");
        }
        if (file.getSize() > uploadCfg.getMaxFileBytes()) {
            throw BizException.badRequest("图片不能超过 " + (uploadCfg.getMaxFileBytes() / 1024 / 1024) + " MB");
        }
        String name = file.getOriginalFilename() == null ? "" : file.getOriginalFilename().toLowerCase(Locale.ROOT);
        if (!(name.endsWith(".jpg") || name.endsWith(".jpeg") || name.endsWith(".png") || name.endsWith(".webp"))) {
            throw BizException.badRequest("只支持 jpg / png / webp 图片");
        }
        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException e) {
            throw BizException.badRequest("图片读取失败，请重试");
        }
        PaperScanService.ScanResult result;
        try {
            result = scan.scan(bytes, file.getOriginalFilename());
        } catch (AiUnavailableException e) {
            throw new BizException(org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE,
                    "AI_UNAVAILABLE", e.getMessage());
        }
        List<QuestionBankDtos.ScanDraft> drafts = new ArrayList<>();
        for (PaperScanService.DraftQuestion q : result.questions()) {
            drafts.add(new QuestionBankDtos.ScanDraft(q.stem(), q.options(), q.answer(), q.analysis(),
                    q.type(), q.kpName()));
        }
        return ApiResponse.ok(new QuestionBankDtos.ScanResponse(drafts, result.notice()));
    }

    @Operation(summary = "勾选后批量入库", description = "把老师确认过的题目一次写入班级题库，返回新建的题目")
    @PostMapping("/batch")
    public ApiResponse<List<BankQuestion>> batch(@PathVariable Long clazzId,
                                                 @Valid @RequestBody List<@Valid QuestionInput> items) {
        if (items == null || items.isEmpty()) {
            throw BizException.badRequest("请至少选择一道题");
        }
        if (items.size() > 30) {
            throw BizException.badRequest("一次最多导入 30 道题");
        }
        return ApiResponse.ok(bank.createBatch(UserContext.userId(), clazzId, items));
    }
}
