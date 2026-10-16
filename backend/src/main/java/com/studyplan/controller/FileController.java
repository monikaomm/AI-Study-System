package com.studyplan.controller;

import java.io.IOException;
import java.time.Duration;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.studyplan.common.BizException;
import com.studyplan.entity.FileRecord;
import com.studyplan.mapper.FileRecordMapper;
import com.studyplan.security.UserContext;
import com.studyplan.service.FileStorageService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * 读取图片：只有上传者本人能读（S5 学生访问他人错题图片 → 403）。
 * 需要带 Authorization 头，所以前端不能直接把地址放进 &lt;img src&gt;，要用 fetch 取回 blob 再显示。
 */
@Tag(name = "文件")
@RestController
@RequestMapping("/api/files")
public class FileController {

    private final FileRecordMapper fileMapper;
    private final FileStorageService storage;

    public FileController(FileRecordMapper fileMapper, FileStorageService storage) {
        this.fileMapper = fileMapper;
        this.storage = storage;
    }

    @Operation(summary = "读取图片（仅本人）")
    @GetMapping("/{id}")
    public ResponseEntity<byte[]> get(@PathVariable Long id) {
        FileRecord fr = fileMapper.selectById(id);
        if (fr == null || !fr.getOwnerId().equals(UserContext.userId())) {
            throw BizException.forbidden();
        }
        byte[] bytes;
        try {
            bytes = storage.read(fr.getUrl());
        } catch (IOException e) {
            throw new BizException(HttpStatus.NOT_FOUND, "FILE_MISSING", "原图文件已丢失");
        }
        MediaType type = fr.getMimeType() == null ? MediaType.APPLICATION_OCTET_STREAM : MediaType.parseMediaType(fr.getMimeType());
        return ResponseEntity.ok()
                .contentType(type)
                .cacheControl(CacheControl.maxAge(Duration.ofHours(1)).cachePrivate())
                .header("X-Content-Type-Options", "nosniff")
                .body(bytes);
    }
}
