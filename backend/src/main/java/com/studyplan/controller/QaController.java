package com.studyplan.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.multipart.MultipartFile;

import com.studyplan.common.ApiResponse;
import com.studyplan.common.BizException;
import com.studyplan.common.PageResult;
import com.studyplan.dto.QaDtos.AskRequest;
import com.studyplan.dto.QaDtos.QaView;
import com.studyplan.security.RequireRole;
import com.studyplan.security.Role;
import com.studyplan.security.UserContext;
import com.studyplan.service.QaService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

/** 学生提问 / 重发 / 历史；家长只读查看（没有任何写接口，决策 D2） */
@Tag(name = "AI 答疑", description = "UC-S-13 学生提问（AI 回答标注\"AI 生成，仅供参考\"）/ UC-P-07 家长只读查看")
@RestController
public class QaController {

    /** 拍题图片上限：手机原图压缩后一般不到 1MB，留 8MB 余量 */
    private static final long MAX_PHOTO_BYTES = 8L * 1024 * 1024;

    private final QaService qa;

    public QaController(QaService qa) {
        this.qa = qa;
    }

    @Operation(summary = "提问",
            description = "针对错题（wrongQuestionId）、题目（questionId）或知识点（kpId）提问，至少一个；askText 1~500 字（E1）；"
                    + "1 分钟超过 10 次 429 TOO_FREQUENT（E4）；含敏感内容 400 SENSITIVE_CONTENT（E3，记录为已拦截）；"
                    + "AI 超时或出错 503 AI_TIMEOUT，data.qaId 可用于重发（E2）")
    @PostMapping("/api/student/qa")
    @RequireRole(Role.STUDENT)
    public ApiResponse<QaView> ask(@Valid @RequestBody AskRequest req) {
        return ApiResponse.ok(qa.ask(UserContext.userId(), req));
    }

    @Operation(summary = "拍题提问", description = "上传题目图片，AI 先认题再分步讲思路；频率限制与文字提问相同")
    @PostMapping(value = "/api/student/qa/photo", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @RequireRole(Role.STUDENT)
    public ApiResponse<QaView> askPhoto(
            @RequestPart(value = "file", required = false) MultipartFile file,
            @RequestParam(value = "askText", required = false) String askText) {
        if (file == null || file.isEmpty()) {
            throw BizException.badRequest("请先选择要问的题目图片");
        }
        if (file.getSize() > MAX_PHOTO_BYTES) {
            throw BizException.badRequest("图片不能超过 " + (MAX_PHOTO_BYTES / 1024 / 1024) + " MB");
        }
        String name = file.getOriginalFilename() == null ? "" : file.getOriginalFilename().toLowerCase(java.util.Locale.ROOT);
        if (!(name.endsWith(".jpg") || name.endsWith(".jpeg") || name.endsWith(".png") || name.endsWith(".webp"))) {
            throw BizException.badRequest("只支持 jpg / png / webp 图片");
        }
        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (java.io.IOException e) {
            throw BizException.badRequest("图片读取失败，请重试");
        }
        return ApiResponse.ok(qa.askPhoto(UserContext.userId(), bytes, askText));
    }

    @Operation(summary = "重发", description = "对自己还没回答的提问重新请求 AI；已回答的直接返回")
    @PostMapping("/api/student/qa/{id}/retry")
    @RequireRole(Role.STUDENT)
    public ApiResponse<QaView> retry(@PathVariable Long id) {
        return ApiResponse.ok(qa.retry(UserContext.userId(), id));
    }

    @Operation(summary = "我的答疑记录", description = "新到旧；kpId 含下级知识点；不含被拦截的提问")
    @GetMapping("/api/student/qa")
    @RequireRole(Role.STUDENT)
    public ApiResponse<PageResult<QaView>> mine(
            @RequestParam(required = false) Long kpId,
            @RequestParam(defaultValue = "1") @Min(value = 1, message = "页码从 1 开始") long page,
            @RequestParam(defaultValue = "20") @Min(value = 1, message = "每页 1~50 条") @Max(value = 50, message = "每页 1~50 条") long size) {
        return ApiResponse.ok(qa.mine(UserContext.userId(), kpId, page, size));
    }

    @Operation(summary = "孩子的答疑记录（只读）",
            description = "UC-P-07：只能看已绑定的孩子（否则 403），孩子关闭了\"答疑记录\"可见范围返回 403 SCOPE_HIDDEN；只列已回答的；kpId 含下级知识点")
    @GetMapping("/api/parent/children/{studentId}/qa")
    @RequireRole(Role.PARENT)
    public ApiResponse<PageResult<QaView>> child(
            @PathVariable Long studentId,
            @RequestParam(required = false) Long kpId,
            @RequestParam(defaultValue = "1") @Min(value = 1, message = "页码从 1 开始") long page,
            @RequestParam(defaultValue = "20") @Min(value = 1, message = "每页 1~50 条") @Max(value = 50, message = "每页 1~50 条") long size) {
        return ApiResponse.ok(qa.childRecords(UserContext.userId(), studentId, kpId, page, size));
    }
}
