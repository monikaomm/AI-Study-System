package com.studyplan.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.studyplan.common.ApiResponse;
import com.studyplan.dto.GrowthDtos.Growth;
import com.studyplan.dto.GrowthDtos.ScorePage;
import com.studyplan.security.RequireRole;
import com.studyplan.security.Role;
import com.studyplan.security.UserContext;
import com.studyplan.service.GrowthService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;

@Tag(name = "成绩与成长档案", description = "UC-S-03 成绩查询（分级、鼓励评语）/ UC-S-14 学习数据与成长档案（连续学习天数、周 / 月统计）")
@RestController
@RequestMapping("/api/student")
@RequireRole(Role.STUDENT)
public class GrowthController {

    private final GrowthService growth;

    public GrowthController(GrowthService growth) {
        this.growth = growth;
    }

    @Operation(summary = "我的成绩",
            description = "交过的练习与作业，新到旧；type=PRACTICE / HOMEWORK 可筛选；level：EXCELLENT ≥90 / GOOD ≥75 / PASS ≥60 / "
                    + "IMPROVE <60 / PENDING 还有主观题待批阅；summary 只统计已批完的。详情走 /practice/{id} 或 /assignments/{id}")
    @GetMapping("/scores")
    public ApiResponse<ScorePage> scores(
            @RequestParam(required = false) @Pattern(regexp = "^(PRACTICE|HOMEWORK)$", message = "类型只能是 PRACTICE / HOMEWORK") String type,
            @RequestParam(defaultValue = "1") @Min(value = 1, message = "页码从 1 开始") long page,
            @RequestParam(defaultValue = "20") @Min(value = 1, message = "每页 1~50 条") @Max(value = 50, message = "每页 1~50 条") long size) {
        return ApiResponse.ok(growth.scores(UserContext.userId(), type, page, size));
    }

    @Operation(summary = "成长档案",
            description = "连续学习天数（今天还没学时截至昨天）、最长连续天数、最近 30 天日历、最近 8 周与 6 个月的作答 / 正确率 / 新增错题 / "
                    + "掌握 / 打卡、累计数据。完整的周 / 月报告见 /reports")
    @GetMapping("/growth")
    public ApiResponse<Growth> growth() {
        return ApiResponse.ok(growth.growth(UserContext.userId()));
    }
}
