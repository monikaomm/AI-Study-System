package com.studyplan.controller;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.studyplan.common.ApiResponse;
import com.studyplan.entity.FamilyBinding;
import com.studyplan.entity.StudentProfile;
import com.studyplan.entity.User;
import com.studyplan.mapper.FamilyBindingMapper;
import com.studyplan.mapper.StudentProfileMapper;
import com.studyplan.mapper.UserMapper;
import com.studyplan.security.RequireRole;
import com.studyplan.security.Role;
import com.studyplan.security.UserContext;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/** 家长端：冲刺阶段只提供首页需要的"已绑定的孩子"，学情查看等功能在后续迭代实现（均为只读，决策 D1）。 */
@Tag(name = "家长端")
@RestController
@RequestMapping("/api/parent")
@RequireRole(Role.PARENT)
public class ParentController {

    public record ChildView(Long studentId, String nickname, String realName, String grade, String relation) {
    }

    private final FamilyBindingMapper bindingMapper;
    private final UserMapper userMapper;
    private final StudentProfileMapper profileMapper;

    public ParentController(FamilyBindingMapper bindingMapper, UserMapper userMapper, StudentProfileMapper profileMapper) {
        this.bindingMapper = bindingMapper;
        this.userMapper = userMapper;
        this.profileMapper = profileMapper;
    }

    @Operation(summary = "已绑定的孩子")
    @GetMapping("/children")
    public ApiResponse<List<ChildView>> children() {
        List<FamilyBinding> bindings = bindingMapper.selectList(new LambdaQueryWrapper<FamilyBinding>()
                .eq(FamilyBinding::getParentId, UserContext.userId())
                .eq(FamilyBinding::getStatus, "BOUND"));
        if (bindings.isEmpty()) {
            return ApiResponse.ok(List.of());
        }
        List<Long> ids = bindings.stream().map(FamilyBinding::getStudentId).toList();
        Map<Long, User> users = userMapper.selectBatchIds(ids).stream()
                .collect(Collectors.toMap(User::getId, Function.identity()));
        Map<Long, StudentProfile> profiles = profileMapper.selectList(new LambdaQueryWrapper<StudentProfile>()
                        .in(StudentProfile::getUserId, ids)).stream()
                .collect(Collectors.toMap(StudentProfile::getUserId, Function.identity()));
        return ApiResponse.ok(bindings.stream()
                .filter(b -> users.containsKey(b.getStudentId()) && users.get(b.getStudentId()).getDeletedAt() == null)
                .map(b -> {
                    User u = users.get(b.getStudentId());
                    StudentProfile p = profiles.get(b.getStudentId());
                    return new ChildView(u.getId(), u.getNickname(), p == null ? null : p.getRealName(),
                            p == null ? null : p.getGrade(), b.getRelation());
                })
                .toList());
    }
}
