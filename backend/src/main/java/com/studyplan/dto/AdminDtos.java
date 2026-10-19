package com.studyplan.dto;

import java.time.LocalDateTime;

/**
 * 后台管理（UC-C-08 / UC-A-01~06）。
 *
 * <p>约定：
 * <ul>
 *   <li>用户管理只做"查看 + 启用/禁用"，不做删除（注销由用户自己在 UC-C-04 里发起）。</li>
 *   <li>题源审核以 question_audit 队列为准：通过 → question.audit_status=2，拒绝 → 0（不可用但保留）。</li>
 *   <li>公告复用 notification：type=SYSTEM、sub_type=ANNOUNCE 或 ANNOUNCE-{角色}、biz_id 为同一批次的组号。</li>
 *   <li>内容审核覆盖 qa_record 与 message 的 audit_status（1 正常 / 0 已拦截待处理）。</li>
 *   <li>AI 配置为只读展示：实际取值来自 application.yml / 环境变量，不落库。</li>
 * </ul>
 */
public final class AdminDtos {

    private AdminDtos() {
    }

    /** 概览：各表规模与待处理量 */
    public record Overview(long users, long students, long teachers, long parents, long admins,
                           long questions, long pendingAudits, long blockedContent,
                           long classes, long papers) {
    }

    public record UserRow(Long id, String phone, String role, String nickname, int status,
                          boolean locked, LocalDateTime lastLoginAt, LocalDateTime createTime) {
    }

    public record UserDetail(Long id, String phone, String role, String nickname, String avatar,
                             int status, int failCount, LocalDateTime lockedUntil, int tokenVersion,
                             LocalDateTime lastLoginAt, LocalDateTime createTime,
                             long wrongQuestions, long plans, long papers, long answers) {
    }

    /** status：1 启用 / 0 禁用 */
    public record StatusInput(Integer status) {
    }

    public record AuditRow(Long id, Long questionId, String stem, String type, Integer difficulty,
                           Long submitterId, String submitterName, String status, String opinion,
                           LocalDateTime submitAt, LocalDateTime auditAt) {
    }

    /** approve=true 通过（题目 audit_status 置 2）；false 拒绝（置 0），拒绝必须给 opinion */
    public record ReviewInput(Boolean approve, String opinion) {
    }

    public record KpRow(Long id, Long subjectId, Long parentId, String name, Integer level, long questionCount) {
    }

    public record KpInput(Long subjectId, Long parentId, String name, Integer level) {
    }

    public record KpUpdateInput(Long parentId, String name, Integer level) {
    }

    /** role 为空表示发给全部角色；只接受 STUDENT / TEACHER / PARENT */
    public record AnnouncementInput(String title, String content, String role) {
    }

    public record AnnouncementRow(Long groupId, String title, String content, String role,
                                  int receivers, LocalDateTime createTime) {
    }

    /** kind：QA 答疑记录 / MESSAGE 站内消息 */
    public record ContentRow(Long id, String kind, Long ownerId, String ownerName, String text,
                             Integer auditStatus, LocalDateTime createTime) {
    }

    /** auditStatus：1 恢复为正常 / 0 标记为拦截 */
    public record AuditStatusInput(Integer auditStatus) {
    }

    /** timeoutMillis 用毫秒：测试配置把超时压到 500ms，按秒取整会丢精度 */
    public record AiConfig(String provider, long timeoutMillis, int questionsPerMinute,
                           boolean mock, String note) {
    }
}
