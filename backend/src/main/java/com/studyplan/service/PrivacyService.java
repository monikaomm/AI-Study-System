package com.studyplan.service;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.studyplan.common.BizException;
import com.studyplan.dto.AccountDtos.ParentPrivacy;
import com.studyplan.dto.AccountDtos.ParentPrivacyRequest;
import com.studyplan.dto.AccountDtos.PrivacyView;
import com.studyplan.dto.AccountDtos.Scope;
import com.studyplan.entity.FamilyBinding;
import com.studyplan.entity.User;
import com.studyplan.entity.UserVisibility;
import com.studyplan.mapper.FamilyBindingMapper;
import com.studyplan.mapper.UserMapper;
import com.studyplan.mapper.UserVisibilityMapper;

/**
 * 学情可见范围（UC-C-07）：学生决定家长能看哪几部分（错题 / 学情报告 / 学习方案 / 答疑记录）。
 * 存放位置与 {@link ParentAccessService} 的读取顺序一致，读取逻辑不用改：
 * <ul>
 *   <li>对某位家长单独设置 → 写在这条绑定的 family_binding.visibility_scope；改回"跟随默认"即置空；</li>
 *   <li>默认设置（对所有家长）→ user_visibility 中 parent_id 为空的那一行；</li>
 *   <li>都没设置 → 全部开放（docs/03 第六节"建议默认全开，由学生逐项关闭"）。</li>
 * </ul>
 */
@Service
public class PrivacyService {

    private final UserVisibilityMapper visibilityMapper;
    private final FamilyBindingMapper bindingMapper;
    private final UserMapper userMapper;
    private final NotificationService notifications;
    private final ObjectMapper objectMapper;

    public PrivacyService(UserVisibilityMapper visibilityMapper, FamilyBindingMapper bindingMapper, UserMapper userMapper,
                          NotificationService notifications, ObjectMapper objectMapper) {
        this.visibilityMapper = visibilityMapper;
        this.bindingMapper = bindingMapper;
        this.userMapper = userMapper;
        this.notifications = notifications;
        this.objectMapper = objectMapper;
    }

    public PrivacyView view(Long studentId) {
        Scope def = defaultScope(studentId);
        List<FamilyBinding> bound = bindingMapper.selectList(new LambdaQueryWrapper<FamilyBinding>()
                .eq(FamilyBinding::getStudentId, studentId)
                .eq(FamilyBinding::getStatus, "BOUND")
                .orderByAsc(FamilyBinding::getBoundAt, FamilyBinding::getId));
        Map<Long, User> parents = bound.isEmpty() ? Map.of() : userMapper.selectBatchIds(
                        bound.stream().map(FamilyBinding::getParentId).toList()).stream()
                .collect(Collectors.toMap(User::getId, Function.identity()));
        List<ParentPrivacy> list = bound.stream().map(b -> {
            boolean follow = b.getVisibilityScope() == null;
            User p = parents.get(b.getParentId());
            return new ParentPrivacy(b.getId(), b.getParentId(), p == null ? null : p.getNickname(), b.getRelation(),
                    follow, follow ? def : parse(b.getVisibilityScope()));
        }).toList();
        return new PrivacyView(def, list);
    }

    /** 默认设置：对所有"跟随默认"的家长生效 */
    @Transactional
    public PrivacyView setDefault(Long studentId, Scope scope) {
        UserVisibility row = visibilityMapper.selectOne(new LambdaQueryWrapper<UserVisibility>()
                .eq(UserVisibility::getStudentId, studentId)
                .isNull(UserVisibility::getParentId));
        if (row == null) {
            row = new UserVisibility();
            row.setStudentId(studentId);
            row.setScopeJson(json(scope));
            visibilityMapper.insert(row);
        } else {
            visibilityMapper.update(null, new LambdaUpdateWrapper<UserVisibility>()
                    .eq(UserVisibility::getId, row.getId())
                    .set(UserVisibility::getScopeJson, json(scope)));
        }
        return view(studentId);
    }

    /** 对某位家长单独设置；只能改自己已绑定（BOUND）的家长，否则 403。收紧范围时通知这位家长 */
    @Transactional
    public PrivacyView setForParent(Long studentId, Long bindingId, ParentPrivacyRequest req) {
        FamilyBinding b = bindingId == null ? null : bindingMapper.selectById(bindingId);
        if (b == null || !b.getStudentId().equals(studentId) || !"BOUND".equals(b.getStatus())) {
            throw BizException.forbidden();
        }
        if (!req.followDefault() && (req.scope() == null || req.scope().wrong() == null || req.scope().report() == null
                || req.scope().plan() == null || req.scope().qa() == null)) {
            throw BizException.badRequest("请设置四项是否可见");
        }
        Scope before = b.getVisibilityScope() == null ? defaultScope(studentId) : parse(b.getVisibilityScope());
        bindingMapper.update(null, new LambdaUpdateWrapper<FamilyBinding>()
                .eq(FamilyBinding::getId, bindingId)
                .set(FamilyBinding::getVisibilityScope, req.followDefault() ? null : json(req.scope())));
        Scope after = req.followDefault() ? defaultScope(studentId) : req.scope();
        if (narrowed(before, after)) {
            User me = userMapper.selectById(studentId);
            String who = me == null || me.getNickname() == null ? "孩子" : me.getNickname();
            notifications.send(b.getParentId(), "SYSTEM", "PRIVACY", who + " 调整了对你开放的学情",
                    "部分内容已不再开放查看，以孩子的设置为准。", bindingId);
        }
        return view(studentId);
    }

    // ------------------------------------------------------------------ 内部

    private Scope defaultScope(Long studentId) {
        UserVisibility v = visibilityMapper.selectOne(new LambdaQueryWrapper<UserVisibility>()
                .eq(UserVisibility::getStudentId, studentId)
                .isNull(UserVisibility::getParentId));
        return v == null ? Scope.allOpen() : parse(v.getScopeJson());
    }

    private static boolean narrowed(Scope before, Scope after) {
        return (before.wrong() && !after.wrong()) || (before.report() && !after.report())
                || (before.plan() && !after.plan()) || (before.qa() && !after.qa());
    }

    /** 缺的项按开放处理（与 ParentAccessService 一致：只有明确为 false 才不开放） */
    private Scope parse(String json) {
        Map<String, Boolean> m;
        try {
            m = objectMapper.readValue(json, new com.fasterxml.jackson.core.type.TypeReference<Map<String, Boolean>>() { });
        } catch (Exception e) {
            m = Map.of();
        }
        return new Scope(!Boolean.FALSE.equals(m.get("wrong")), !Boolean.FALSE.equals(m.get("report")),
                !Boolean.FALSE.equals(m.get("plan")), !Boolean.FALSE.equals(m.get("qa")));
    }

    private String json(Scope s) {
        try {
            return objectMapper.writeValueAsString(Map.of("wrong", s.wrong(), "report", s.report(), "plan", s.plan(), "qa", s.qa()));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }
}
