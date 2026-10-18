package com.studyplan.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/** 成绩查询（UC-S-03）与学习数据成长档案（UC-S-14） */
public final class GrowthDtos {

    private GrowthDtos() {
    }

    /**
     * 一份交过的卷子。percent 为百分制得分（总分为 0 时为空）；
     * level：EXCELLENT 优秀 / GOOD 良好 / PASS 及格 / IMPROVE 待提高 / PENDING 待批阅（还有主观题没批完）；
     * comment 为鼓励评语，与上一份同类卷子比较进退。
     */
    public record ScoreItem(Long paperId, String type, String title, LocalDateTime submitAt, int score, int totalScore,
                            BigDecimal percent, String level, String levelText, int answered, int correct, int pending,
                            String comment) {
    }

    /** 汇总：只算已批完的；trend 为最近 10 份（旧 → 新）的百分制得分 */
    public record ScoreSummary(int count, BigDecimal average, BigDecimal best, List<BigDecimal> trend) {
    }

    public record ScorePage(ScoreSummary summary, List<ScoreItem> records, long total, long page, long size) {
    }

    /** 某一天是否学习过（日历格子） */
    public record DayMark(LocalDate date, boolean active) {
    }

    /**
     * 一个统计周期（周或月）：作答题数、正确率（%）、新增错题、复习到"已掌握"的错题、打卡次数
     */
    public record PeriodStat(String label, LocalDate from, LocalDate to, int answered, BigDecimal correctRate,
                             int newWrong, int mastered, int checkins) {
    }

    /**
     * 成长档案。currentStreak：截至今天（今天还没学则截至昨天）的连续学习天数；longestStreak：历史最长；
     * calendar：最近 30 天；weekly 最近 8 周、monthly 最近 6 个月（旧 → 新）；totals 为累计。
     */
    public record Growth(LocalDate today, boolean activeToday, int currentStreak, int longestStreak, int activeDays,
                         List<DayMark> calendar, List<PeriodStat> weekly, List<PeriodStat> monthly, Totals totals) {
    }

    public record Totals(int answered, BigDecimal correctRate, int wrongCollected, int mastered, int papers,
                         int checkins, int questionsAsked) {
    }
}
