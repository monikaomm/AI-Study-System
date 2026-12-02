package com.studyplan.ai;

import java.util.List;

/**
 * AI 讲解答疑（UC-S-13，决策 D8：预留接口 + 本地 Mock）。
 * 冲刺阶段用 {@link MockAiTutorService}；接入真实大模型时新增一个实现类并标 @Primary 即可，调用方不用改。
 * 调用方负责超时控制（app.ai.timeout）与敏感词拦截，实现类只管"给定上下文，返回分步讲解"。
 */
public interface AiTutorService {

    /**
     * 拼好的提问上下文。题目相关字段在按知识点提问时为空。
     */
    record Prompt(String askText, String stem, List<String> options, String answer, String analysis,
                  String kpName, String chapter) {
    }

    /**
     * @return 分步讲解（不含"AI 生成"标注，由调用方统一加）
     * @throws AiUnavailableException 服务不可用或出错（E2，调用方提示稍后再试）
     */
    String explain(Prompt prompt);

    /**
     * 拍题讲解：把图片直接交给视觉模型，先认题再讲思路（不直接甩答案）。
     *
     * @param image   题目图片（jpg/png/webp）
     * @param askText 学生附带的说明，可为空
     * @return 分步讲解
     * @throws AiUnavailableException 服务不可用或出错（例如没有视觉模型）
     */
    String explainPhoto(byte[] image, String askText);
}
