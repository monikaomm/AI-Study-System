package com.studyplan.controller;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.studyplan.common.ApiResponse;
import com.studyplan.common.PageResult;
import com.studyplan.dto.AnalysisDtos.WeeklyCommentRequest;
import com.studyplan.dto.AnalysisDtos.WeeklyCommentView;
import com.studyplan.dto.TeacherAnalyticsDtos.ClassAnalysis;
import com.studyplan.dto.TeacherAnalyticsDtos.ClassWrongItem;
import com.studyplan.dto.TeacherAnalyticsDtos.StudentAnalysis;
import com.studyplan.security.RequireRole;
import com.studyplan.security.Role;
import com.studyplan.security.UserContext;
import com.studyplan.service.AnalysisService;
import com.studyplan.service.ReportService;
import com.studyplan.service.TeacherAnalyticsService;
import com.studyplan.service.TeacherExportService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;

@Tag(name = "教师端 · 班级学情",
        description = "UC-T-03 班级错题集合 / UC-T-04 班级学情分析 / UC-T-05 学生个人学情 / UC-T-13 教学数据导出。只统计本班已通过的成员、本班学科；"
                + "不是本人的班级或不是本班学生返回 403（S6）")
@RestController
@RequestMapping("/api/teacher/classes/{clazzId}")
@RequireRole(Role.TEACHER)
public class TeacherAnalyticsController {

    private final TeacherAnalyticsService analytics;
    private final TeacherExportService exports;
    private final ReportService reports;

    public TeacherAnalyticsController(TeacherAnalyticsService analytics, TeacherExportService exports, ReportService reports) {
        this.analytics = analytics;
        this.exports = exports;
        this.reports = reports;
    }

    @Operation(summary = "班级学情分析",
            description = "period=WEEK 本周 / MONTH 本月 / ALL 全部；薄弱知识点（按弱项学生数）、高频错题 TOP N、提升建议。"
                    + "notices 里是 E1 无学生 / E2 人数 < 3 样本不足 / E3 周期内无作业的提示；结果缓存不超过 5 分钟（generatedAt）。导出见 /export/analysis（UC-T-13）")
    @GetMapping("/analysis")
    public ApiResponse<ClassAnalysis> classAnalysis(
            @PathVariable Long clazzId,
            @RequestParam(defaultValue = "WEEK") @Pattern(regexp = "^(WEEK|MONTH|ALL)$", message = "统计周期只能是 WEEK / MONTH / ALL") String period,
            @RequestParam(defaultValue = "10") @Min(value = 1, message = "TOP N 为 1~50") @Max(value = 50, message = "TOP N 为 1~50") int top) {
        return ApiResponse.ok(analytics.classAnalysis(UserContext.userId(), clazzId, AnalysisService.parsePeriod(period), top));
    }

    @Operation(summary = "班级错题集合",
            description = "本班成员的错题（已确认、未删除、本班学科），按录入时间倒序；可按学生 / 题目 / 知识点（含下级）/ 录入日期筛选")
    @GetMapping("/wrong-questions")
    public ApiResponse<PageResult<ClassWrongItem>> classWrongQuestions(
            @PathVariable Long clazzId,
            @RequestParam(required = false) Long studentId,
            @RequestParam(required = false) Long questionId,
            @RequestParam(required = false) Long kpId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(defaultValue = "1") @Min(value = 1, message = "页码从 1 开始") long page,
            @RequestParam(defaultValue = "20") @Min(value = 1, message = "每页 1~50 条") @Max(value = 50, message = "每页 1~50 条") long size) {
        return ApiResponse.ok(analytics.classWrongQuestions(UserContext.userId(), clazzId, studentId, questionId, kpId,
                from, to, page, size));
    }

    @Operation(summary = "学生个人学情",
            description = "与学生自己看到的同一套弱项分析（掌握度、弱项 TOP 10、建议），限本班学科；个人错题用「班级错题集合」带 studentId 查")
    @GetMapping("/students/{studentId}/analysis")
    public ApiResponse<StudentAnalysis> studentAnalysis(
            @PathVariable Long clazzId, @PathVariable Long studentId,
            @RequestParam(defaultValue = "ALL") @Pattern(regexp = "^(WEEK|MONTH|ALL)$", message = "统计周期只能是 WEEK / MONTH / ALL") String period) {
        return ApiResponse.ok(analytics.studentAnalysis(UserContext.userId(), clazzId, studentId, AnalysisService.parsePeriod(period)));
    }

    @Operation(summary = "查看本班学生可评语的周报", description = "仅提供报告日期与本人评语")
    @GetMapping("/students/{studentId}/weekly-comments")
    public ApiResponse<List<WeeklyCommentView>> weeklyComments(@PathVariable Long clazzId, @PathVariable Long studentId) {
        Long teacher = UserContext.userId();
        analytics.requireStudentInClass(teacher, clazzId, studentId);
        return ApiResponse.ok(reports.weeklyComments(teacher, studentId));
    }

    @Operation(summary = "填写或修改本人周报评语")
    @PutMapping("/students/{studentId}/weekly-comments/{reportId}")
    public ApiResponse<WeeklyCommentView> saveWeeklyComment(@PathVariable Long clazzId, @PathVariable Long studentId,
            @PathVariable Long reportId, @Valid @RequestBody WeeklyCommentRequest request) {
        Long teacher = UserContext.userId();
        analytics.requireStudentInClass(teacher, clazzId, studentId);
        return ApiResponse.ok(reports.saveWeeklyComment(teacher, studentId, reportId, request.content()));
    }

    // ------------------------------------------------------------------ UC-T-13 教学数据导出

    @Operation(summary = "导出班级学情（CSV）",
            description = "UC-T-13：概况、提示、薄弱知识点、高频错题、每个学生（新增错题、作答、正确率、弱项知识点）、提升建议；"
                    + "UTF-8 带 BOM，Excel 直接打开。PDF 用学情页的「打印 / 另存为 PDF」")
    @GetMapping("/export/analysis")
    public ResponseEntity<byte[]> exportAnalysis(
            @PathVariable Long clazzId,
            @RequestParam(defaultValue = "WEEK") @Pattern(regexp = "^(WEEK|MONTH|ALL)$", message = "统计周期只能是 WEEK / MONTH / ALL") String period) {
        return csv(exports.classAnalysis(UserContext.userId(), clazzId, AnalysisService.parsePeriod(period)));
    }

    @Operation(summary = "导出班级错题（CSV）",
            description = "与「班级错题集合」同样的筛选，不分页；超过 1 万条 400 EXPORT_TOO_LARGE（data 为条数），请缩小范围（UC-T-04 E4）")
    @GetMapping("/export/wrong-questions")
    public ResponseEntity<byte[]> exportWrong(
            @PathVariable Long clazzId,
            @RequestParam(required = false) Long studentId,
            @RequestParam(required = false) Long questionId,
            @RequestParam(required = false) Long kpId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return csv(exports.classWrong(UserContext.userId(), clazzId, studentId, questionId, kpId, from, to));
    }

    private static ResponseEntity<byte[]> csv(TeacherExportService.Export e) {
        return ResponseEntity.ok()
                .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(e.filename(), StandardCharsets.UTF_8).build().toString())
                .body(e.bytes());
    }
}
