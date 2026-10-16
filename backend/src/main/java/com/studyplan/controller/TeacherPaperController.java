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
import com.studyplan.dto.AssignmentDtos.GradeRequest;
import com.studyplan.dto.AssignmentDtos.GradingItem;
import com.studyplan.dto.AssignmentDtos.LayerSuggestion;
import com.studyplan.dto.AssignmentDtos.PublishRequest;
import com.studyplan.dto.AssignmentDtos.PublishResult;
import com.studyplan.dto.AssignmentDtos.ReviewView;
import com.studyplan.dto.AssignmentDtos.SubmissionSummary;
import com.studyplan.dto.PaperDtos.AddQuestionRequest;
import com.studyplan.dto.PaperDtos.GenerateRequest;
import com.studyplan.dto.PaperDtos.PaperDetail;
import com.studyplan.dto.PaperDtos.PaperSummary;
import com.studyplan.dto.PaperDtos.RenameRequest;
import com.studyplan.dto.PaperDtos.VersionRequest;
import com.studyplan.security.RequireRole;
import com.studyplan.security.Role;
import com.studyplan.security.UserContext;
import com.studyplan.service.AssignmentService;
import com.studyplan.service.PaperService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

@Tag(name = "教师端 · 组卷、布置与批改",
        description = "UC-T-06 智能组卷 / UC-T-07 分层布置作业 / UC-T-08 作业批改与讲评。只能操作本人创建的试卷，否则 403")
@RestController
@RequestMapping("/api/teacher")
@RequireRole(Role.TEACHER)
public class TeacherPaperController {

    private final PaperService paperService;
    private final AssignmentService assignmentService;

    public TeacherPaperController(PaperService paperService, AssignmentService assignmentService) {
        this.paperService = paperService;
        this.assignmentService = assignmentService;
    }

    // ---------------- UC-T-06 智能组卷

    @Operation(summary = "智能组卷（生成草稿）",
            description = "题量 1~50；difficulty 为难度 1~5 → 百分比，总和必须 100；本班专属题优先、公共题补充；知识点覆盖率需 ≥80%。"
                    + "题目不足返回 409 INSUFFICIENT_QUESTIONS（data.missing 缺口数、data.options 可选方案），"
                    + "可带 allowLowerDifficulty / allowFewer / allowCrossKp 重试；覆盖率不足返回 409 KP_COVERAGE_LOW；"
                    + "超过 3 秒返回已抽到的部分（partial=true）")
    @PostMapping("/papers/generate")
    public ApiResponse<PaperDetail> generate(@Valid @RequestBody GenerateRequest req) {
        return ApiResponse.ok(paperService.generate(UserContext.userId(), req));
    }

    @Operation(summary = "我的作业卷", description = "可按班级筛选")
    @GetMapping("/papers")
    public ApiResponse<List<PaperSummary>> list(@RequestParam(required = false) Long clazzId) {
        return ApiResponse.ok(paperService.list(UserContext.userId(), clazzId));
    }

    @Operation(summary = "试卷预览", description = "含答案、解析、难度、知识点、分值；version 用于编辑时的并发检测")
    @GetMapping("/papers/{id}")
    public ApiResponse<PaperDetail> detail(@PathVariable Long id) {
        return ApiResponse.ok(paperService.detail(UserContext.userId(), id));
    }

    @Operation(summary = "换一题", description = "仅草稿可改；version 不一致返回 409 VERSION_CONFLICT；已发布返回 409 PAPER_LOCKED")
    @PostMapping("/papers/{id}/questions/{questionId}/replace")
    public ApiResponse<PaperDetail> replace(@PathVariable Long id, @PathVariable Long questionId,
                                            @Valid @RequestBody VersionRequest req) {
        return ApiResponse.ok(paperService.replace(UserContext.userId(), id, questionId, req.version()));
    }

    @Operation(summary = "手动加题", description = "同一试卷内不能重复；最多 50 题；分值自动重新分配，总分不变")
    @PostMapping("/papers/{id}/questions")
    public ApiResponse<PaperDetail> addQuestion(@PathVariable Long id, @Valid @RequestBody AddQuestionRequest req) {
        return ApiResponse.ok(paperService.addQuestion(UserContext.userId(), id, req.questionId(), req.version()));
    }

    @Operation(summary = "删题", description = "至少保留 1 题；分值自动重新分配")
    @DeleteMapping("/papers/{id}/questions/{questionId}")
    public ApiResponse<PaperDetail> removeQuestion(@PathVariable Long id, @PathVariable Long questionId,
                                                   @RequestParam String version) {
        return ApiResponse.ok(paperService.removeQuestion(UserContext.userId(), id, questionId, version));
    }

    @Operation(summary = "修改试卷标题")
    @PutMapping("/papers/{id}")
    public ApiResponse<PaperDetail> rename(@PathVariable Long id, @Valid @RequestBody RenameRequest req) {
        return ApiResponse.ok(paperService.rename(UserContext.userId(), id, req.title(), req.version()));
    }

    @Operation(summary = "复制为新草稿", description = "已发布 / 已撤回的试卷内容不可改，复制后编辑再重新发布")
    @PostMapping("/papers/{id}/copy")
    public ApiResponse<PaperDetail> copy(@PathVariable Long id) {
        return ApiResponse.ok(paperService.copy(UserContext.userId(), id));
    }

    // ---------------- UC-T-07 分层布置作业

    @Operation(summary = "按学情自动分层建议", description = "作答正确率 ≥80% 挑战、≥60% 提升、其余基础；教师可调整后发布")
    @GetMapping("/papers/{id}/layer-suggestion")
    public ApiResponse<LayerSuggestion> layerSuggestion(@PathVariable Long id) {
        return ApiResponse.ok(assignmentService.suggestLayers(UserContext.userId(), id));
    }

    @Operation(summary = "发布作业",
            description = "deadline 精确到分钟且晚于当前时间；班级无学生返回 409 CLASS_EMPTY；有层未选学生返回 409 EMPTY_LAYER_CONFIRM，"
                    + "确认后带 confirmEmptyLayers=true 重试；已布置过的学生不重复布置；撤回后可再次发布")
    @PostMapping("/papers/{id}/publish")
    public ApiResponse<PublishResult> publish(@PathVariable Long id, @Valid @RequestBody PublishRequest req) {
        return ApiResponse.ok(assignmentService.publish(UserContext.userId(), id, req));
    }

    @Operation(summary = "撤回作业", description = "需二次确认：未带 confirm=true 返回 409 CONFIRM_REQUIRED；已提交的作答保留")
    @PostMapping("/papers/{id}/withdraw")
    public ApiResponse<Void> withdraw(@PathVariable Long id, @RequestParam(defaultValue = "false") boolean confirm) {
        assignmentService.withdraw(UserContext.userId(), id, confirm);
        return ApiResponse.ok();
    }

    // ---------------- UC-T-08 作业批改与讲评

    @Operation(summary = "提交情况", description = "每个学生的提交状态、得分、待批阅主观题数")
    @GetMapping("/papers/{id}/submissions")
    public ApiResponse<SubmissionSummary> submissions(@PathVariable Long id) {
        return ApiResponse.ok(assignmentService.submissions(UserContext.userId(), id));
    }

    @Operation(summary = "主观题批阅队列", description = "待批阅在前；客观题已自动判分，不在队列中")
    @GetMapping("/papers/{id}/grading")
    public ApiResponse<List<GradingItem>> gradingQueue(@PathVariable Long id) {
        return ApiResponse.ok(assignmentService.gradingQueue(UserContext.userId(), id));
    }

    @Operation(summary = "批阅一条主观题作答", description = "得分 0~该题分值；可重复批阅（改分）")
    @PostMapping("/answers/{answerId}/grade")
    public ApiResponse<GradingItem> grade(@PathVariable Long answerId, @Valid @RequestBody GradeRequest req) {
        return ApiResponse.ok(assignmentService.grade(UserContext.userId(), answerId, req.score()));
    }

    @Operation(summary = "讲评清单", description = "逐题正确率、高频错误答案（客观题）与平均分（主观题），按正确率从低到高")
    @GetMapping("/papers/{id}/review")
    public ApiResponse<ReviewView> review(@PathVariable Long id) {
        return ApiResponse.ok(assignmentService.review(UserContext.userId(), id));
    }
}
