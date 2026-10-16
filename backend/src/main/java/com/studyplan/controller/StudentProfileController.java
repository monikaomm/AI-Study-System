package com.studyplan.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.studyplan.common.ApiResponse;
import com.studyplan.entity.StudentProfile;
import com.studyplan.mapper.StudentProfileMapper;
import com.studyplan.security.RequireRole;
import com.studyplan.security.Role;
import com.studyplan.security.UserContext;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** 学生档案：注册时可跳过年级 / 学校，首次做题前必须补全年级（UC-S-01） */
@Tag(name = "学生档案")
@RestController
@RequestMapping("/api/student/profile")
@RequireRole(Role.STUDENT)
public class StudentProfileController {

    public record ProfileView(String realName, String grade, String school, String studentNo) {
    }

    public record ProfileUpdate(
            @Size(max = 32, message = "姓名不能超过 32 个字符") String realName,
            @NotBlank(message = "请选择年级") @Size(max = 16, message = "年级不能超过 16 个字符") String grade,
            @Size(max = 64, message = "学校名称不能超过 64 个字符") String school) {
    }

    private final StudentProfileMapper profileMapper;

    public StudentProfileController(StudentProfileMapper profileMapper) {
        this.profileMapper = profileMapper;
    }

    @Operation(summary = "查看我的档案")
    @GetMapping
    public ApiResponse<ProfileView> get() {
        StudentProfile p = findOrCreate(UserContext.userId());
        return ApiResponse.ok(new ProfileView(p.getRealName(), p.getGrade(), p.getSchool(), p.getStudentNo()));
    }

    @Operation(summary = "完善 / 修改档案", description = "年级必填")
    @PutMapping
    public ApiResponse<ProfileView> update(@Valid @RequestBody ProfileUpdate req) {
        StudentProfile p = findOrCreate(UserContext.userId());
        p.setRealName(trimToNull(req.realName()));
        p.setGrade(req.grade().trim());
        p.setSchool(trimToNull(req.school()));
        profileMapper.updateById(p);
        return ApiResponse.ok(new ProfileView(p.getRealName(), p.getGrade(), p.getSchool(), p.getStudentNo()));
    }

    private StudentProfile findOrCreate(Long userId) {
        StudentProfile p = profileMapper.selectOne(new LambdaQueryWrapper<StudentProfile>()
                .eq(StudentProfile::getUserId, userId));
        if (p == null) {
            p = new StudentProfile();
            p.setUserId(userId);
            profileMapper.insert(p);
        }
        return p;
    }

    private static String trimToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
