package com.studyplan.controller;

import java.util.List;

import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.studyplan.common.ApiResponse;
import com.studyplan.dto.ExamDtos.CreateExamRequest;
import com.studyplan.dto.ExamDtos.ExamStats;
import com.studyplan.dto.ExamDtos.ExamView;
import com.studyplan.dto.ExamDtos.SaveScoresRequest;
import com.studyplan.dto.ExamDtos.ScoreSheet;
import com.studyplan.security.RequireRole;
import com.studyplan.security.Role;
import com.studyplan.security.UserContext;
import com.studyplan.service.ExamService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

/**
 * 教师端 · 考试成绩：建考试、批量录分、统计排名与预警。
 * 只能操作自己班里的考试。
 */
@Tag(name = "教师端 · 考试成绩", description = "录入考试成绩，自动统计平均分/分段分布/排名，并标出不及格与下滑的学生")
@RestController
@RequestMapping("/api/teacher/classes/{clazzId}/exams")
@RequireRole(Role.TEACHER)
public class TeacherExamController {

    private final ExamService exams;

    public TeacherExamController(ExamService exams) {
        this.exams = exams;
    }

    @Operation(summary = "考试列表", description = "按日期倒序；subjectId 可选，用于只看某科")
    @GetMapping
    public ApiResponse<List<ExamView>> list(@PathVariable Long clazzId,
                                            @RequestParam(required = false) Long subjectId) {
        return ApiResponse.ok(exams.list(UserContext.userId(), clazzId, subjectId));
    }

    @Operation(summary = "新建考试", description = "同班同科目不允许同名考试")
    @PostMapping
    public ApiResponse<ExamView> create(@PathVariable Long clazzId, @Valid @RequestBody CreateExamRequest req) {
        return ApiResponse.ok(exams.create(UserContext.userId(), clazzId, req));
    }

    @Operation(summary = "删除考试", description = "逻辑删除，分数一并不可见")
    @DeleteMapping("/{examId}")
    public ApiResponse<Void> delete(@PathVariable Long clazzId, @PathVariable Long examId) {
        exams.delete(UserContext.userId(), examId);
        return ApiResponse.ok(null);
    }

    @Operation(summary = "录入表", description = "返回全班学生与已录分数，前端直接渲染成表格")
    @GetMapping("/{examId}/scores")
    public ApiResponse<ScoreSheet> sheet(@PathVariable Long clazzId, @PathVariable Long examId) {
        return ApiResponse.ok(exams.sheet(UserContext.userId(), examId));
    }

    @Operation(summary = "批量保存分数", description = "只提交有变动的行；score 传 null 表示清除该学生分数")
    @PutMapping("/{examId}/scores")
    public ApiResponse<ScoreSheet> save(@PathVariable Long clazzId, @PathVariable Long examId,
                                        @Valid @RequestBody SaveScoresRequest req) {
        return ApiResponse.ok(exams.saveScores(UserContext.userId(), examId, req));
    }

    @Operation(summary = "统计与排名", description = "平均/最高/最低/中位数、及格率、优秀率、分段分布、排名与预警")
    @GetMapping("/{examId}/stats")
    public ApiResponse<ExamStats> stats(@PathVariable Long clazzId, @PathVariable Long examId) {
        return ApiResponse.ok(exams.stats(UserContext.userId(), examId));
    }
}
