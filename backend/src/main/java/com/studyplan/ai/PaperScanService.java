package com.studyplan.ai;

import java.util.List;

/**
 * 整卷识别：老师拍一组照片（顺序可能乱）→ 切题 → 结构化。
 *
 * 分两段跑，为的是快：
 *   第一段 每页并发转写文字（视觉模型只"抄"不"想"，输出短、并发跑）
 *   第二段 把各页文字交给文本模型一次切题（便宜、快，且能换任意文本模型）
 * 这样跨页文章、乱序上传都能对上，也不用一个请求吞下五张图。
 */
public interface PaperScanService {

    /**
     * 识别出的一道题；字段都可能为空，由老师在前端确认后再入库。
     * warnings 是服务端对"这一题可能切歪了"的提示（题干过短、吞了选项等），
     * 只为让老师注意，不阻止入库。
     */
    record DraftQuestion(String stem, List<String> options, String answer, String analysis,
                         String type, String kpName, Integer pageNo, String no, List<String> warnings) {
    }

    /** 阅读材料的正文（阅读理解的题离开文章没法做，所以单独给出来） */
    record Material(String title, Integer pageFrom, Integer pageTo, String text) {
    }

    /** 上传的第 index 张图（从 1 开始）对应卷面第 pageNo 页，内容是文章 / 题目 / 两者都有 */
    record PageInfo(int index, Integer pageNo, String kind) {
    }

    record ScanResult(List<PageInfo> pages, List<Material> materials, List<DraftQuestion> questions,
                      String notice) {
    }

    /**
     * 调用参数：老师自带了 AI 配置就用他的，null 表示用全局配置。
     * endpoint/apiKey/model 都为空时退回全局。
     */
    record ScanOptions(String endpoint, String apiKey, String textModel, String visionModel) {
        public static final ScanOptions DEFAULT = new ScanOptions(null, null, null, null);
    }

    /**
     * @param images 图片字节（jpg/png/webp），按上传顺序
     * @param names  原始文件名，仅用于日志与提示
     * @param options 自带 key 时使用；传 DEFAULT 即用全局配置
     */
    ScanResult scan(List<byte[]> images, List<String> names, ScanOptions options);
}
