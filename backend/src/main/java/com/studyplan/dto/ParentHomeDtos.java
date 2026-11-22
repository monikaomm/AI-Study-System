package com.studyplan.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 家长端首页与可见范围（UC-P-03 / UC-P-04 / UC-C-07）。
 * <p>家长首页原先只能拿到"孩子列表"，方案完成度、薄弱点、最近周报都要再点进去才知道；
 * overview 把这些按孩子聚合到一次响应里（每个孩子最多 3 条查询，孩子数上限 5）。</p>
 */
public final class ParentHomeDtos {

    private ParentHomeDtos() {
    }

    /** 每个孩子在首页卡片上要展示的概况；未授权或没有数据的部分为 null */
    public record ChildOverview(Long studentId, String nickname, String realName, String grade, String relation,
                                PlanBrief plan, WeakBrief weak, ReportBrief latestReport) {
    }

    /** 当前进行中的方案摘要；completionRate 为 0~100 的百分数 */
    public record PlanBrief(String period, String goal, int completedTasks, int totalTasks, BigDecimal completionRate,
                            String statusText, String deferredMessage, String adjustRequest) {
    }

    /** 薄弱点个数 + 掌握度最低的那个知识点 */
    public record WeakBrief(int count, String topKpName, BigDecimal topMastery) {
    }

    /** 最近一份学情周报的摘要 */
    public record ReportBrief(Long id, LocalDateTime generatedAt, int wrongTotal, BigDecimal correctRate,
                              BigDecimal planRate) {
    }

    /** 孩子授权给家长查看的模块（UC-C-07）；家长端据此隐藏无权查看的标签，避免点开就 403 */
    public record ChildVisibility(boolean plan, boolean wrong, boolean report, boolean qa) {
    }
}
