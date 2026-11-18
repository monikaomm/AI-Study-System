package com.studyplan.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** 弱项分析与学情报告（UC-S-08 / UC-P-04） */
public final class AnalysisDtos {

    private AnalysisDtos() {
    }

    /**
     * 单个知识点的统计。errorCount = 累计答错次数（含重复答错）；decayedErrors = 按时间衰减后的错误权重；
     * accuracy = 统计周期内该知识点题目的作答正确率（没做过为 null）；mastery 0~1，越低越薄弱。
     */
    public record KnowledgePointStat(Long kpId, String kpName, String chapter, Long subjectId, String subjectName,
                                     int wrongQuestionCount, int errorCount, BigDecimal decayedErrors,
                                     int attempts, BigDecimal accuracy, BigDecimal mastery, boolean weak,
                                     String suggestion) {
    }

    public record SubjectSummary(Long subjectId, String subjectName, int wrongQuestionCount) {
    }

    /**
     * 弱项分析结果。weakPoints 为弱项 TOP N（按掌握度从低到高）；knowledgePoints 为周期内所有出过错的知识点。
     * unclassifiedCount：未标注知识点的错题数，前端提示补标（E2）。hasData=false 时展示"暂无数据"（E1）。
     */
    public record WeaknessReport(String period, LocalDate from, LocalDate to, boolean hasData, String message,
                                 int wrongTotal, int answeredTotal, BigDecimal correctRate, int unclassifiedCount,
                                 List<SubjectSummary> bySubject, List<KnowledgePointStat> weakPoints,
                                 List<KnowledgePointStat> knowledgePoints, String suggestion, int errorTotal) {
    }

    /** 已保存的学情报告（report 表）。weakSnapshot 为生成时刻的弱项快照 */
    public record ReportView(Long id, String type, String period, int wrongTotal, int totalCnt, BigDecimal correctRate,
                             List<WeakSnapshotItem> weakSnapshot, String suggestion, String teacherComment,
                             BigDecimal planRate, LocalDateTime generatedAt, LocalDateTime periodStart,
                             LocalDateTime periodEnd, Integer errorTotal) {
    }

    public record WeeklyCommentView(Long id, LocalDateTime generatedAt, LocalDateTime periodStart,
                                    LocalDateTime periodEnd, String teacherComment, boolean editable) {
    }

    public record WeeklyCommentRequest(
            @NotBlank(message = "请填写周报评语")
            @Size(max = 512, message = "评语不能超过 512 字") String content) {
    }

    /** 与 seed.sql 中 report.weak_snapshot 的 JSON 格式一致 */
    public record WeakSnapshotItem(Long kpId, String kpName, int cnt, BigDecimal mastery) {
    }

    public record GenerateReportRequest(
            @NotBlank(message = "请选择统计周期")
            @Pattern(regexp = "^(WEEK|MONTH|ALL)$", message = "统计周期只能是 WEEK / MONTH / ALL") String period) {
    }
}
