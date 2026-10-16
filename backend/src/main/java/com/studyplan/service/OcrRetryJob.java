package com.studyplan.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 每分钟处理一次 OCR 重试队列（UC-S-05 E2）。测试环境通过 app.ocr.retry-job-enabled=false 关闭。 */
@Component
@ConditionalOnProperty(prefix = "app.ocr", name = "retry-job-enabled", havingValue = "true", matchIfMissing = true)
public class OcrRetryJob {

    private static final Logger log = LoggerFactory.getLogger(OcrRetryJob.class);

    private final PhotoEntryService photoEntryService;

    public OcrRetryJob(PhotoEntryService photoEntryService) {
        this.photoEntryService = photoEntryService;
    }

    @Scheduled(initialDelay = 60_000, fixedDelay = 60_000)
    public void run() {
        try {
            int n = photoEntryService.processRetryQueue();
            if (n > 0) {
                log.info("OCR 重试队列：本次处理 {} 张图片", n);
            }
        } catch (RuntimeException e) {
            log.warn("OCR 重试队列处理失败", e);
        }
    }
}
