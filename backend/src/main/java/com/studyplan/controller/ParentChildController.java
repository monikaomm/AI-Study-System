package com.studyplan.controller;

import com.studyplan.dto.WrongBookDtos.WrongDetail;
import org.springframework.format.annotation.DateTimeFormat;
import java.time.LocalDate;
import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.studyplan.common.ApiResponse;
import com.studyplan.common.BizException;
import com.studyplan.common.PageResult;
import com.studyplan.dto.AnalysisDtos.ReportView;
import com.studyplan.dto.AnalysisDtos.WeaknessReport;
import com.studyplan.dto.ParentHomeDtos.ChildVisibility;
import com.studyplan.dto.PlanDtos.PlanView;
import com.studyplan.dto.WrongBookDtos.WrongItem;
import com.studyplan.security.RequireRole;
import com.studyplan.security.Role;
import com.studyplan.security.UserContext;
import com.studyplan.service.AnalysisService;
import com.studyplan.service.ParentAccessService;
import com.studyplan.service.ParentAccessService.Scope;
import com.studyplan.service.PlanService;
import com.studyplan.service.ReportService;
import com.studyplan.service.WrongBookService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;

/**
 * 家长查看孩子学情：全部只读（决策 D1：家长不能修改学习计划与学习数据）。
 * 只能看已绑定的孩子（否则 403，S4），且受孩子设置的可见范围约束（UC-C-07）。
 */
@Tag(name = "家长端 · 孩子学情（只读）", description = "UC-P-04 学情报告 / UC-P-05 错题查看 / UC-P-06 学习方案监督")
@RestController
@RequestMapping("/api/parent/children/{studentId}")
@RequireRole(Role.PARENT)
public class ParentChildController {

    private final ParentAccessService access;
    private final PlanService planService;
    private final AnalysisService analysisService;
    private final ReportService reportService;
    private final WrongBookService wrongBook;

    public ParentChildController(ParentAccessService access, PlanService planService, AnalysisService analysisService,
                                 ReportService reportService, WrongBookService wrongBook) {
        this.access = access;
        this.planService = planService;
        this.analysisService = analysisService;
        this.reportService = reportService;
        this.wrongBook = wrongBook;
    }

    @Operation(summary = "孩子开放给家长查看的模块",
            description = "家长端据此隐藏无权查看的标签页，避免\"点开才 403\"；未绑定孩子仍然 403")
    @GetMapping("/visibility")
    public ApiResponse<ChildVisibility> visibility(@PathVariable Long studentId) {
        Long parentId = UserContext.userId();
        if (!access.boundTo(parentId, studentId)) {
            throw BizException.forbidden();
        }
        return ApiResponse.ok(new ChildVisibility(
                access.canViewChild(parentId, studentId, Scope.plan),
                access.canViewChild(parentId, studentId, Scope.wrong),
                access.canViewChild(parentId, studentId, Scope.report),
                access.canViewChild(parentId, studentId, Scope.qa)));
    }

    @Operation(summary = "孩子当前的学习方案与完成情况", description = "只读；没有进行中的方案时 data 为 null")
    @GetMapping("/plan")
    public ApiResponse<PlanView> plan(@PathVariable Long studentId) {
        access.requireChild(UserContext.userId(), studentId, Scope.plan);
        return ApiResponse.ok(planService.current(studentId));
    }

    @Operation(summary = "孩子的弱项分析")
    @GetMapping("/weakness")
    public ApiResponse<WeaknessReport> weakness(
            @PathVariable Long studentId,
            @RequestParam(defaultValue = "WEEK")
            @Pattern(regexp = "^(WEEK|MONTH|ALL)$", message = "统计周期只能是 WEEK / MONTH / ALL") String period) {
        access.requireChild(UserContext.userId(), studentId, Scope.report);
        return ApiResponse.ok(analysisService.analyze(studentId, AnalysisService.parsePeriod(period), 5));
    }

    @Operation(summary = "孩子的学情报告 / 周报")
    @GetMapping("/reports")
    public ApiResponse<List<ReportView>> reports(@PathVariable Long studentId) {
        access.requireChild(UserContext.userId(), studentId, Scope.report);
        return ApiResponse.ok(reportService.list(studentId));
    }

    @Operation(summary = "孩子的单份学情报告")
    @GetMapping("/reports/{reportId}")
    public ApiResponse<ReportView> report(@PathVariable Long studentId, @PathVariable Long reportId) {
        access.requireChild(UserContext.userId(), studentId, Scope.report);
        return ApiResponse.ok(reportService.get(studentId, reportId));
    }

    @Operation(summary = "孩子的错题本（只读）")
    @GetMapping("/wrong-questions")
    public ApiResponse<PageResult<WrongItem>> wrongQuestions(
            @PathVariable Long studentId,
            @RequestParam(required = false) Long subjectId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(defaultValue = "1") @Min(value = 1, message = "页码从 1 开始") long page,
            @RequestParam(defaultValue = "20")
            @Min(value = 1, message = "每页 1~50 条") @Max(value = 50, message = "每页 1~50 条") long size) {
        access.requireChild(UserContext.userId(), studentId, Scope.wrong);
        return ApiResponse.ok(wrongBook.list(studentId, subjectId, null, null, null, null, from, to, false, page, size));
    }

    @Operation(summary = "孩子错题打印 / 导出（UC-P-05）",
            description = "只读；按科目 / 录入日期筛选，返回完整内容，一次最多 200 道；原图只有孩子本人能看，这里不返回图片地址")
    @GetMapping("/wrong-questions/export")
    public ApiResponse<List<WrongDetail>> exportWrong(
            @PathVariable Long studentId,
            @RequestParam(required = false) Long subjectId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        access.requireChild(UserContext.userId(), studentId, Scope.wrong);
        return ApiResponse.ok(wrongBook.export(studentId, subjectId, null, null, from, to).stream()
                .map(d -> new WrongDetail(d.id(), d.stem(), d.options(), d.myAnswer(), d.correctAnswer(), d.analysis(),
                        d.questionRemoved(), d.questionId(), d.subjectId(), d.subjectName(), d.questionType(), d.chapter(),
                        d.kpId(), d.kpName(), d.source(), null, d.wrongReason(), d.mastery(), d.masteryStatus(),
                        d.repeatCount(), d.firstAt(), d.lastReviewAt(), d.mergedFromId()))
                .toList());
    }
}
