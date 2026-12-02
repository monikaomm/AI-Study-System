package com.studyplan.ai;

import java.util.List;

/**
 * 整页试卷识别（老师拍照/上传一张卷子 → 切题 → 结构化）。
 *
 * 与 {@link OcrService} 的区别：OCR 只把一张图转成一段文字（单题）；
 * 这里要识别版面、切出多道题，并给出题干/选项/答案/解析/题型/知识点。
 * 只用视觉大模型做（不做传统版面分析），印刷体卷子的准确率够用。
 */
public interface PaperScanService {

    /** 识别出的一道题；字段都可能为空，由老师在前端确认后再入库 */
    record DraftQuestion(String stem, List<String> options, String answer, String analysis,
                         String type, String kpName) {
    }

    record ScanResult(List<DraftQuestion> questions, String notice) {
    }

    /**
     * @param image      图片字节（jpg/png/webp）
     * @param filename   原始文件名，仅用于日志与提示
     * @return 识别出的题目列表；空列表表示这张图里没找到题目
     * @throws AiUnavailableException 模型不可用（调用方提示稍后重试）
     */
    ScanResult scan(byte[] image, String filename);
}
