package com.studyplan.ai;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * 未配置真实大模型时的整卷识别 Mock：固定返回两道题，
 * 用来把"上传 → 识别 → 勾选 → 入库"这条链路跑通。
 */
@Component
@ConditionalOnProperty(prefix = "app.ai", name = "provider", havingValue = "mock", matchIfMissing = true)
public class MockPaperScanService implements PaperScanService {

    private static final Logger log = LoggerFactory.getLogger(MockPaperScanService.class);

    private static final List<DraftQuestion> SAMPLE = List.of(
            new DraftQuestion(
                    "已知抛物线 y = x² - 4x + 3，求它的顶点坐标与对称轴。",
                    List.of(),
                    "顶点 (2, -1)，对称轴 x = 2",
                    "配方得 y = (x - 2)² - 1，所以顶点是 (2, -1)，对称轴为 x = 2。",
                    "SUBJECTIVE",
                    "二次函数的图象与性质"),
            new DraftQuestion(
                    "下列各数中，最小的数是（　）",
                    List.of("A. -3", "B. 0", "C. 1", "D. -1"),
                    "A",
                    "负数小于 0 和正数；-3 比 -1 更小，所以选 A。",
                    "CHOICE",
                    "有理数的大小比较"));

    @Override
    public ScanResult scan(byte[] image, String filename) {
        log.info("[Mock 整卷识别] 文件={} 大小={}B → 返回 {} 道示例题",
                filename, image == null ? 0 : image.length, SAMPLE.size());
        return new ScanResult(SAMPLE, "演示模式：以下为示例题目，配置 AI_PROVIDER=compatible 后即为真实识别结果");
    }
}
