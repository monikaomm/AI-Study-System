package com.studyplan.service;

import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.studyplan.common.BizException;
import com.studyplan.entity.FamilyBinding;
import com.studyplan.entity.UserVisibility;
import com.studyplan.mapper.FamilyBindingMapper;
import com.studyplan.mapper.UserVisibilityMapper;

/**
 * 家长查看孩子学情的统一校验（只读，决策 D1 / D2）：
 * 1. 必须是已绑定（BOUND）的孩子，否则 403，不泄露该学生是否存在（安全测试 S4）；
 * 2. 必须在孩子授权的可见范围内（UC-C-07）。范围取值优先级：
 *    绑定关系上的 visibility_scope → user_visibility 中针对该家长的设置 → 该生的默认设置 → 默认全部可见。
 */
@Service
public class ParentAccessService {

    public enum Scope { wrong, report, plan, qa }

    private final FamilyBindingMapper bindingMapper;
    private final UserVisibilityMapper visibilityMapper;
    private final ObjectMapper objectMapper;

    public ParentAccessService(FamilyBindingMapper bindingMapper, UserVisibilityMapper visibilityMapper,
                               ObjectMapper objectMapper) {
        this.bindingMapper = bindingMapper;
        this.visibilityMapper = visibilityMapper;
        this.objectMapper = objectMapper;
    }

    public void requireChild(Long parentId, Long studentId, Scope scope) {
        FamilyBinding binding = boundChild(parentId, studentId);
        if (binding == null) {
            throw BizException.forbidden();
        }
        if (!visible(binding, scope)) {
            throw new BizException(HttpStatus.FORBIDDEN, "SCOPE_HIDDEN", "孩子未开放这部分学情给家长查看");
        }
    }

    /**
     * 只判断"是不是已绑定的孩子"，不看可见范围。
     * 用于家长端先确认绑定关系、再按模块分别判断可见性的场景（如 /visibility），
     * 这样未绑定仍然是 403，绑定但未授权只是对应模块 false。
     */
    public boolean boundTo(Long parentId, Long studentId) {
        return boundChild(parentId, studentId) != null;
    }

    /** 后台通知沿用详情接口的授权规则；未绑定或未授权时跳过该家长。 */
    public boolean canViewChild(Long parentId, Long studentId, Scope scope) {
        FamilyBinding binding = boundChild(parentId, studentId);
        return binding != null && visible(binding, scope);
    }

    private FamilyBinding boundChild(Long parentId, Long studentId) {
        return studentId == null ? null : bindingMapper.selectOne(new LambdaQueryWrapper<FamilyBinding>()
                .eq(FamilyBinding::getParentId, parentId)
                .eq(FamilyBinding::getStudentId, studentId)
                .eq(FamilyBinding::getStatus, "BOUND"));
    }

    private boolean visible(FamilyBinding binding, Scope scope) {
        String json = binding.getVisibilityScope();
        if (json == null) {
            UserVisibility v = visibilityMapper.selectOne(new LambdaQueryWrapper<UserVisibility>()
                    .eq(UserVisibility::getStudentId, binding.getStudentId())
                    .and(w -> w.eq(UserVisibility::getParentId, binding.getParentId()).or().isNull(UserVisibility::getParentId))
                    .orderByDesc(UserVisibility::getParentKey)
                    .last("LIMIT 1"));
            json = v == null ? null : v.getScopeJson();
        }
        return json == null || !Boolean.FALSE.equals(parse(json).get(scope.name()));
    }

    private Map<String, Boolean> parse(String json) {
        try {
            return objectMapper.readValue(json, new TypeReference<Map<String, Boolean>>() { });
        } catch (Exception e) {
            return Map.of();
        }
    }
}
