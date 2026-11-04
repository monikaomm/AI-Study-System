package com.studyplan.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 每周一 08:00（北京时间）生成上周学情周报（UC-P-04 业务规则）。测试环境通过 app.analysis.weekly-job-enabled=false 关闭。 */
@Component
@ConditionalOnProperty(prefix = "app.analysis", name = "weekly-job-enabled", havingValue = "true", matchIfMissing = true)
public class WeeklyReportJob {

    private static final Logger log = LoggerFactory.getLogger(WeeklyReportJob.class);

    private final ReportService reportService;

    public WeeklyReportJob(ReportService reportService) {
        this.reportService = reportService;
    }

    // 每日补偿上周漏生成/失败的报告；数据库唯一周次保证不会重复发送。
    @Scheduled(cron = "0 0 8 * * *", zone = "Asia/Shanghai")
    public void run() {
        log.info("学情周报：已为 {} 名学生生成上周周报", reportService.generateWeeklyForAll());
    }
}
