package com.studyplan.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** 考试成绩：录入、统计、排名与预警 */
public final class ExamDtos {

    private ExamDtos() {
    }

    /** 考试概览；entered/studentCount 让老师一眼看出还没录完 */
    public record ExamView(Long id, Long clazzId, Long subjectId, String subjectName, String name,
                           LocalDate examDate, int fullScore, int entered, int studentCount,
                           BigDecimal avg, BigDecimal max, BigDecimal min) {
    }

    public record CreateExamRequest(
            @NotBlank(message = "请填写考试名称") @Size(max = 64, message = "考试名称不能超过 64 字") String name,
            @NotNull(message = "请选择考试日期") LocalDate examDate,
            @NotNull(message = "请填写满分") @Min(value = 1, message = "满分需在 1~300 之间")
            @Max(value = 300, message = "满分需在 1~300 之间") Integer fullScore,
            @NotNull(message = "请选择科目") Long subjectId) {
    }

    /** 录入表的一行：score 为 null 表示还没录 */
    public record ScoreRow(Long studentId, String name, String studentNo, BigDecimal score) {
    }

    public record ScoreSheet(ExamView exam, List<ScoreRow> rows) {
    }

    /** 批量保存：只提交有分的行；score 传 null 表示清除该学生的分数 */
    public record SaveScoresRequest(
            @NotNull(message = "缺少成绩数据") @Size(max = 200, message = "一次最多 200 条") List<ScoreEntry> scores) {
    }

    public record ScoreEntry(@NotNull(message = "缺少学生") Long studentId, BigDecimal score) {
    }

    /** 分数段分布（按百分制折算后分段） */
    public record BandStat(String label, int count) {
    }

    /** 排名行；warning 为 null 表示正常，否则是预警原因 */
    public record RankRow(int rank, Long studentId, String name, BigDecimal score, BigDecimal percent, String warning) {
    }

    /**
     * 一次考试的统计：平均/最高/最低/中位数、及格率、优秀率、分段分布、排名。
     * 及格 = 百分制 ≥60，优秀 = ≥85；预警见 {@link RankRow#warning()}。
     */
    public record ExamStats(ExamView exam, int entered, int total,
                            BigDecimal avg, BigDecimal max, BigDecimal min, BigDecimal median,
                            BigDecimal passRate, BigDecimal excellentRate,
                            List<BandStat> bands, List<RankRow> ranking, int warningCount) {
    }
}
