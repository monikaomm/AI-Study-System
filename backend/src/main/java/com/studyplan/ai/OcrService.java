package com.studyplan.ai;

import java.util.Optional;

/**
 * 题目 OCR 识别（决策 D8：预留接口 + 本地 Mock）。
 * 冲刺阶段用 MockOcrService；接入真实服务时新增一个实现类（如 AliyunOcrService）并标 @Primary 即可，调用方不用改。
 */
public interface OcrService {

    /**
     * @return 识别出的题干文字；Optional.empty() 表示图片里没有可识别的文字（模糊、空白等，UC-S-05 E1）
     * @throws OcrUnavailableException 服务不可用或出错，调用方会降级为手动录入并放入重试队列（E2）
     */
    Optional<String> recognize(byte[] image, String originalName);
}
