package com.studyplan.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.studyplan.common.ApiResponse;
import com.studyplan.dto.PracticeDtos.PaperView;
import com.studyplan.dto.PracticeDtos.ResultView;
import com.studyplan.dto.PracticeDtos.StartRequest;
import com.studyplan.dto.PracticeDtos.SubmitRequest;
import com.studyplan.security.RequireRole;
import com.studyplan.security.Role;
import com.studyplan.security.UserContext;
import com.studyplan.service.PracticeService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

@Tag(name = "做题", description = "UC-S-02：选题 → 作答 → 提交判分 → 答错自动进错题本")
@RestController
@RequestMapping("/api/student/practice")
@RequireRole(Role.STUDENT)
public class PracticeController {

    private final PracticeService practiceService;

    public PracticeController(PracticeService practiceService) {
        this.practiceService = practiceService;
    }

    @Operation(summary = "开始练习（抽题）",
            description = "题量 1~50；可用题不足时返回 409 INSUFFICIENT_QUESTIONS，data 为可用题数，确认后带 allowFewer=true 重试")
    @PostMapping
    public ApiResponse<PaperView> start(@Valid @RequestBody StartRequest req) {
        return ApiResponse.ok(practiceService.start(UserContext.userId(), req));
    }

    @Operation(summary = "查看练习", description = "未提交返回题目（不含答案），已提交返回成绩")
    @GetMapping("/{paperId}")
    public ApiResponse<PaperView> get(@PathVariable Long paperId) {
        return ApiResponse.ok(practiceService.get(UserContext.userId(), paperId));
    }

    @Operation(summary = "提交并判分",
            description = "判分规则：单选全对得分；多选全对满分、只漏选得一半、有错选 0 分；填空忽略空格 / 全角半角 / 大小写；"
                    + "主观题待批阅。重复提交返回首次结果（duplicate=true）")
    @PostMapping("/{paperId}/submit")
    public ApiResponse<ResultView> submit(@PathVariable Long paperId, @Valid @RequestBody SubmitRequest req) {
        return ApiResponse.ok(practiceService.submit(UserContext.userId(), paperId, req));
    }
}
