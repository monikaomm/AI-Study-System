package com.studyplan.controller;

import java.time.LocalDate;
import java.util.List;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.studyplan.common.ApiResponse;
import com.studyplan.common.PageResult;
import com.studyplan.dto.WrongBookDtos.BatchDeleteRequest;
import com.studyplan.dto.WrongBookDtos.BatchDeleteResult;
import com.studyplan.dto.WrongBookDtos.KnowledgePointRequest;
import com.studyplan.dto.WrongBookDtos.MergeRequest;
import com.studyplan.dto.WrongBookDtos.ReasonRequest;
import com.studyplan.dto.WrongBookDtos.Stats;
import com.studyplan.dto.WrongBookDtos.TrashItem;
import com.studyplan.dto.WrongBookDtos.WrongDetail;
import com.studyplan.dto.WrongBookDtos.WrongItem;
import com.studyplan.security.RequireRole;
import com.studyplan.security.Role;
import com.studyplan.security.UserContext;
import com.studyplan.dto.PracticeDtos.PaperView;
import com.studyplan.service.PracticeService;
import com.studyplan.service.WrongBookService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;

@Tag(name = "错题本", description = "UC-S-04：查看 / 筛选 / 打错因 / 改知识点 / 删除恢复 / 合并")
@RestController
@RequestMapping("/api/student/wrong-questions")
@RequireRole(Role.STUDENT)
public class WrongBookController {

    private final WrongBookService wrongBook;
    private final PracticeService practice;

    public WrongBookController(WrongBookService wrongBook, PracticeService practice) {
        this.wrongBook = wrongBook;
        this.practice = practice;
    }

    @Operation(summary = "错题列表", description = "默认按录入时间倒序（sort=oldest 正序）；chapter=未分类 可筛出未标注章节的错题")
    @GetMapping
    public ApiResponse<PageResult<WrongItem>> list(
            @RequestParam(required = false) Long subjectId,
            @RequestParam(required = false)
            @Pattern(regexp = "^(CHOICE|MULTI|FILL|SUBJECTIVE)$", message = "题型不正确") String questionType,
            @RequestParam(required = false) String chapter,
            @RequestParam(required = false)
            @Min(value = 0, message = "掌握状态不正确") @Max(value = 2, message = "掌握状态不正确") Integer masteryStatus,
            @RequestParam(required = false)
            @Pattern(regexp = "^(PHOTO|EXAM|MANUAL)$", message = "来源不正确") String source,
            @RequestParam(defaultValue = "newest")
            @Pattern(regexp = "^(newest|oldest)$", message = "排序方式不正确") String sort,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(defaultValue = "1") @Min(value = 1, message = "页码从 1 开始") long page,
            @RequestParam(defaultValue = "20")
            @Min(value = 1, message = "每页 1~50 条") @Max(value = 50, message = "每页 1~50 条") long size) {
        return ApiResponse.ok(wrongBook.list(UserContext.userId(), subjectId, questionType, chapter, masteryStatus,
                source, from, to, "oldest".equals(sort), page, size));
    }

    @Operation(summary = "导出 / 打印错题（UC-S-07）",
            description = "按科目 / 题型 / 掌握情况 / 录入日期筛选，返回完整内容（含答案与解析），按录入时间正序；一次最多 200 道，"
                    + "超过返回 400 EXPORT_TOO_MANY。前端排成 A4 打印页，用浏览器\"打印 / 另存为 PDF\"")
    @GetMapping("/export")
    public ApiResponse<List<WrongDetail>> export(
            @RequestParam(required = false) Long subjectId,
            @RequestParam(required = false)
            @Pattern(regexp = "^(CHOICE|MULTI|FILL|SUBJECTIVE)$", message = "题型不正确") String questionType,
            @RequestParam(required = false)
            @Min(value = 0, message = "掌握状态不正确") @Max(value = 2, message = "掌握状态不正确") Integer masteryStatus,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return ApiResponse.ok(wrongBook.export(UserContext.userId(), subjectId, questionType, masteryStatus, from, to));
    }

    @Operation(summary = "分类统计", description = "按科目合计 + 科目 × 题型 × 章节明细")
    @GetMapping("/stats")
    public ApiResponse<Stats> stats() {
        return ApiResponse.ok(wrongBook.stats(UserContext.userId()));
    }

    @Operation(summary = "回收站", description = "30 天内删除的错题，可恢复")
    @GetMapping("/trash")
    public ApiResponse<List<TrashItem>> trash() {
        return ApiResponse.ok(wrongBook.trash(UserContext.userId()));
    }

    @Operation(summary = "错题详情", description = "原题已下架时 questionRemoved=true，只展示题干快照")
    @GetMapping("/{id}")
    public ApiResponse<WrongDetail> detail(@PathVariable Long id) {
        return ApiResponse.ok(wrongBook.detail(UserContext.userId(), id));
    }

    @Operation(summary = "打错因标签")
    @PutMapping("/{id}/reason")
    public ApiResponse<WrongDetail> setReason(@PathVariable Long id, @Valid @RequestBody ReasonRequest req) {
        return ApiResponse.ok(wrongBook.setReason(UserContext.userId(), id, req.wrongReason()));
    }

    @Operation(summary = "修改知识点", description = "章节随之更新，分类统计重算")
    @PutMapping("/{id}/knowledge-point")
    public ApiResponse<WrongDetail> setKnowledgePoint(@PathVariable Long id, @Valid @RequestBody KnowledgePointRequest req) {
        return ApiResponse.ok(wrongBook.setKnowledgePoint(UserContext.userId(), id, req.kpId()));
    }

    @Operation(summary = "批量删除", description = "单次 1~50 条，逻辑删除，30 天内可恢复")
    @PostMapping("/batch-delete")
    public ApiResponse<BatchDeleteResult> batchDelete(@Valid @RequestBody BatchDeleteRequest req) {
        return ApiResponse.ok(new BatchDeleteResult(wrongBook.batchDelete(UserContext.userId(), req.ids())));
    }

    @Operation(summary = "恢复已删除的错题")
    @PostMapping("/{id}/restore")
    public ApiResponse<WrongDetail> restore(@PathVariable Long id) {
        return ApiResponse.ok(wrongBook.restore(UserContext.userId(), id));
    }

    @Operation(summary = "错题重做（UC-S-06）",
            description = "用原题出一张 1 题的练习，返回值与 /api/student/practice 相同，交卷走 /api/student/practice/{paperId}/submit；"
                    + "答对掌握度 +0.3（≥0.8 为已掌握），答错累计次数 +1。拍照录入无原题 400 NO_ORIGINAL，原题下架 400 QUESTION_REMOVED，主观题 400 SUBJECTIVE_REDO")
    @PostMapping("/{id}/redo")
    public ApiResponse<PaperView> redo(@PathVariable Long id) {
        return ApiResponse.ok(practice.redo(UserContext.userId(), id));
    }

    @Operation(summary = "举一反三（UC-S-06）",
            description = "在这道错题的知识点（含下级）里抽 count 道其他题（1~10，默认 3），不含原题与主观题，优先没错过的题；"
                    + "题不够按现有题量出卷，没有题 409 NO_QUESTIONS；未标知识点 400 NO_KNOWLEDGE_POINT")
    @PostMapping("/{id}/similar")
    public ApiResponse<PaperView> similar(
            @PathVariable Long id,
            @RequestParam(defaultValue = "3") @Min(value = 1, message = "题量为 1~10") @Max(value = 10, message = "题量为 1~10") int count) {
        return ApiResponse.ok(practice.similar(UserContext.userId(), id, count));
    }

    @Operation(summary = "合并重复错题", description = "sourceId 并入 targetId；题干差异较大时返回 409 MERGE_NEEDS_CONFIRM，确认后带 confirm=true 重试")
    @PostMapping("/merge")
    public ApiResponse<WrongDetail> merge(@Valid @RequestBody MergeRequest req) {
        return ApiResponse.ok(wrongBook.merge(UserContext.userId(), req));
    }
}
