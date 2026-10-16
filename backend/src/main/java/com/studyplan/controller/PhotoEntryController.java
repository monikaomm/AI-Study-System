package com.studyplan.controller;

import java.util.List;

import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.studyplan.common.ApiResponse;
import com.studyplan.dto.PhotoDtos.ConfirmRequest;
import com.studyplan.dto.PhotoDtos.DraftView;
import com.studyplan.dto.PhotoDtos.UploadResult;
import com.studyplan.dto.WrongBookDtos.WrongDetail;
import com.studyplan.security.RequireRole;
import com.studyplan.security.Role;
import com.studyplan.security.UserContext;
import com.studyplan.service.PhotoEntryService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

@Tag(name = "拍照录题", description = "UC-S-05：上传 → 识别（Mock OCR）→ 核对 → 确认入错题本")
@RestController
@RequestMapping("/api/student/photo-entries")
@RequireRole(Role.STUDENT)
public class PhotoEntryController {

    private final PhotoEntryService photoEntryService;

    public PhotoEntryController(PhotoEntryService photoEntryService) {
        this.photoEntryService = photoEntryService;
    }

    @Operation(summary = "上传错题照片并识别",
            description = "表单字段 files，1~9 张，每张 ≤10MB，jpg/png/webp。每张生成一条待确认草稿（未确认不进错题本）。"
                    + "Mock OCR：文件名含 blur 模拟未识别、含 timeout 模拟服务不可用、含 sample-1~4 固定返回某道预置题")
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<UploadResult> upload(@RequestParam(value = "files", required = false) List<MultipartFile> files) {
        return ApiResponse.ok(photoEntryService.upload(UserContext.userId(), files));
    }

    @Operation(summary = "待确认的识别草稿")
    @GetMapping("/drafts")
    public ApiResponse<List<DraftView>> drafts() {
        return ApiResponse.ok(photoEntryService.drafts(UserContext.userId()));
    }

    @Operation(summary = "确认入错题本", description = "可修改题干 / 科目 / 知识点 / 答案；带 mergeIntoId 则并入已有错题")
    @PostMapping("/drafts/{id}/confirm")
    public ApiResponse<WrongDetail> confirm(@PathVariable Long id, @Valid @RequestBody ConfirmRequest req) {
        return ApiResponse.ok(photoEntryService.confirm(UserContext.userId(), id, req));
    }

    @Operation(summary = "放弃草稿")
    @DeleteMapping("/drafts/{id}")
    public ApiResponse<Void> discard(@PathVariable Long id) {
        photoEntryService.discard(UserContext.userId(), id);
        return ApiResponse.ok();
    }
}
