package com.studyplan.controller;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.studyplan.common.ApiResponse;
import com.studyplan.service.CatalogService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/** 科目与知识点字典，任何已登录角色可读。 */
@Tag(name = "字典")
@RestController
@RequestMapping("/api/catalog")
public class CatalogController {

    public record SubjectView(Long id, String name, String gradeRange) {
    }

    public record KnowledgePointView(Long id, Long parentId, String name, Integer level) {
    }

    private final CatalogService catalogService;

    public CatalogController(CatalogService catalogService) {
        this.catalogService = catalogService;
    }

    @Operation(summary = "科目列表")
    @GetMapping("/subjects")
    public ApiResponse<List<SubjectView>> subjects() {
        return ApiResponse.ok(catalogService.subjects().stream()
                .map(s -> new SubjectView(s.getId(), s.getName(), s.getGradeRange())).toList());
    }

    @Operation(summary = "某科目的知识点", description = "扁平列表，按 parentId 组装成树；level 1 章节 / 2 小节 / 3 知识点")
    @GetMapping("/knowledge-points")
    public ApiResponse<List<KnowledgePointView>> knowledgePoints(@RequestParam Long subjectId) {
        catalogService.requireSubject(subjectId);
        return ApiResponse.ok(catalogService.knowledgePoints(subjectId).stream()
                .map(k -> new KnowledgePointView(k.getId(), k.getParentId(), k.getName(), k.getLevel())).toList());
    }
}
