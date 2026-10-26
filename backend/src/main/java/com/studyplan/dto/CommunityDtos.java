package com.studyplan.dto;

import java.time.LocalDateTime;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * UC-C-06 班级社区。
 * <p>不新增表：一个班对应一条 {@code session}(type=COMMUNITY)，帖子与回复都写在 {@code message} 里，
 * 内容审核复用 {@code message.audit_status}（管理员后台的「内容审核」可以直接处理社区帖子）。
 */
public final class CommunityDtos {

    private CommunityDtos() {
    }

    /** 社区基本信息 */
    public record Community(
            Long clazzId,
            String clazzName,
            String teacherName,
            long postCount,
            boolean owner) {
    }

    /** 一条帖子 */
    public record Post(
            Long id,
            Long senderId,
            String senderName,
            String senderRole,
            String content,
            LocalDateTime sendTime,
            boolean mine,
            boolean blocked) {
    }

    public record PostRequest(
            @NotBlank(message = "内容不能为空")
            @Size(max = 500, message = "内容不能超过 500 字")
            String content) {
    }
}
