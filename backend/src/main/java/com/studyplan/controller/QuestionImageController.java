package com.studyplan.controller;

import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.studyplan.security.UserContext;
import com.studyplan.service.QuestionImageService;

import io.swagger.v3.oas.annotations.Operation;

@RestController
@RequestMapping(QuestionImageService.PATH)
public class QuestionImageController {
    private final QuestionImageService questionImages;

    public QuestionImageController(QuestionImageService questionImages) {
        this.questionImages = questionImages;
    }

    @Operation(summary = "读取有权查看的题目配图")
    @GetMapping("/{id}")
    public ResponseEntity<byte[]> get(@PathVariable Long id) {
        QuestionImageService.Image image = questionImages.read(UserContext.get(), id);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(image.type().mime))
                .cacheControl(CacheControl.noStore())
                .header("X-Content-Type-Options", "nosniff")
                .body(image.bytes());
    }
}
