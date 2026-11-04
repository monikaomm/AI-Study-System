package com.studyplan.controller;

import org.springframework.web.bind.annotation.*;
import org.springframework.transaction.annotation.Transactional;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.studyplan.common.ApiResponse;
import com.studyplan.common.BizException;
import com.studyplan.common.PageResult;
import com.studyplan.common.Texts;
import com.studyplan.entity.Clazz;
import com.studyplan.mapper.ClazzMapper;
import com.studyplan.security.RequireRole;
import com.studyplan.security.Role;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

/** 仅维护班级基本资料和学校归属；教师归属保留，避免破坏已发布作业的所有权。 */
@RestController
@RequireRole(Role.ADMIN)
@RequestMapping("/api/admin/classes")
public class AdminClassController {
    private final ClazzMapper classes;
    public AdminClassController(ClazzMapper classes) { this.classes = classes; }
    public record ClassRow(Long id, String name, String grade, String school, Long teacherId, Integer memberCount) {}
    public record ClassInput(@NotBlank @Size(max = 20) String name,
                             @Size(max = 16) String grade, @Size(max = 64) String school) {}
    private static ClassRow row(Clazz c) {
        return new ClassRow(c.getId(), c.getName(), c.getGrade(), c.getSchool(), c.getTeacherId(), c.getMemberCount());
    }

    @GetMapping
    public ApiResponse<PageResult<ClassRow>> list(@RequestParam(defaultValue = "1") @Min(1) long page,
                                                 @RequestParam(defaultValue = "20") @Min(1) @Max(100) long size,
                                                 @RequestParam(required = false) String keyword) {
        String key = Texts.trimToNull(keyword);
        var query = new LambdaQueryWrapper<Clazz>().isNull(Clazz::getDeletedAt).orderByDesc(Clazz::getId);
        if (key != null) query.and(q -> q.like(Clazz::getName, key).or().like(Clazz::getSchool, key));
        var result = classes.selectPage(new Page<>(page, size), query);
        return ApiResponse.ok(new PageResult<>(result.getRecords().stream().map(AdminClassController::row).toList(),
                result.getTotal(), page, size));
    }

    @PutMapping("/{id}")
    @Transactional
    public ApiResponse<ClassRow> update(@PathVariable Long id, @Valid @RequestBody ClassInput input) {
        Clazz c = classes.selectById(id);
        if (c == null || c.getDeletedAt() != null) throw BizException.forbidden();
        String name = Texts.trimToNull(input.name());
        if (name == null) throw BizException.badRequest("请填写班级名称");
        classes.update(null, new LambdaUpdateWrapper<Clazz>().eq(Clazz::getId, id)
                .set(Clazz::getName, name).set(Clazz::getGrade, Texts.trimToNull(input.grade()))
                .set(Clazz::getSchool, Texts.trimToNull(input.school())));
        return ApiResponse.ok(row(classes.selectById(id)));
    }
}
