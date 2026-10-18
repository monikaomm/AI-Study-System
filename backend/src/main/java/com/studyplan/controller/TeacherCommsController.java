package com.studyplan.controller;

import java.util.List;
import java.util.Map;

import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.studyplan.common.ApiResponse;
import com.studyplan.dto.MessageDtos.ConversationView;
import com.studyplan.dto.MessageDtos.GroupCreateRequest;
import com.studyplan.dto.MessageDtos.GroupMember;
import com.studyplan.dto.MessageDtos.GroupMembersRequest;
import com.studyplan.dto.MessageDtos.ToStudentRequest;
import com.studyplan.security.RequireRole;
import com.studyplan.security.Role;
import com.studyplan.security.UserContext;
import com.studyplan.service.GroupChatService;
import com.studyplan.service.MessageService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

/**
 * UC-T-11 通讯（教师端）：给本班学生发私信、建师生群与管理成员。之后的收发都走 /api/conversations。
 * 社区（UC-T-11 的第三部分）依赖内容审核（UC-A-06，P2），本轮不做。
 */
@Tag(name = "教师端 · 通讯", description = "UC-T-11 师生私聊、师生群")
@RestController
@RequestMapping("/api/teacher")
@RequireRole(Role.TEACHER)
public class TeacherCommsController {

    private final MessageService messages;
    private final GroupChatService groups;

    public TeacherCommsController(MessageService messages, GroupChatService groups) {
        this.messages = messages;
        this.groups = groups;
    }

    @Operation(summary = "给本班学生发私信", description = "学生不在自己班里与学生不存在同样 403；返回会话 id")
    @PostMapping("/student-messages")
    public ApiResponse<Map<String, Long>> toStudent(@Valid @RequestBody ToStudentRequest req) {
        return ApiResponse.ok(Map.of("conversationId", messages.sendToStudent(UserContext.userId(), req.studentId(), req.content())));
    }

    @Operation(summary = "建师生群", description = "从自己的一个班里拉人：studentIds 为空 = 全班；群名 0~30 字，默认「班名 班级群」；空班 409 CLASS_EMPTY")
    @PostMapping("/groups")
    public ApiResponse<ConversationView> createGroup(@Valid @RequestBody GroupCreateRequest req) {
        return ApiResponse.ok(groups.create(UserContext.userId(), req));
    }

    @Operation(summary = "群成员", description = "只有群主能看；别人的群与不存在的群同样 403")
    @GetMapping("/groups/{id}/members")
    public ApiResponse<List<GroupMember>> members(@PathVariable Long id) {
        return ApiResponse.ok(groups.members(UserContext.userId(), id));
    }

    @Operation(summary = "拉学生进群", description = "只能拉自己班里的学生；已在群里的跳过")
    @PostMapping("/groups/{id}/members")
    public ApiResponse<List<GroupMember>> addMembers(@PathVariable Long id, @Valid @RequestBody GroupMembersRequest req) {
        return ApiResponse.ok(groups.addMembers(UserContext.userId(), id, req.studentIds()));
    }

    @Operation(summary = "移出群成员", description = "不能移出群主；历史消息保留")
    @DeleteMapping("/groups/{id}/members/{userId}")
    public ApiResponse<List<GroupMember>> removeMember(@PathVariable Long id, @PathVariable Long userId) {
        return ApiResponse.ok(groups.removeMember(UserContext.userId(), id, userId));
    }
}
