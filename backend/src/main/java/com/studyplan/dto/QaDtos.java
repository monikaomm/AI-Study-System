package com.studyplan.dto;

import java.time.LocalDateTime;

import jakarta.validation.constraints.Size;

/** AI 讲解答疑（UC-S-13）与家长查看答疑记录（UC-P-07） */
public final class QaDtos {

    private QaDtos() {
    }

    public static final String AI_NOTICE = "AI 生成，仅供参考";

    /**
     * 提问：askText 1~500 字（E1，服务端去掉首尾空白后再判断）；
     * 针对一道错题（wrongQuestionId）、一道题（questionId）或一个知识点（kpId）提问，至少给一个。
     */
    public record AskRequest(
            @Size(max = 500, message = "提问不能超过 500 字") String askText,
            Long wrongQuestionId,
            Long questionId,
            Long kpId) {
    }

    /**
     * 一条答疑。status：ANSWERED 已讲解 / PENDING AI 超时未回答，可重发（E2）。
     * aiAnswer 开头已带"（AI 生成，仅供参考）"；aiNotice 单独给出便于前端醒目标注。
     */
    public record QaView(Long id, Long questionId, String questionStem, Long kpId, String kpName, String askText,
                        String aiAnswer, String aiNotice, String status, LocalDateTime createTime,
                        LocalDateTime answeredAt) {
    }
}
