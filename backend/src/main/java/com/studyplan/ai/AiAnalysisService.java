package com.studyplan.ai;

/**
 * 根据题干推荐科目 / 知识点 / 题型（UC-S-05 第 4 步，决策 D8：预留接口 + 本地 Mock）。
 * 推荐结果只是候选，学生在确认页可以修改。
 */
public interface AiAnalysisService {

    /**
     * 各字段都可能为 null（识别不出就不推荐）。
     * matchedQuestionId / correctAnswer：题干与题库中某题一致时给出，便于自动带出正确答案。
     */
    record Suggestion(Long subjectId, Long kpId, String questionType, Long matchedQuestionId, String correctAnswer) {
    }

    Suggestion analyze(String stem);
}
