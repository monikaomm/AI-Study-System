package com.studyplan.service;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.studyplan.common.BizException;
import com.studyplan.dto.AnalysisDtos.KnowledgePointStat;
import com.studyplan.dto.ClassDtos.ClassView;
import com.studyplan.dto.ClassDtos.ClassWeakPoint;
import com.studyplan.dto.ClassDtos.CreateClassRequest;
import com.studyplan.dto.ClassDtos.JoinRequestView;
import com.studyplan.dto.ClassDtos.JoinResult;
import com.studyplan.dto.ClassDtos.MemberView;
import com.studyplan.dto.ClassDtos.MyClassView;
import com.studyplan.entity.ClassJoinRequest;
import com.studyplan.entity.ClassMember;
import com.studyplan.entity.Clazz;
import com.studyplan.entity.StudentProfile;
import com.studyplan.entity.Subject;
import com.studyplan.entity.User;
import com.studyplan.mapper.ClassJoinRequestMapper;
import com.studyplan.mapper.ClassMemberMapper;
import com.studyplan.mapper.ClazzMapper;
import com.studyplan.mapper.StudentProfileMapper;
import com.studyplan.mapper.UserMapper;

/**
 * 班级管理（UC-T-02）与学生加入班级（UC-S-11）。
 * <ul>
 *   <li>班级名称 1~20 字；同一教师可建同名班级，但返回提示（E2）</li>
 *   <li>邀请码 6 位大小写字母 + 数字，全局唯一，冲突时重新生成（E3），长期有效、可手动重置</li>
 *   <li>学生凭邀请码申请 → 教师在待确认列表通过 / 拒绝；重复申请幂等（E4）</li>
 *   <li>移除成员只删除班级成员关系，学生的错题、作答、作业记录全部保留（E5、业务规则）</li>
 *   <li>不是本人的班级与不存在的班级返回同样的 403（E6、安全测试 S6）</li>
 * </ul>
 */
@Service
public class ClassService {

    public static final int MAX_NAME_LENGTH = 20;
    private static final String CODE_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789";
    private static final int CODE_LENGTH = 6;
    private static final int CODE_ATTEMPTS = 10;

    /** 学生的显示信息 */
    public record StudentInfo(Long id, String nickname, String realName, String studentNo) {
        public String displayName() {
            return realName != null ? realName : nickname;
        }
    }

    private final ClazzMapper clazzMapper;
    private final ClassMemberMapper memberMapper;
    private final ClassJoinRequestMapper requestMapper;
    private final UserMapper userMapper;
    private final StudentProfileMapper profileMapper;
    private final CatalogService catalog;
    private final AnalysisService analysis;
    private final NotificationService notifications;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    public ClassService(ClazzMapper clazzMapper, ClassMemberMapper memberMapper, ClassJoinRequestMapper requestMapper,
                        UserMapper userMapper, StudentProfileMapper profileMapper, CatalogService catalog,
                        AnalysisService analysis, NotificationService notifications, Clock clock) {
        this.clazzMapper = clazzMapper;
        this.memberMapper = memberMapper;
        this.requestMapper = requestMapper;
        this.userMapper = userMapper;
        this.profileMapper = profileMapper;
        this.catalog = catalog;
        this.analysis = analysis;
        this.notifications = notifications;
        this.clock = clock;
    }

    // ------------------------------------------------------------------ 教师：班级

    @Transactional
    public ClassView create(Long teacherId, CreateClassRequest req) {
        String name = req.name().trim();
        int length = name.codePointCount(0, name.length());
        if (length == 0 || length > MAX_NAME_LENGTH) {
            throw BizException.badRequest("班级名称需为 1~" + MAX_NAME_LENGTH + " 字");
        }
        if (req.subjectId() != null) {
            catalog.requireSubject(req.subjectId());
        }
        boolean sameName = clazzMapper.selectCount(new LambdaQueryWrapper<Clazz>()
                .eq(Clazz::getTeacherId, teacherId)
                .eq(Clazz::getName, name)
                .isNull(Clazz::getDeletedAt)) > 0;

        Clazz c = new Clazz();
        c.setName(name);
        c.setGrade(req.grade() == null || req.grade().isBlank() ? null : req.grade().trim());
        c.setTeacherId(teacherId);
        c.setSubjectId(req.subjectId());
        c.setMemberCount(0);
        c.setStatus(1);
        for (int attempt = 1; ; attempt++) {
            c.setInviteCode(newCode());
            try {
                clazzMapper.insert(c);
                break;
            } catch (DuplicateKeyException e) {
                // 邀请码撞车（唯一键兜底）→ 重新生成（E3）
                if (attempt >= CODE_ATTEMPTS) {
                    throw new IllegalStateException("邀请码生成失败");
                }
                c.setId(null);
            }
        }
        return view(clazzMapper.selectById(c.getId()), sameName ? "已存在同名班级" : null);
    }

    public List<ClassView> myClasses(Long teacherId) {
        return clazzMapper.selectList(new LambdaQueryWrapper<Clazz>()
                        .eq(Clazz::getTeacherId, teacherId)
                        .isNull(Clazz::getDeletedAt)
                        .orderByAsc(Clazz::getId))
                .stream().map(c -> view(c, null)).toList();
    }

    public ClassView detail(Long teacherId, Long clazzId) {
        return view(requireOwned(teacherId, clazzId), null);
    }

    @Transactional
    public ClassView resetInviteCode(Long teacherId, Long clazzId) {
        Clazz c = requireOwned(teacherId, clazzId);
        for (int attempt = 1; ; attempt++) {
            try {
                clazzMapper.update(null, new LambdaUpdateWrapper<Clazz>()
                        .eq(Clazz::getId, c.getId())
                        .set(Clazz::getInviteCode, newCode())
                        .set(Clazz::getCodeResetAt, LocalDateTime.now(clock)));
                break;
            } catch (DuplicateKeyException e) {
                if (attempt >= CODE_ATTEMPTS) {
                    throw new IllegalStateException("邀请码生成失败");
                }
            }
        }
        return view(clazzMapper.selectById(c.getId()), null);
    }

    /** 本人的、未删除的班级；否则与不存在同样返回 403（S6） */
    public Clazz requireOwned(Long teacherId, Long clazzId) {
        Clazz c = clazzId == null ? null : clazzMapper.selectById(clazzId);
        if (c == null || c.getDeletedAt() != null || !c.getTeacherId().equals(teacherId)) {
            throw BizException.forbidden();
        }
        return c;
    }

    // ------------------------------------------------------------------ 教师：成员与申请

    public List<MemberView> members(Long teacherId, Long clazzId) {
        requireOwned(teacherId, clazzId);
        List<ClassMember> rows = approvedMembers(clazzId);
        Map<Long, StudentInfo> info = students(rows.stream().map(ClassMember::getStudentId).toList());
        return rows.stream().map(m -> {
            StudentInfo s = info.get(m.getStudentId());
            return new MemberView(m.getStudentId(), s == null ? null : s.nickname(), s == null ? null : s.realName(),
                    s == null ? null : s.studentNo(), m.getWrongCount() == null ? 0 : m.getWrongCount(),
                    m.getActiveAt(), m.getJoinedAt());
        }).toList();
    }

    /**
     * 移除成员：只删除班级成员关系；学生的错题、作答记录、已布置的作业都保留（数据归属学生本人）。
     * 需二次确认：未带 confirm=true 时返回 409 CONFIRM_REQUIRED（E5）。
     */
    @Transactional
    public void removeMember(Long teacherId, Long clazzId, Long studentId, boolean confirm) {
        requireOwned(teacherId, clazzId);
        ClassMember m = memberMapper.selectOne(new LambdaQueryWrapper<ClassMember>()
                .eq(ClassMember::getClazzId, clazzId)
                .eq(ClassMember::getStudentId, studentId)
                .eq(ClassMember::getJoinStatus, 1));
        if (m == null) {
            throw BizException.forbidden();
        }
        if (!confirm) {
            throw BizException.conflict("CONFIRM_REQUIRED", "该生历史错题仍保留，仅解除班级归属，确认移除？", null);
        }
        memberMapper.deleteById(m.getId());
        clazzMapper.refreshMemberCount(clazzId);
    }

    public List<JoinRequestView> joinRequests(Long teacherId, Long clazzId, String status) {
        requireOwned(teacherId, clazzId);
        List<ClassJoinRequest> rows = requestMapper.selectList(new LambdaQueryWrapper<ClassJoinRequest>()
                .eq(ClassJoinRequest::getClazzId, clazzId)
                .eq(status != null, ClassJoinRequest::getStatus, status)
                .orderByAsc(ClassJoinRequest::getApplyAt, ClassJoinRequest::getId));
        Map<Long, StudentInfo> info = students(rows.stream().map(ClassJoinRequest::getStudentId).toList());
        return rows.stream().map(r -> {
            StudentInfo s = info.get(r.getStudentId());
            return new JoinRequestView(r.getId(), r.getStudentId(), s == null ? null : s.nickname(),
                    s == null ? null : s.realName(), r.getStatus(), r.getApplyAt(), r.getHandleAt(), r.getReason());
        }).toList();
    }

    @Transactional
    public JoinRequestView approve(Long teacherId, Long clazzId, Long requestId) {
        ClassJoinRequest r = requirePendingRequest(teacherId, clazzId, requestId);
        LocalDateTime now = LocalDateTime.now(clock);
        // (班级, 学生, 状态) 唯一：之前被移除后重新申请的，先清掉旧的"已通过"记录（只是申请流水，不是学习数据）
        requestMapper.delete(new LambdaQueryWrapper<ClassJoinRequest>()
                .eq(ClassJoinRequest::getClazzId, clazzId)
                .eq(ClassJoinRequest::getStudentId, r.getStudentId())
                .eq(ClassJoinRequest::getStatus, "APPROVED"));
        requestMapper.update(null, new LambdaUpdateWrapper<ClassJoinRequest>()
                .eq(ClassJoinRequest::getId, r.getId())
                .set(ClassJoinRequest::getStatus, "APPROVED")
                .set(ClassJoinRequest::getHandleAt, now)
                .set(ClassJoinRequest::getHandlerId, teacherId));
        Clazz clazz = clazzMapper.selectById(clazzId);
        notifications.send(r.getStudentId(), "SYSTEM", "JOIN_APPROVED", "已加入" + clazz.getName(),
                "老师已确认你的申请，班级布置的作业会出现在“我的作业”里。", clazzId);
        boolean already = memberMapper.selectCount(new LambdaQueryWrapper<ClassMember>()
                .eq(ClassMember::getClazzId, clazzId)
                .eq(ClassMember::getStudentId, r.getStudentId())) > 0;
        if (!already) {
            ClassMember m = new ClassMember();
            m.setClazzId(clazzId);
            m.setStudentId(r.getStudentId());
            m.setJoinStatus(1);
            m.setWrongCount(0);
            m.setJoinedAt(now);
            try {
                memberMapper.insert(m);
            } catch (DuplicateKeyException ignored) {
                // 并发通过：成员记录已存在，忽略
            }
        }
        memberMapper.refreshWrongCount(r.getStudentId());
        clazzMapper.refreshMemberCount(clazzId);
        return requestView(requestMapper.selectById(r.getId()));
    }

    @Transactional
    public JoinRequestView reject(Long teacherId, Long clazzId, Long requestId, String reason) {
        ClassJoinRequest r = requirePendingRequest(teacherId, clazzId, requestId);
        requestMapper.delete(new LambdaQueryWrapper<ClassJoinRequest>()
                .eq(ClassJoinRequest::getClazzId, clazzId)
                .eq(ClassJoinRequest::getStudentId, r.getStudentId())
                .eq(ClassJoinRequest::getStatus, "REJECTED"));
        requestMapper.update(null, new LambdaUpdateWrapper<ClassJoinRequest>()
                .eq(ClassJoinRequest::getId, r.getId())
                .set(ClassJoinRequest::getStatus, "REJECTED")
                .set(ClassJoinRequest::getReason, reason == null || reason.isBlank() ? null : reason.trim())
                .set(ClassJoinRequest::getHandleAt, LocalDateTime.now(clock))
                .set(ClassJoinRequest::getHandlerId, teacherId));
        Clazz clazz = clazzMapper.selectById(clazzId);
        notifications.send(r.getStudentId(), "SYSTEM", "JOIN_REJECTED", "加入" + clazz.getName() + "的申请未通过",
                reason == null || reason.isBlank() ? "可以和老师确认后，用邀请码重新申请。" : "老师留言：" + reason.trim(), clazzId);
        return requestView(requestMapper.selectById(r.getId()));
    }

    /** 班级弱项：成员中把该知识点列为弱项的人数（组卷时可一键带入，UC-T-06 主流程第 1 步） */
    public List<ClassWeakPoint> classWeakPoints(Long teacherId, Long clazzId) {
        requireOwned(teacherId, clazzId);
        Map<Long, int[]> agg = new LinkedHashMap<>(); // kpId → [学生数, 错误次数]
        Map<Long, KnowledgePointStat> sample = new HashMap<>();
        for (ClassMember m : approvedMembers(clazzId)) {
            for (KnowledgePointStat s : analysis.analyze(m.getStudentId(), AnalysisService.Period.ALL, Integer.MAX_VALUE).weakPoints()) {
                int[] a = agg.computeIfAbsent(s.kpId(), k -> new int[2]);
                a[0]++;
                a[1] += s.errorCount();
                sample.putIfAbsent(s.kpId(), s);
            }
        }
        return agg.entrySet().stream()
                .map(e -> new ClassWeakPoint(e.getKey(), sample.get(e.getKey()).kpName(), sample.get(e.getKey()).subjectId(),
                        e.getValue()[0], e.getValue()[1]))
                .sorted(Comparator.comparing(ClassWeakPoint::studentCount).reversed()
                        .thenComparing(Comparator.comparing(ClassWeakPoint::errorCount).reversed()))
                .limit(10)
                .toList();
    }

    // ------------------------------------------------------------------ 学生：加入班级（UC-S-11）

    /** 凭邀请码申请加入；已在班级中 / 已在审核中都幂等返回（E4） */
    @Transactional
    public JoinResult join(Long studentId, String inviteCode) {
        Clazz c = clazzMapper.selectOne(new LambdaQueryWrapper<Clazz>()
                .eq(Clazz::getInviteCode, inviteCode)
                .eq(Clazz::getStatus, 1)
                .isNull(Clazz::getDeletedAt));
        if (c == null) {
            throw new BizException(HttpStatus.BAD_REQUEST, "INVALID_INVITE_CODE", "邀请码无效");
        }
        if (memberMapper.selectCount(new LambdaQueryWrapper<ClassMember>()
                .eq(ClassMember::getClazzId, c.getId())
                .eq(ClassMember::getStudentId, studentId)
                .eq(ClassMember::getJoinStatus, 1)) > 0) {
            return new JoinResult(c.getId(), c.getName(), "MEMBER", "已在班级中");
        }
        boolean pending = requestMapper.selectCount(new LambdaQueryWrapper<ClassJoinRequest>()
                .eq(ClassJoinRequest::getClazzId, c.getId())
                .eq(ClassJoinRequest::getStudentId, studentId)
                .eq(ClassJoinRequest::getStatus, "PENDING")) > 0;
        if (!pending) {
            ClassJoinRequest r = new ClassJoinRequest();
            r.setClazzId(c.getId());
            r.setStudentId(studentId);
            r.setStatus("PENDING");
            r.setApplyAt(LocalDateTime.now(clock));
            try {
                requestMapper.insert(r);
                User student = userMapper.selectById(studentId);
                String who = student == null || student.getNickname() == null ? "一位学生" : student.getNickname();
                notifications.send(c.getTeacherId(), "SYSTEM", "JOIN_REQUEST", who + " 申请加入" + c.getName(),
                        "在班级管理里确认或拒绝。", c.getId());
            } catch (DuplicateKeyException ignored) {
                // 并发重复申请：已有一条待确认，幂等（只通知一次）
            }
        }
        return new JoinResult(c.getId(), c.getName(), "PENDING", "已提交申请，等待老师确认");
    }

    /** 学生的班级：已加入的 + 待确认 / 被拒绝的申请 */
    public List<MyClassView> studentClasses(Long studentId) {
        List<ClassMember> members = memberMapper.selectList(new LambdaQueryWrapper<ClassMember>()
                .eq(ClassMember::getStudentId, studentId)
                .eq(ClassMember::getJoinStatus, 1));
        List<ClassJoinRequest> requests = requestMapper.selectList(new LambdaQueryWrapper<ClassJoinRequest>()
                .eq(ClassJoinRequest::getStudentId, studentId)
                .in(ClassJoinRequest::getStatus, "PENDING", "REJECTED")
                .orderByDesc(ClassJoinRequest::getApplyAt));
        List<Long> clazzIds = new ArrayList<>(members.stream().map(ClassMember::getClazzId).toList());
        requests.forEach(r -> clazzIds.add(r.getClazzId()));
        Map<Long, Clazz> classes = clazzIds.isEmpty() ? Map.of() : clazzMapper.selectBatchIds(clazzIds.stream().distinct().toList())
                .stream().collect(Collectors.toMap(Clazz::getId, Function.identity()));
        Map<Long, User> teachers = classes.isEmpty() ? Map.of() : userMapper.selectBatchIds(
                        classes.values().stream().map(Clazz::getTeacherId).distinct().toList())
                .stream().collect(Collectors.toMap(User::getId, Function.identity()));
        ArrayList<MyClassView> out = new ArrayList<>();
        Set<Long> memberOf = new HashSet<>();
        for (ClassMember m : members) {
            Clazz c = classes.get(m.getClazzId());
            if (c == null || c.getDeletedAt() != null) continue;
            memberOf.add(c.getId());
            out.add(new MyClassView(c.getId(), c.getName(), c.getGrade(), teacherName(teachers, c), "MEMBER",
                    m.getJoinedAt(), null, null));
        }
        Set<Long> seen = new HashSet<>();
        for (ClassJoinRequest r : requests) {
            Clazz c = classes.get(r.getClazzId());
            if (c == null || c.getDeletedAt() != null || memberOf.contains(c.getId()) || !seen.add(c.getId())) continue;
            out.add(new MyClassView(c.getId(), c.getName(), c.getGrade(), teacherName(teachers, c), r.getStatus(),
                    null, r.getApplyAt(), r.getReason()));
        }
        return out;
    }

    // ------------------------------------------------------------------ 内部

    public List<ClassMember> approvedMembers(Long clazzId) {
        return memberMapper.selectList(new LambdaQueryWrapper<ClassMember>()
                .eq(ClassMember::getClazzId, clazzId)
                .eq(ClassMember::getJoinStatus, 1)
                .orderByAsc(ClassMember::getJoinedAt, ClassMember::getId));
    }

    public Map<Long, StudentInfo> students(Collection<Long> ids) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        List<Long> distinct = ids.stream().distinct().toList();
        Map<Long, StudentProfile> profiles = profileMapper.selectList(new LambdaQueryWrapper<StudentProfile>()
                        .in(StudentProfile::getUserId, distinct)).stream()
                .collect(Collectors.toMap(StudentProfile::getUserId, Function.identity(), (a, b) -> a));
        return userMapper.selectBatchIds(distinct).stream().collect(Collectors.toMap(User::getId, u -> {
            StudentProfile p = profiles.get(u.getId());
            return new StudentInfo(u.getId(), u.getNickname(), p == null ? null : p.getRealName(),
                    p == null ? null : p.getStudentNo());
        }));
    }

    private ClassJoinRequest requirePendingRequest(Long teacherId, Long clazzId, Long requestId) {
        requireOwned(teacherId, clazzId);
        ClassJoinRequest r = requestId == null ? null : requestMapper.selectById(requestId);
        if (r == null || !r.getClazzId().equals(clazzId)) {
            throw BizException.forbidden();
        }
        if (!"PENDING".equals(r.getStatus())) {
            throw BizException.conflict("REQUEST_HANDLED", "该申请已处理", r.getStatus());
        }
        return r;
    }

    private ClassView view(Clazz c, String warning) {
        Map<Long, Subject> subjects = catalog.subjectMap();
        int pending = Math.toIntExact(requestMapper.selectCount(new LambdaQueryWrapper<ClassJoinRequest>()
                .eq(ClassJoinRequest::getClazzId, c.getId())
                .eq(ClassJoinRequest::getStatus, "PENDING")));
        return new ClassView(c.getId(), c.getName(), c.getGrade(), c.getSubjectId(),
                WrongBookService.subjectName(subjects, c.getSubjectId()), c.getInviteCode(),
                c.getMemberCount() == null ? 0 : c.getMemberCount(), pending, c.getCodeResetAt(), c.getCreateTime(), warning);
    }

    private JoinRequestView requestView(ClassJoinRequest r) {
        StudentInfo s = students(List.of(r.getStudentId())).get(r.getStudentId());
        return new JoinRequestView(r.getId(), r.getStudentId(), s == null ? null : s.nickname(),
                s == null ? null : s.realName(), r.getStatus(), r.getApplyAt(), r.getHandleAt(), r.getReason());
    }

    private static String teacherName(Map<Long, User> teachers, Clazz c) {
        User t = teachers.get(c.getTeacherId());
        return t == null ? null : t.getNickname();
    }

    private String newCode() {
        StringBuilder sb = new StringBuilder(CODE_LENGTH);
        for (int i = 0; i < CODE_LENGTH; i++) {
            sb.append(CODE_ALPHABET.charAt(random.nextInt(CODE_ALPHABET.length())));
        }
        return sb.toString();
    }
}
