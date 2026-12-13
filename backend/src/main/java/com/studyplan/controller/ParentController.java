package com.studyplan.controller;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.studyplan.common.ApiResponse;
import com.studyplan.common.BizException;
import com.studyplan.dto.ParentHomeDtos.ChildOverview;
import com.studyplan.entity.FamilyBinding;
import com.studyplan.entity.StudentProfile;
import com.studyplan.entity.User;
import com.studyplan.mapper.FamilyBindingMapper;
import com.studyplan.mapper.StudentProfileMapper;
import com.studyplan.mapper.UserMapper;
import com.studyplan.security.RequireRole;
import com.studyplan.security.Role;
import com.studyplan.security.UserContext;
import com.studyplan.service.ParentAccessService;
import com.studyplan.service.ParentOverviewService;
import com.studyplan.service.ReportService;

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
    private final ParentOverviewService overviewService;
    private final ReportService reportService;
    private final ParentAccessService access;

    public ParentController(FamilyBindingMapper bindingMapper, UserMapper userMapper, StudentProfileMapper profileMapper,
                            ParentOverviewService overviewService, ReportService reportService,
                            ParentAccessService access) {
        this.bindingMapper = bindingMapper;
        this.userMapper = userMapper;
        this.profileMapper = profileMapper;
        this.overviewService = overviewService;
        this.reportService = reportService;
        this.access = access;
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

    @Operation(summary = "首页概况：每个孩子的方案完成度 / 薄弱点 / 最近周报",
            description = "按孩子的可见范围逐项判断，无权查看的部分返回 null；家长首页用它替代多次点进详情")
    @GetMapping("/overview")
    public ApiResponse<List<ChildOverview>> overview() {
        return ApiResponse.ok(overviewService.overview(UserContext.userId()));
    }

    @Operation(summary = "按周报 id 反查所属孩子", description = "家长消息里点\"周报已生成\"时用来定位到哪个孩子；未绑定或不可见统一 403")
    @GetMapping("/reports/{reportId}/owner")
    public ApiResponse<Map<String, Long>> reportOwner(@PathVariable Long reportId) {
        Long studentId = reportService.ownerOf(reportId);
        Long parentId = UserContext.userId();
        if (studentId == null || !access.canViewChild(parentId, studentId, ParentAccessService.Scope.report)) {
            throw BizException.forbidden();
        }
        return ApiResponse.ok(Map.of("studentId", studentId, "reportId", reportId));
    }
}
