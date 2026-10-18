package com.studyplan.service;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.toolkit.support.SFunction;
import com.studyplan.common.BizException;
import com.studyplan.common.Texts;
import com.studyplan.dto.BindingDtos.BindRequest;
import com.studyplan.dto.BindingDtos.BindResult;
import com.studyplan.dto.BindingDtos.ParentBindingView;
import com.studyplan.dto.BindingDtos.StudentBindingView;
import com.studyplan.entity.FamilyBinding;
import com.studyplan.entity.StudentProfile;
import com.studyplan.entity.User;
import com.studyplan.mapper.FamilyBindingMapper;
import com.studyplan.mapper.StudentProfileMapper;
import com.studyplan.mapper.UserMapper;

/**
 * 家长绑定 / 解绑学生账号（UC-P-02）：家长凭孩子手机号或学号发起 → 孩子 24 小时内确认 / 拒绝 → 任一方可解绑。
 * <ul>
 *   <li>1 名学生最多 3 位家长、1 位家长最多 5 个孩子；发起与确认时都校验（E2、E6）</li>
 *   <li>申请 24 小时后自动失效：不跑定时任务，查询列表时把过期的 PENDING 改为 EXPIRED，确认 / 拒绝时按时间判断（E4）</li>
 *   <li>已有待确认的申请或已绑定时再次发起，幂等返回，不重复发通知（E5）</li>
 *   <li>被拒绝 / 失效 / 解绑后可重新发起：(parent_id, student_id) 唯一，复用原记录改回 PENDING</li>
 *   <li>解绑需二次确认；状态改为 UNBOUND 后家长立即失去查看权限（ParentAccessService 只认 BOUND），历史通知保留（E7）</li>
 *   <li>不是本人的绑定记录与不存在的同样返回 403（S7）</li>
 * </ul>
 */
@Service
public class FamilyBindingService {

    public static final int MAX_PARENTS_PER_STUDENT = 3;
    public static final int MAX_CHILDREN_PER_PARENT = 5;
    public static final Duration EXPIRY = Duration.ofHours(24);

    private static final String PENDING = "PENDING";
    private static final String BOUND = "BOUND";

    private final FamilyBindingMapper bindingMapper;
    private final UserMapper userMapper;
    private final StudentProfileMapper profileMapper;
    private final NotificationService notifications;
    private final Clock clock;

    public FamilyBindingService(FamilyBindingMapper bindingMapper, UserMapper userMapper,
                                StudentProfileMapper profileMapper, NotificationService notifications, Clock clock) {
        this.bindingMapper = bindingMapper;
        this.userMapper = userMapper;
        this.profileMapper = profileMapper;
        this.notifications = notifications;
        this.clock = clock;
    }

    // ------------------------------------------------------------------ 家长

    @Transactional
    public BindResult apply(Long parentId, BindRequest req) {
        User student = findStudent(req.account().trim());
        // 锁住双方账号行：同一学生 / 同一家长的发起与确认串行执行，人数上限不会被并发突破
        lockUsers(parentId, student.getId());
        LocalDateTime now = LocalDateTime.now(clock);
        FamilyBinding b = bindingOf(parentId, student.getId());
        if (b != null && BOUND.equals(b.getStatus())) {
            return new BindResult(parentView(b), true, "已绑定该孩子");
        }
        if (b != null && PENDING.equals(b.getStatus()) && !expired(b, now)) {
            return new BindResult(parentView(b), true, "申请审核中，等待孩子确认");
        }
        if (boundCount(FamilyBinding::getParentId, parentId) >= MAX_CHILDREN_PER_PARENT) {
            throw BizException.conflict("CHILD_LIMIT", "最多绑定 " + MAX_CHILDREN_PER_PARENT + " 个孩子，需先解绑一个", null);
        }
        if (boundCount(FamilyBinding::getStudentId, student.getId()) >= MAX_PARENTS_PER_STUDENT) {
            throw BizException.conflict("PARENT_LIMIT", "该学生已达到 " + MAX_PARENTS_PER_STUDENT + " 位家长的绑定上限", null);
        }

        String relation = Texts.trimToNull(req.relation());
        String remark = relation == null ? null : Texts.truncate(displayName(student) + "的" + relation, 32);
        if (b == null) {
            b = new FamilyBinding();
            b.setParentId(parentId);
            b.setStudentId(student.getId());
            b.setRelation(relation);
            b.setRelationRemark(remark);
            b.setStatus(PENDING);
            b.setApplyAt(now);
            b.setExpireAt(now.plus(EXPIRY));
            bindingMapper.insert(b);
        } else {
            // 被拒绝 / 失效 / 解绑后重新发起：复用原记录（唯一键 parent_id + student_id），可见范围设置保留
            bindingMapper.update(null, new LambdaUpdateWrapper<FamilyBinding>()
                    .eq(FamilyBinding::getId, b.getId())
                    .set(FamilyBinding::getStatus, PENDING)
                    .set(FamilyBinding::getRelation, relation)
                    .set(FamilyBinding::getRelationRemark, remark)
                    .set(FamilyBinding::getApplyAt, now)
                    .set(FamilyBinding::getExpireAt, now.plus(EXPIRY))
                    .set(FamilyBinding::getBoundAt, null)
                    .set(FamilyBinding::getUnbindAt, null)
                    .set(FamilyBinding::getRejectReason, null));
        }
        User parent = userMapper.selectById(parentId);
        String who = nickname(parent, "一位家长") + (relation == null ? "" : "（" + relation + "）");
        notifications.send(student.getId(), "BIND", "BIND_REQUEST", who + " 申请绑定你的账号",
                "确认后对方可以查看你的错题、学情报告和学习计划（只读）。请在 24 小时内到“家长绑定”里确认或拒绝。", b.getId());
        return new BindResult(parentView(bindingMapper.selectById(b.getId())), false, "已发送申请，等待孩子在 24 小时内确认");
    }

    /** 家长的全部绑定记录（含已拒绝 / 已失效 / 已解绑，便于重新发起），最近申请的在前 */
    @Transactional
    public List<ParentBindingView> parentBindings(Long parentId) {
        expireStale(FamilyBinding::getParentId, parentId);
        List<FamilyBinding> rows = bindingMapper.selectList(new LambdaQueryWrapper<FamilyBinding>()
                .eq(FamilyBinding::getParentId, parentId)
                .orderByDesc(FamilyBinding::getApplyAt, FamilyBinding::getId));
        if (rows.isEmpty()) {
            return List.of();
        }
        List<Long> ids = rows.stream().map(FamilyBinding::getStudentId).toList();
        Map<Long, User> users = usersById(ids);
        Map<Long, StudentProfile> profiles = profileMapper.selectList(new LambdaQueryWrapper<StudentProfile>()
                        .in(StudentProfile::getUserId, ids)).stream()
                .collect(Collectors.toMap(StudentProfile::getUserId, Function.identity(), (a, b) -> a));
        return rows.stream().map(b -> parentView(b, users.get(b.getStudentId()), profiles.get(b.getStudentId()))).toList();
    }

    // ------------------------------------------------------------------ 学生

    /** 待确认的申请（未过期）与已绑定的家长 */
    @Transactional
    public List<StudentBindingView> studentBindings(Long studentId) {
        expireStale(FamilyBinding::getStudentId, studentId);
        List<FamilyBinding> rows = bindingMapper.selectList(new LambdaQueryWrapper<FamilyBinding>()
                .eq(FamilyBinding::getStudentId, studentId)
                .in(FamilyBinding::getStatus, PENDING, BOUND)
                .orderByDesc(FamilyBinding::getApplyAt, FamilyBinding::getId));
        Map<Long, User> users = usersById(rows.stream().map(FamilyBinding::getParentId).toList());
        return rows.stream().map(b -> studentView(b, users.get(b.getParentId()))).toList();
    }

    @Transactional
    public StudentBindingView confirm(Long studentId, Long bindingId) {
        FamilyBinding b = lockPending(requireOwn(bindingId, FamilyBinding::getStudentId, studentId));
        if (boundCount(FamilyBinding::getStudentId, studentId) >= MAX_PARENTS_PER_STUDENT) {
            throw BizException.conflict("PARENT_LIMIT",
                    "你已绑定 " + MAX_PARENTS_PER_STUDENT + " 位家长，需先解绑一位才能确认", null);
        }
        if (boundCount(FamilyBinding::getParentId, b.getParentId()) >= MAX_CHILDREN_PER_PARENT) {
            throw BizException.conflict("CHILD_LIMIT", "对方已绑定 " + MAX_CHILDREN_PER_PARENT + " 个孩子，暂时无法绑定", null);
        }
        bindingMapper.update(null, new LambdaUpdateWrapper<FamilyBinding>()
                .eq(FamilyBinding::getId, b.getId())
                .set(FamilyBinding::getStatus, BOUND)
                .set(FamilyBinding::getBoundAt, LocalDateTime.now(clock)));
        User student = userMapper.selectById(studentId);
        notifications.send(b.getParentId(), "BIND", "BIND_APPROVED", nickname(student, "孩子") + " 已确认绑定",
                "现在可以在家长首页查看孩子的错题、学情报告和学习计划。", b.getId());
        FamilyBinding saved = bindingMapper.selectById(b.getId());
        return studentView(saved, userMapper.selectById(saved.getParentId()));
    }

    @Transactional
    public StudentBindingView reject(Long studentId, Long bindingId, String reason) {
        FamilyBinding b = lockPending(requireOwn(bindingId, FamilyBinding::getStudentId, studentId));
        String why = Texts.trimToNull(reason);
        bindingMapper.update(null, new LambdaUpdateWrapper<FamilyBinding>()
                .eq(FamilyBinding::getId, b.getId())
                .set(FamilyBinding::getStatus, "REJECTED")
                .set(FamilyBinding::getRejectReason, why));
        notifications.send(b.getParentId(), "BIND", "BIND_REJECTED", "对方已拒绝本次绑定",
                why == null ? "请和孩子确认手机号或学号后，再重新发起。" : "孩子留言：" + why, b.getId());
        FamilyBinding saved = bindingMapper.selectById(b.getId());
        return studentView(saved, userMapper.selectById(saved.getParentId()));
    }

    // ------------------------------------------------------------------ 解绑（任一方均可发起）

    @Transactional
    public void unbindByParent(Long parentId, Long bindingId, boolean confirm) {
        FamilyBinding b = requireBound(requireOwn(bindingId, FamilyBinding::getParentId, parentId), confirm,
                "解绑后将立即无法查看孩子的学情，历史消息保留。确认解绑？");
        markUnbound(b);
        notifications.send(b.getStudentId(), "BIND", "BIND_UNBOUND",
                nickname(userMapper.selectById(parentId), "一位家长") + " 已解除与你的绑定",
                "对方已不能再查看你的学习数据。", b.getId());
    }

    @Transactional
    public void unbindByStudent(Long studentId, Long bindingId, boolean confirm) {
        FamilyBinding b = requireBound(requireOwn(bindingId, FamilyBinding::getStudentId, studentId), confirm,
                "解绑后这位家长将立即无法查看你的学习数据，历史消息保留。确认解绑？");
        markUnbound(b);
        notifications.send(b.getParentId(), "BIND", "BIND_UNBOUND",
                nickname(userMapper.selectById(studentId), "孩子") + " 已解除与你的绑定",
                "已无法再查看该孩子的学习数据；如需继续关注，可重新发起绑定。", b.getId());
    }

    /** 家长改与某个孩子的关系称呼（UC-P-09）；只能改自己已绑定的，否则 403 / 409 NOT_BOUND */
    @Transactional
    public ParentBindingView setRelation(Long parentId, Long bindingId, String relation) {
        FamilyBinding b = requireOwn(bindingId, FamilyBinding::getParentId, parentId);
        if (!BOUND.equals(b.getStatus())) {
            throw BizException.conflict("NOT_BOUND", "当前未处于绑定状态", b.getStatus());
        }
        bindingMapper.update(null, new LambdaUpdateWrapper<FamilyBinding>()
                .eq(FamilyBinding::getId, bindingId)
                .set(FamilyBinding::getRelation, relation == null || relation.isBlank() ? null : relation.trim()));
        return parentView(bindingMapper.selectById(bindingId));
    }

    /**
     * 账号注销时调用（UC-C-04）：已绑定的全部解绑并通知对方；还在等确认的申请一律作废（记为拒绝，原因"账号已注销"）。
     */
    @Transactional
    public void releaseForDeletedUser(User user) {
        boolean parent = "PARENT".equals(user.getRole());
        SFunction<FamilyBinding, ?> mine = parent ? FamilyBinding::getParentId : FamilyBinding::getStudentId;
        List<FamilyBinding> rows = bindingMapper.selectList(new LambdaQueryWrapper<FamilyBinding>()
                .eq(mine, user.getId())
                .in(FamilyBinding::getStatus, PENDING, BOUND));
        for (FamilyBinding b : rows) {
            if (BOUND.equals(b.getStatus())) {
                markUnbound(b);
                Long other = parent ? b.getStudentId() : b.getParentId();
                notifications.send(other, "BIND", "BIND_UNBOUND",
                        nickname(user, parent ? "一位家长" : "孩子") + " 已注销账号，绑定已解除",
                        parent ? "对方已不能再查看你的学习数据。" : "已无法再查看该孩子的学习数据。", b.getId());
            } else {
                bindingMapper.update(null, new LambdaUpdateWrapper<FamilyBinding>()
                        .eq(FamilyBinding::getId, b.getId())
                        .eq(FamilyBinding::getStatus, PENDING)
                        .set(FamilyBinding::getStatus, "REJECTED")
                        .set(FamilyBinding::getRejectReason, "账号已注销"));
            }
        }
    }

    // ------------------------------------------------------------------ 内部

    /** 11 位数字按手机号查，其余按学号查；找不到、已注销、已禁用都提示未找到（E1） */
    private User findStudent(String account) {
        User u;
        if (account.matches("^\\d{11}$")) {
            u = userMapper.selectOne(new LambdaQueryWrapper<User>().eq(User::getPhone, account));
            if (u == null || u.getDeletedAt() != null || u.getStatus() == null || u.getStatus() != 1) {
                throw new BizException(HttpStatus.BAD_REQUEST, "STUDENT_NOT_FOUND", "该手机号未注册，请确认后重试");
            }
        } else {
            List<StudentProfile> profiles = profileMapper.selectList(new LambdaQueryWrapper<StudentProfile>()
                    .eq(StudentProfile::getStudentNo, account));
            if (profiles.size() > 1) {
                throw new BizException(HttpStatus.BAD_REQUEST, "STUDENT_NO_AMBIGUOUS", "该学号对应多个账号，请改用孩子的手机号");
            }
            u = profiles.isEmpty() ? null : userMapper.selectById(profiles.get(0).getUserId());
            if (u == null || u.getDeletedAt() != null || u.getStatus() == null || u.getStatus() != 1) {
                throw new BizException(HttpStatus.BAD_REQUEST, "STUDENT_NOT_FOUND", "未找到该学号，请确认后重试");
            }
        }
        if (!"STUDENT".equals(u.getRole())) {
            throw new BizException(HttpStatus.BAD_REQUEST, "NOT_STUDENT", "该账号不是学生账号，请输入孩子的手机号或学号");
        }
        return u;
    }

    private void lockUsers(Long a, Long b) {
        userMapper.selectList(new LambdaQueryWrapper<User>()
                .in(User::getId, a, b)
                .orderByAsc(User::getId)
                .last("FOR UPDATE"));
    }

    /** 加锁后用锁定读，读到其他事务刚提交的数据（可重复读隔离级别下普通查询读的是快照） */
    private FamilyBinding bindingOf(Long parentId, Long studentId) {
        return bindingMapper.selectOne(new LambdaQueryWrapper<FamilyBinding>()
                .eq(FamilyBinding::getParentId, parentId)
                .eq(FamilyBinding::getStudentId, studentId)
                .last("FOR UPDATE"));
    }

    private long boundCount(SFunction<FamilyBinding, Long> column, Long id) {
        return bindingMapper.selectCount(new LambdaQueryWrapper<FamilyBinding>()
                .eq(column, id)
                .eq(FamilyBinding::getStatus, BOUND)
                .last("FOR UPDATE"));
    }

    private void expireStale(SFunction<FamilyBinding, Long> column, Long id) {
        bindingMapper.update(null, new LambdaUpdateWrapper<FamilyBinding>()
                .eq(column, id)
                .eq(FamilyBinding::getStatus, PENDING)
                .le(FamilyBinding::getExpireAt, LocalDateTime.now(clock))
                .set(FamilyBinding::getStatus, "EXPIRED"));
    }

    /** 满 24 小时即失效：expire_at 当刻起不能再确认（23:59 可以，24:00 / 24:01 不行） */
    private boolean expired(FamilyBinding b, LocalDateTime now) {
        return b.getExpireAt() != null && !now.isBefore(b.getExpireAt());
    }

    private FamilyBinding requireOwn(Long bindingId,
                                     SFunction<FamilyBinding, Long> owner,
                                     Long userId) {
        FamilyBinding b = bindingId == null ? null : bindingMapper.selectById(bindingId);
        if (b == null || !userId.equals(owner.apply(b))) {
            throw BizException.forbidden();
        }
        return b;
    }

    /** 锁住双方后重新读取，确认 / 拒绝同一申请时不会两边都成功 */
    private FamilyBinding lockPending(FamilyBinding own) {
        lockUsers(own.getParentId(), own.getStudentId());
        FamilyBinding b = bindingOf(own.getParentId(), own.getStudentId());
        if (!PENDING.equals(b.getStatus())) {
            throw BizException.conflict("REQUEST_HANDLED", "该申请已处理", b.getStatus());
        }
        if (expired(b, LocalDateTime.now(clock))) {
            throw BizException.conflict("BIND_EXPIRED", "申请已超过 24 小时自动失效，可请家长重新发起", "EXPIRED");
        }
        return b;
    }

    private FamilyBinding requireBound(FamilyBinding b, boolean confirm, String confirmMessage) {
        if (!BOUND.equals(b.getStatus())) {
            throw BizException.conflict("NOT_BOUND", "当前未处于绑定状态", b.getStatus());
        }
        if (!confirm) {
            throw BizException.conflict("CONFIRM_REQUIRED", confirmMessage, null);
        }
        return b;
    }

    private void markUnbound(FamilyBinding b) {
        bindingMapper.update(null, new LambdaUpdateWrapper<FamilyBinding>()
                .eq(FamilyBinding::getId, b.getId())
                .eq(FamilyBinding::getStatus, BOUND)
                .set(FamilyBinding::getStatus, "UNBOUND")
                .set(FamilyBinding::getUnbindAt, LocalDateTime.now(clock)));
    }

    private Map<Long, User> usersById(List<Long> ids) {
        return ids.isEmpty() ? Map.of() : userMapper.selectBatchIds(ids.stream().distinct().toList()).stream()
                .collect(Collectors.toMap(User::getId, Function.identity()));
    }

    private ParentBindingView parentView(FamilyBinding b) {
        StudentProfile p = profileMapper.selectOne(new LambdaQueryWrapper<StudentProfile>()
                .eq(StudentProfile::getUserId, b.getStudentId()));
        return parentView(b, userMapper.selectById(b.getStudentId()), p);
    }

    /** 真实姓名与年级只在已绑定时给出：凭手机号发起申请不应能查到别人家孩子的姓名 */
    private ParentBindingView parentView(FamilyBinding b, User u, StudentProfile p) {
        boolean bound = BOUND.equals(b.getStatus());
        return new ParentBindingView(b.getId(), b.getStudentId(), u == null ? null : u.getNickname(),
                u == null ? null : AuthService.maskPhone(u.getPhone()),
                bound && p != null ? p.getRealName() : null, bound && p != null ? p.getGrade() : null,
                b.getRelation(), effectiveStatus(b), b.getApplyAt(), b.getExpireAt(), b.getBoundAt(), b.getUnbindAt(),
                b.getRejectReason());
    }

    private StudentBindingView studentView(FamilyBinding b, User parent) {
        return new StudentBindingView(b.getId(), b.getParentId(), parent == null ? null : parent.getNickname(),
                parent == null ? null : AuthService.maskPhone(parent.getPhone()), b.getRelation(), effectiveStatus(b),
                b.getApplyAt(), b.getExpireAt(), b.getBoundAt());
    }

    private String effectiveStatus(FamilyBinding b) {
        return PENDING.equals(b.getStatus()) && expired(b, LocalDateTime.now(clock)) ? "EXPIRED" : b.getStatus();
    }

    private String displayName(User student) {
        StudentProfile p = profileMapper.selectOne(new LambdaQueryWrapper<StudentProfile>()
                .eq(StudentProfile::getUserId, student.getId()));
        return p != null && p.getRealName() != null ? p.getRealName() : nickname(student, "孩子");
    }

    private static String nickname(User u, String fallback) {
        return u == null || u.getNickname() == null || u.getNickname().isBlank() ? fallback : u.getNickname();
    }
}
