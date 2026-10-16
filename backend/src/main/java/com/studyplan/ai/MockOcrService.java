package com.studyplan.ai;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.stereotype.Component;

/**
 * OCR 的本地 Mock：不看图片内容，从 4 道预置题干中挑一道返回，答辩演示效果与真实识别一致。
 * 为了能演示 / 测试各种分支，按原始文件名触发：
 * <ul>
 *   <li>文件名含 blur    → 未识别到文字（E1）</li>
 *   <li>文件名含 timeout → 服务不可用，进入重试队列（E2）</li>
 *   <li>文件名含 sample-N（N=1~4）→ 固定返回第 N 道预置题</li>
 *   <li>其他 → 按图片内容的哈希挑一道（同一张图结果固定）</li>
 * </ul>
 * 预置题：1、2、3 与题库中的题干一致（可自动匹配答案与知识点），其中 2 是演示学生错题本里已有的题（演示"疑似重复"）；
 * 4 不在题库中（演示按关键词推荐知识点）。
 */
@Component
public class MockOcrService implements OcrService {

    static final List<String> SAMPLES = List.of(
            "方程 x² - 5x + 6 = 0 的两根之和是多少？",
            "若一元二次方程 x² - 3x + k = 0 的两根之积为 2，则 k = ____。",
            "一次函数 y = 2x - 3 的图象与 y 轴交点坐标为？",
            "解方程：x² - 7x + 12 = 0，并写出解题过程。");

    private static final Pattern SAMPLE_HINT = Pattern.compile("sample-(\\d)");

    @Override
    public Optional<String> recognize(byte[] image, String originalName) {
        String name = originalName == null ? "" : originalName.toLowerCase(Locale.ROOT);
        if (name.contains("timeout")) {
            throw new OcrUnavailableException("Mock：模拟识别服务超时");
        }
        if (name.contains("blur")) {
            return Optional.empty();
        }
        Matcher m = SAMPLE_HINT.matcher(name);
        if (m.find()) {
            int n = Integer.parseInt(m.group(1));
            if (n >= 1 && n <= SAMPLES.size()) {
                return Optional.of(SAMPLES.get(n - 1));
            }
        }
        return Optional.of(SAMPLES.get(Math.floorMod(hash(image), SAMPLES.size())));
    }

    private static int hash(byte[] data) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(data);
            return ((d[0] & 0xff) << 8) | (d[1] & 0xff);
        } catch (NoSuchAlgorithmException e) {
            return data.length;
        }
    }
}
