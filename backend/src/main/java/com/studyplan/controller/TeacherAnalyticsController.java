package com.studyplan.controller;

import java.time.LocalDate;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.studyplan.common.ApiResponse;
import com.studyplan.common.PageResult;
import com.studyplan.dto.TeacherAnalyticsDtos.ClassAnalysis;
import com.studyplan.dto.TeacherAnalyticsDtos.ClassWrongItem;
import com.studyplan.dto.TeacherAnalyticsDtos.StudentAnalysis;
import com.studyplan.security.RequireRole;
import com.studyplan.security.Role;
import com.studyplan.security.UserContext;
import com.studyplan.service.AnalysisService;
import com.studyplan.service.TeacherAnalyticsService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;

@Tag(name = "教师端 · 班级学情",
        description = "UC-T-03 班级错题集合 / UC-T-04 班级学情分析 / UC-T-05 学生个人学情。只统计本班已通过的成员、本班学科；"
                + "不是本人的班级或不是本班学生返回 403（S6）")
@RestController
@RequestMapping("/api/teacher/classes/{clazzId}")
@RequireRole(Role.TEACHER)
public class TeacherAnalyticsController {

    private final TeacherAnalyticsService analytics;

    public TeacherAnalyticsController(TeacherAnalyticsService analytics) {
        this.analytics = analytics;
    }

    @Operation(summary = "班级学情分析",
            description = "period=WEEK 本周 / MONTH 本月 / ALL 全部；薄弱知识点（按弱项学生数）、高频错题 TOP N、提升建议。"
                    + "notices 里是 E1 无学生 / E2 人数 < 3 样本不足 / E3 周期内无作业的提示；结果缓存不超过 5 分钟（generatedAt）。导出见 UC-T-13（P2，未做）")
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
}
