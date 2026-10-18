package com.studyplan.controller;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.studyplan.common.ApiResponse;
import com.studyplan.dto.MessageDtos.ConversationView;
import com.studyplan.dto.MessageDtos.MessagePage;
import com.studyplan.dto.MessageDtos.MessageView;
import com.studyplan.dto.MessageDtos.SendRequest;
import com.studyplan.dto.NotificationDtos.UnreadCount;
import com.studyplan.security.RequireRole;
import com.studyplan.security.Role;
import com.studyplan.security.UserContext;
import com.studyplan.service.MessageService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

@Tag(name = "家校沟通 · 会话", description = "UC-T-12 / UC-P-08：教师与家长共用；只能看自己参与的会话，否则 403")
@RestController
@RequestMapping("/api/conversations")
@RequireRole({Role.TEACHER, Role.PARENT})
public class ConversationController {

    private final MessageService messages;

    public ConversationController(MessageService messages) {
        this.messages = messages;
    }

    @Operation(summary = "我的会话", description = "按最近消息倒序；私聊的 unread 为对方发来未读的条数，群聊不计未读")
    @GetMapping
    public ApiResponse<List<ConversationView>> list() {
        return ApiResponse.ok(messages.conversations(UserContext.userId()));
    }

    @Operation(summary = "未读消息数", description = "所有私聊里对方发来、还没读的条数")
    @GetMapping("/unread-count")
    public ApiResponse<UnreadCount> unread() {
        return ApiResponse.ok(new UnreadCount(messages.unreadCount(UserContext.userId())));
    }

    @Operation(summary = "会话消息", description = "每页 30 条、时间正序；before 传最早一条的 id 往前翻；打开即把对方发来的标为已读")
    @GetMapping("/{id}/messages")
    public ApiResponse<MessagePage> messages(@PathVariable Long id, @RequestParam(required = false) Long before) {
        return ApiResponse.ok(messages.messages(UserContext.userId(), id, before));
    }

    @Operation(summary = "回复",
            description = "1~500 字（E2）；每人每分钟最多 10 条，超过 429 TOO_FREQUENT（E3）；家长已解绑 409 PARENT_UNBOUND 不投递（E4）；"
                    + "对方已注销 409 PEER_GONE；群聊只有创建的老师能发 409 READ_ONLY")
    @PostMapping("/{id}/messages")
    public ApiResponse<MessageView> reply(@PathVariable Long id, @Valid @RequestBody SendRequest req) {
        return ApiResponse.ok(messages.reply(UserContext.userId(), id, req.content()));
    }
}
