package com.studyplan.ai;

import java.util.ArrayList;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * 未配置真实大模型时的整卷识别 Mock：固定返回两页、一篇材料、两道题，
 * 用来把"多图上传 → 排页序 → 勾选 → 入库"这条链路跑通。
 */
@Component
@ConditionalOnProperty(prefix = "app.ai", name = "provider", havingValue = "mock", matchIfMissing = true)
public class MockPaperScanService implements PaperScanService {

    private static final Logger log = LoggerFactory.getLogger(MockPaperScanService.class);

    @Override
    public ScanResult scan(List<byte[]> images, List<String> names, ScanOptions options) {
        int n = images == null ? 0 : images.size();
        log.info("[Mock 整卷识别] 收到 {} 张图，自带配置={} → 返回示例数据", Math.max(1, n),
                options != null && options.apiKey() != null ? "有" : "无");
        List<PageInfo> pages = new ArrayList<>();
        for (int i = 1; i <= Math.max(1, n); i++) {
            pages.add(new PageInfo(i, i, i == 1 ? "passage" : "questions"));
        }
        List<Material> materials = List.of(new Material("示例阅读材料", 1, 1,
                "这是一段用于演示的阅读材料。配置 AI_PROVIDER=compatible 后即为真实识别的文章。"));
        List<DraftQuestion> questions = List.of(
                new DraftQuestion("已知抛物线 y = x² - 4x + 3，求它的顶点坐标与对称轴。",
                        List.of(), "顶点 (2, -1)，对称轴 x = 2",
                        "配方得 y = (x - 2)² - 1，所以顶点是 (2, -1)，对称轴为 x = 2。",
                        "SUBJECTIVE", "二次函数的图象与性质", 2, "1", List.of()),
                new DraftQuestion("下列各数中，最小的数是（　）",
                        List.of("A. -3", "B. 0", "C. 1", "D. -1"), "A",
                        "负数小于 0 和正数；-3 比 -1 更小，所以选 A。",
                        "CHOICE", "有理数的大小比较", 2, "2", List.of()));
        return new ScanResult(pages, materials, questions,
                "演示模式：以下为示例内容，配置 AI_PROVIDER=compatible 后即为真实识别结果");
    }
}
