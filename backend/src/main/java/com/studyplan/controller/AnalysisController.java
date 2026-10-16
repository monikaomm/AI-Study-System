package com.studyplan.controller;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.studyplan.common.ApiResponse;
import com.studyplan.dto.AnalysisDtos.GenerateReportRequest;
import com.studyplan.dto.AnalysisDtos.ReportView;
import com.studyplan.dto.AnalysisDtos.WeaknessReport;
import com.studyplan.security.RequireRole;
import com.studyplan.security.Role;
import com.studyplan.security.UserContext;
import com.studyplan.service.AnalysisService;
import com.studyplan.service.ReportService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;

@Tag(name = "弱项分析与学情报告", description = "UC-S-08：按知识点统计错题、计算掌握度、输出弱项 TOP N；报告存档")
@RestController
@RequestMapping("/api/student")
@RequireRole(Role.STUDENT)
public class AnalysisController {

    private final AnalysisService analysisService;
    private final ReportService reportService;

    public AnalysisController(AnalysisService analysisService, ReportService reportService) {
        this.analysisService = analysisService;
        this.reportService = reportService;
    }

    @Operation(summary = "弱项分析",
            description = "period：WEEK 本周 / MONTH 本月 / ALL 全部。掌握度 = 0.5 × 作答正确率 + 0.5 × 3 / (3 + 衰减后错误次数)，"
                    + "累计答错 ≥3 次的知识点为弱项，weakPoints 按掌握度从低到高取前 top 个")
    @GetMapping("/analysis/weakness")
    public ApiResponse<WeaknessReport> weakness(
            @RequestParam(defaultValue = "ALL")
            @Pattern(regexp = "^(WEEK|MONTH|ALL)$", message = "统计周期只能是 WEEK / MONTH / ALL") String period,
            @RequestParam(defaultValue = "5")
            @Min(value = 1, message = "top 需在 1~20 之间") @Max(value = 20, message = "top 需在 1~20 之间") int top) {
        return ApiResponse.ok(analysisService.analyze(UserContext.userId(), AnalysisService.parsePeriod(period), top));
    }

    @Operation(summary = "生成并保存一份学情报告")
    @PostMapping("/reports")
    public ApiResponse<ReportView> generate(@Valid @RequestBody GenerateReportRequest req) {
        return ApiResponse.ok(reportService.generate(UserContext.userId(),
                analysisService.rangeOf(AnalysisService.parsePeriod(req.period()))));
    }

    @Operation(summary = "我的学情报告（最近 20 份）", description = "含每周一自动生成的周报")
    @GetMapping("/reports")
    public ApiResponse<List<ReportView>> reports() {
        return ApiResponse.ok(reportService.list(UserContext.userId()));
    }

    @Operation(summary = "报告详情")
    @GetMapping("/reports/{id}")
    public ApiResponse<ReportView> report(@PathVariable Long id) {
        return ApiResponse.ok(reportService.get(UserContext.userId(), id));
    }
}
