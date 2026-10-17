package com.studyplan.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.studyplan.common.ApiResponse;
import com.studyplan.common.PageResult;
import com.studyplan.dto.NotificationDtos.NotificationView;
import com.studyplan.dto.NotificationDtos.ReadAllResult;
import com.studyplan.dto.NotificationDtos.UnreadCount;
import com.studyplan.security.UserContext;
import com.studyplan.service.NotificationService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;

@Tag(name = "消息中心", description = "UC-C-05：三端共用，只能看到发给自己的通知；学习提醒到点后才出现")
@RestController
@RequestMapping("/api/notifications")
public class NotificationController {

    private final NotificationService notifications;

    public NotificationController(NotificationService notifications) {
        this.notifications = notifications;
    }

    @Operation(summary = "通知列表", description = "按时间倒序；type 可选 SYSTEM / HOMEWORK / WEEKLY / BIND / FEEDBACK / REMIND")
    @GetMapping
    public ApiResponse<PageResult<NotificationView>> list(
            @RequestParam(required = false)
            @Pattern(regexp = "^(SYSTEM|HOMEWORK|WEEKLY|BIND|FEEDBACK|REMIND)$", message = "通知类型不正确") String type,
            @RequestParam(defaultValue = "false") boolean unreadOnly,
            @RequestParam(defaultValue = "1") @Min(value = 1, message = "页码从 1 开始") long page,
            @RequestParam(defaultValue = "20")
            @Min(value = 1, message = "每页 1~50 条") @Max(value = 50, message = "每页 1~50 条") long size) {
        return ApiResponse.ok(notifications.list(UserContext.userId(), type, unreadOnly, page, size));
    }

    @Operation(summary = "未读数", description = "首页角标用")
    @GetMapping("/unread-count")
    public ApiResponse<UnreadCount> unreadCount() {
        return ApiResponse.ok(new UnreadCount(notifications.unreadCount(UserContext.userId())));
    }

    @Operation(summary = "标为已读", description = "不是本人的通知返回 403")
    @PostMapping("/{id}/read")
    public ApiResponse<NotificationView> read(@PathVariable Long id) {
        return ApiResponse.ok(notifications.markRead(UserContext.userId(), id));
    }

    @Operation(summary = "全部标为已读")
    @PostMapping("/read-all")
    public ApiResponse<ReadAllResult> readAll() {
        return ApiResponse.ok(new ReadAllResult(notifications.markAllRead(UserContext.userId())));
    }
}
