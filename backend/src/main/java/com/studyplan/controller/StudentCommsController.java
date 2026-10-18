package com.studyplan.controller;

import java.util.List;
import java.util.Map;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.studyplan.common.ApiResponse;
import com.studyplan.dto.MessageDtos.MyTeacher;
import com.studyplan.dto.MessageDtos.ToTeacherRequest;
import com.studyplan.security.RequireRole;
import com.studyplan.security.Role;
import com.studyplan.security.UserContext;
import com.studyplan.service.MessageService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

/** UC-T-11 通讯（学生一侧，UC-C-06：学生只能联系本班老师）。之后的收发、确认收到都走 /api/conversations。 */
@Tag(name = "学生端 · 老师消息", description = "UC-T-11 / UC-C-06 师生私聊")
@RestController
@RequestMapping("/api/student")
@RequireRole(Role.STUDENT)
public class StudentCommsController {

    private final MessageService messages;

    public StudentCommsController(MessageService messages) {
        this.messages = messages;
    }

    @Operation(summary = "我的老师", description = "我所在班级的老师，一个班一行")
    @GetMapping("/teachers")
    public ApiResponse<List<MyTeacher>> teachers() {
        return ApiResponse.ok(messages.studentTeachers(UserContext.userId()));
    }

    @Operation(summary = "给老师发私信", description = "只能发给自己班的老师，否则 403；含敏感内容 400 SENSITIVE_CONTENT；返回会话 id")
    @PostMapping("/messages")
    public ApiResponse<Map<String, Long>> toTeacher(@Valid @RequestBody ToTeacherRequest req) {
        return ApiResponse.ok(Map.of("conversationId", messages.studentToTeacher(UserContext.userId(), req.teacherId(), req.content())));
    }
}
