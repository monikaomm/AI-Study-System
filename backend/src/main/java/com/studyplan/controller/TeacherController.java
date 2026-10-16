package com.studyplan.controller;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.studyplan.common.ApiResponse;
import com.studyplan.entity.Clazz;
import com.studyplan.mapper.ClazzMapper;
import com.studyplan.security.RequireRole;
import com.studyplan.security.Role;
import com.studyplan.security.UserContext;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/** 教师端：冲刺阶段只提供工作台首页需要的"我的班级"，其余教师功能（组卷、布置作业）在后续迭代实现。 */
@Tag(name = "教师端")
@RestController
@RequestMapping("/api/teacher")
@RequireRole(Role.TEACHER)
public class TeacherController {

    public record ClassView(Long id, String name, String grade, String inviteCode, Integer memberCount) {
    }

    private final ClazzMapper clazzMapper;

    public TeacherController(ClazzMapper clazzMapper) {
        this.clazzMapper = clazzMapper;
    }

    @Operation(summary = "我的班级")
    @GetMapping("/classes")
    public ApiResponse<List<ClassView>> myClasses() {
        List<Clazz> list = clazzMapper.selectList(new LambdaQueryWrapper<Clazz>()
                .eq(Clazz::getTeacherId, UserContext.userId())
                .isNull(Clazz::getDeletedAt)
                .orderByAsc(Clazz::getId));
        return ApiResponse.ok(list.stream()
                .map(c -> new ClassView(c.getId(), c.getName(), c.getGrade(), c.getInviteCode(), c.getMemberCount()))
                .toList());
    }
}
