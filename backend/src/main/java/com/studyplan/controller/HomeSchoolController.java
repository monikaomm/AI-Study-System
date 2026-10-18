package com.studyplan.controller;

import java.util.List;
import java.util.Map;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import com.studyplan.common.ApiResponse;
import com.studyplan.dto.MessageDtos.ClassNoticeRequest;
import com.studyplan.dto.MessageDtos.FeedbackRequest;
import com.studyplan.dto.MessageDtos.NoticeResult;
import com.studyplan.dto.MessageDtos.ParentMessageRequest;
import com.studyplan.dto.MessageDtos.StudentParents;
import com.studyplan.dto.MessageDtos.TeacherRef;
import com.studyplan.security.RequireRole;
import com.studyplan.security.Role;
import com.studyplan.security.UserContext;
import com.studyplan.service.MessageService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

/** 发起家校沟通：教师选学生和家长发反馈、发班级通知；家长选孩子的老师发消息。之后的往来走 /api/conversations */
@Tag(name = "家校沟通 · 发起", description = "UC-T-12 / UC-P-08：教师只能给本班学生的家长发；家长只能联系孩子的任课老师")
@RestController
public class HomeSchoolController {

    private final MessageService messages;

    public HomeSchoolController(MessageService messages) {
        this.messages = messages;
    }

    @Operation(summary = "本班学生与家长", description = "parents 为空即该生暂无绑定家长（E1）")
    @GetMapping("/api/teacher/classes/{clazzId}/parents")
    @RequireRole(Role.TEACHER)
    public ApiResponse<List<StudentParents>> classParents(@PathVariable Long clazzId) {
        return ApiResponse.ok(messages.classParents(UserContext.userId(), clazzId));
    }

    @Operation(summary = "给家长发学习反馈",
            description = "withCard=true 附上该生学情卡片（近 7 天错题、弱项 TOP 3）；学生不在本人班级 403；"
                    + "该生没有家长 409 NO_PARENT（E1）；这位家长已解绑 409 PARENT_UNBOUND（E4）；返回会话 id")
    @PostMapping("/api/teacher/feedback")
    @RequireRole(Role.TEACHER)
    public ApiResponse<Map<String, Long>> feedback(@Valid @RequestBody FeedbackRequest req) {
        return ApiResponse.ok(Map.of("conversationId", messages.sendFeedback(UserContext.userId(), req)));
    }

    @Operation(summary = "发班级通知", description = "本班学生和他们已绑定的家长各收到一条消息中心通知（SYSTEM / CLASS_NOTICE）；同一班 1 分钟内只能发一次")
    @PostMapping("/api/teacher/classes/{clazzId}/notices")
    @RequireRole(Role.TEACHER)
    public ApiResponse<NoticeResult> notice(@PathVariable Long clazzId, @Valid @RequestBody ClassNoticeRequest req) {
        return ApiResponse.ok(messages.classNotice(UserContext.userId(), clazzId, req));
    }

    @Operation(summary = "孩子的任课老师", description = "每个已绑定孩子所在班级的老师")
    @GetMapping("/api/parent/teachers")
    @RequireRole(Role.PARENT)
    public ApiResponse<List<TeacherRef>> teachers() {
        return ApiResponse.ok(messages.parentTeachers(UserContext.userId()));
    }

    @Operation(summary = "给老师发消息", description = "只能发给孩子的任课老师，否则 403；返回会话 id")
    @PostMapping("/api/parent/messages")
    @RequireRole(Role.PARENT)
    public ApiResponse<Map<String, Long>> toTeacher(@Valid @RequestBody ParentMessageRequest req) {
        return ApiResponse.ok(Map.of("conversationId", messages.sendToTeacher(UserContext.userId(), req.teacherId(), req.content())));
    }
}
