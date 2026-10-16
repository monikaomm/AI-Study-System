package com.studyplan.dto;

import java.time.LocalDateTime;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** 班级管理（UC-T-02）与加入班级（UC-S-11） */
public final class ClassDtos {

    private ClassDtos() {
    }

    /** 班级名称 1~20 字（按去掉首尾空格后的字符数计） */
    public record CreateClassRequest(
            @NotBlank(message = "请填写班级名称") @Size(max = 64, message = "班级名称不能超过 20 字") String name,
            @Size(max = 16, message = "年级不能超过 16 个字符") String grade,
            Long subjectId) {
    }

    /** warning：同一教师已有同名班级时的提示（E2，允许创建） */
    public record ClassView(Long id, String name, String grade, Long subjectId, String subjectName, String inviteCode,
                            int memberCount, int pendingCount, LocalDateTime codeResetAt, LocalDateTime createdAt,
                            String warning) {
    }

    public record MemberView(Long studentId, String nickname, String realName, String studentNo, int wrongCount,
                             LocalDateTime activeAt, LocalDateTime joinedAt) {
    }

    /** status：PENDING 待确认 / APPROVED 已通过 / REJECTED 已拒绝 */
    public record JoinRequestView(Long id, Long studentId, String nickname, String realName, String status,
                                  LocalDateTime applyAt, LocalDateTime handleAt, String reason) {
    }

    public record RejectRequest(@Size(max = 64, message = "拒绝原因不能超过 64 个字符") String reason) {
    }

    /** 邀请码：6 位字母或数字 */
    public record JoinRequest(
            @NotBlank(message = "请输入邀请码") @Pattern(regexp = "^[A-Za-z0-9]{6}$", message = "邀请码无效") String inviteCode) {
    }

    /** status：PENDING 已申请，等待教师确认 / MEMBER 已在班级中 */
    public record JoinResult(Long clazzId, String className, String status, String message) {
    }

    /** 学生视角的班级；status：MEMBER 已加入 / PENDING 待确认 / REJECTED 被拒绝 */
    public record MyClassView(Long clazzId, String name, String grade, String teacherName, String status,
                              LocalDateTime joinedAt, LocalDateTime applyAt, String reason) {
    }

    /** 班级弱项（组卷时一键带入）：studentCount = 该知识点为弱项的学生数 */
    public record ClassWeakPoint(Long kpId, String kpName, Long subjectId, int studentCount, int errorCount) {
    }
}
