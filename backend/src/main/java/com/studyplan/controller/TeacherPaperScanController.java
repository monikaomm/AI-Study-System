package com.studyplan.controller;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.springframework.http.MediaType;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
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
import com.studyplan.service.AiConfigService;
import com.studyplan.service.QuestionBankService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * 整卷识别：老师拍一张试卷 → 模型切题 → 老师勾选 → 批量入库。
 * 识别本身不落库，避免把识别错的题直接塞进题库。
 */
@Tag(name = "教师端 · 整卷识别", description = "拍照导入试卷：整页识别成多道题，老师勾选后写入班级题库")
@RestController
@RequestMapping("/api/teacher/classes/{clazzId}/questions")
@RequireRole(Role.TEACHER)
public class TeacherPaperScanController {

    /** 一次最多几页：再多就该分两次识别了 */
    private static final int MAX_IMAGES = 8;
    private static final int MAX_BATCH = 30;

    private final PaperScanService scan;
    private final QuestionBankService bank;
    private final AiConfigService aiConfig;
    private final AppProperties.Upload uploadCfg;

    public TeacherPaperScanController(PaperScanService scan, QuestionBankService bank,
                                      AiConfigService aiConfig, AppProperties props) {
        this.scan = scan;
        this.bank = bank;
        this.aiConfig = aiConfig;
        this.uploadCfg = props.getUpload();
    }

    @Operation(summary = "整卷识别", description = "一次上传多页试卷照片（顺序可以乱），返回页序、文章与题目草稿（不入库）")
    @PostMapping(value = "/paper-scan", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<QuestionBankDtos.ScanResponse> paperScan(
            @PathVariable Long clazzId,
            @RequestPart(value = "files", required = false) List<MultipartFile> files,
            @RequestPart(value = "file", required = false) MultipartFile file) {
        // 仍然要求是本人班级，避免越权触发别人班的识别消耗
        bank.assertOwnedClass(UserContext.userId(), clazzId);

        List<MultipartFile> all = new ArrayList<>();
        if (files != null) {
            all.addAll(files);
        }
        if (file != null && !file.isEmpty()) {
            all.add(file);
        }
        all.removeIf(f -> f == null || f.isEmpty());
        if (all.isEmpty()) {
            throw BizException.badRequest("请先选择要识别的试卷图片");
        }
        if (all.size() > MAX_IMAGES) {
            throw BizException.badRequest("一次最多识别 " + MAX_IMAGES + " 页");
        }

        List<byte[]> images = new ArrayList<>();
        List<String> names = new ArrayList<>();
        for (MultipartFile f : all) {
            if (f.getSize() > uploadCfg.getMaxFileBytes()) {
                throw BizException.badRequest("单张图片不能超过 " + (uploadCfg.getMaxFileBytes() / 1024 / 1024) + " MB");
            }
            String name = f.getOriginalFilename() == null ? "" : f.getOriginalFilename().toLowerCase(Locale.ROOT);
            if (!(name.endsWith(".jpg") || name.endsWith(".jpeg") || name.endsWith(".png") || name.endsWith(".webp"))) {
                throw BizException.badRequest("只支持 jpg / png / webp 图片");
            }
            try {
                images.add(f.getBytes());
                names.add(f.getOriginalFilename());
            } catch (IOException e) {
                throw BizException.badRequest("图片读取失败，请重试");
            }
        }

        // 老师自带 key 就用他自己的额度；没配就走全局
        var target = aiConfig.target(UserContext.userId());
        PaperScanService.ScanOptions options = target == null
                ? PaperScanService.ScanOptions.DEFAULT
                : new PaperScanService.ScanOptions(target.getEndpoint(), target.getApiKey(),
                        target.getModel(), target.getVisionModel());
        PaperScanService.ScanResult result;
        try {
            result = scan.scan(images, names, options);
        } catch (AiUnavailableException e) {
            throw new BizException(org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE,
                    "AI_UNAVAILABLE", e.getMessage());
        }

        List<QuestionBankDtos.ScanDraft> drafts = new ArrayList<>();
        for (PaperScanService.DraftQuestion q : result.questions()) {
            drafts.add(new QuestionBankDtos.ScanDraft(q.stem(), q.options(), q.answer(), q.analysis(),
                    q.type(), q.kpName(), q.pageNo(), q.no(),
                    q.warnings() == null ? List.of() : q.warnings()));
        }
        List<QuestionBankDtos.ScanMaterial> materials = new ArrayList<>();
        for (PaperScanService.Material m : result.materials()) {
            materials.add(new QuestionBankDtos.ScanMaterial(m.title(), m.pageFrom(), m.pageTo(), m.text()));
        }
        List<QuestionBankDtos.ScanPage> pages = new ArrayList<>();
        for (PaperScanService.PageInfo p : result.pages()) {
            pages.add(new QuestionBankDtos.ScanPage(p.index(), p.pageNo(), p.kind()));
        }
        return ApiResponse.ok(new QuestionBankDtos.ScanResponse(pages, materials, drafts, result.notice()));
    }

    @Operation(summary = "勾选后批量入库", description = "把老师确认过的题目一次写入班级题库，返回新建的题目")
    @PostMapping(value = "/batch", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ApiResponse<List<BankQuestion>> batch(
            @PathVariable Long clazzId,
            @RequestBody @NotEmpty(message = "请至少选择一道题") @Size(max = MAX_BATCH, message = "一次最多导入 30 道题")
            List<@NotNull @Valid QuestionInput> items) {
        return ApiResponse.ok(bank.createBatch(UserContext.userId(), clazzId, items));
    }

    @Operation(summary = "勾选后批量入库（含题目配图）",
            description = "items 为 JSON 题目数组。每道题可通过 imagePart 指定一个配图字段名，文件按该字段名上传。")
    @PostMapping(value = "/batch", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<List<BankQuestion>> batchWithImages(
            @PathVariable Long clazzId,
            @RequestPart("items") @NotEmpty(message = "请至少选择一道题") @Size(max = MAX_BATCH, message = "一次最多导入 30 道题")
            List<@NotNull @Valid QuestionInput> items,
            @RequestParam MultiValueMap<String, MultipartFile> files) {
        MultiValueMap<String, MultipartFile> images = new LinkedMultiValueMap<>(files);
        images.remove("items");
        return ApiResponse.ok(bank.createBatch(UserContext.userId(), clazzId, items, images));
    }
}
