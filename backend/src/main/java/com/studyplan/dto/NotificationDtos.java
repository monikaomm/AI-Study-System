package com.studyplan.dto;

import java.time.LocalDateTime;

/** 消息中心与通知（UC-C-05） */
public final class NotificationDtos {

    private NotificationDtos() {
    }

    /**
     * at：展示时间 = 计划提醒时间（学习提醒）或创建时间；还没到提醒时间的不会出现在列表里。
     * bizId 由前端按 type 决定跳转：HOMEWORK → 作业 / 试卷，REMIND·PLAN → 学习方案，WEEKLY → 学情周报，SYSTEM·JOIN_* → 班级。
     */
    public record NotificationView(Long id, String type, String subType, String title, String content, Long bizId,
                                   boolean read, LocalDateTime at) {
    }

    public record UnreadCount(long count) {
    }

    public record ReadAllResult(int updated) {
    }
}
