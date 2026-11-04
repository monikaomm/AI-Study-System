package com.studyplan.service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.studyplan.ai.AiTutorService;
import com.studyplan.common.BizException;
import com.studyplan.common.PageResult;
import com.studyplan.config.AppProperties;
import com.studyplan.dto.AdminDtos.AiConfig;
import com.studyplan.dto.AdminDtos.AnnouncementInput;
import com.studyplan.dto.AdminDtos.AnnouncementRow;
import com.studyplan.dto.AdminDtos.AuditRow;
import com.studyplan.dto.AdminDtos.AuditStatusInput;
import com.studyplan.dto.AdminDtos.ContentRow;
import com.studyplan.dto.AdminDtos.KpInput;
import com.studyplan.dto.AdminDtos.KpRow;
import com.studyplan.dto.AdminDtos.KpUpdateInput;
import com.studyplan.dto.AdminDtos.Overview;
import com.studyplan.dto.AdminDtos.ReviewInput;
import com.studyplan.dto.AdminDtos.UserDetail;
import com.studyplan.dto.AdminDtos.UserRow;
import com.studyplan.entity.AnswerRecord;
import com.studyplan.entity.KnowledgePoint;
import com.studyplan.entity.Message;
import com.studyplan.entity.Notification;
import com.studyplan.entity.Paper;
import com.studyplan.entity.PlanTask;
import com.studyplan.entity.QaRecord;
import com.studyplan.entity.Question;
import com.studyplan.entity.QuestionAudit;
import com.studyplan.entity.QuestionKp;
import com.studyplan.entity.StudyPlan;
import com.studyplan.entity.User;
import com.studyplan.entity.WrongQuestion;
import com.studyplan.mapper.AnswerRecordMapper;
import com.studyplan.mapper.ClazzMapper;
import com.studyplan.mapper.KnowledgePointMapper;
import com.studyplan.mapper.MessageMapper;
import com.studyplan.mapper.NotificationMapper;
import com.studyplan.mapper.PaperMapper;
import com.studyplan.mapper.PlanTaskMapper;
import com.studyplan.mapper.QaRecordMapper;
import com.studyplan.mapper.QuestionAuditMapper;
import com.studyplan.mapper.QuestionKpMapper;
import com.studyplan.mapper.QuestionMapper;
import com.studyplan.mapper.StudyPlanMapper;
import com.studyplan.mapper.UserMapper;
import com.studyplan.mapper.WrongQuestionMapper;

/**
 * 后台管理（UC-C-08 / UC-A-01~06）。
 *
 * <p>所有方法都假定调用方已经是 ADMIN —— 角色校验由 AuthInterceptor 按 /api/admin/ 前缀完成，
 * 管理员 ID 从 UserContext 传入，用于审计字段（question_audit.auditor_id）与自我保护判断。
 */
@Service
public class AdminService {

    /** 公告在 notification 里的固定取值 */
    private static final String ANNOUNCE_TYPE = "SYSTEM";
    private static final String ANNOUNCE_PREFIX = "ANNOUNCE";

    private static final Set<String> ANNOUNCE_ROLES = Set.of("STUDENT", "TEACHER", "PARENT");

    private final UserMapper userMapper;
    private final QuestionMapper questionMapper;
    private final QuestionAuditMapper auditMapper;
    private final QuestionKpMapper questionKpMapper;
    private final KnowledgePointMapper kpMapper;
    private final NotificationMapper notificationMapper;
    private final QaRecordMapper qaMapper;
    private final MessageMapper messageMapper;
    private final WrongQuestionMapper wrongMapper;
    private final StudyPlanMapper planMapper;
    private final PaperMapper paperMapper;
    private final AnswerRecordMapper answerMapper;
    private final ClazzMapper clazzMapper;
    private final PlanTaskMapper planTaskMapper;
    private final CatalogService catalog;
    private final AiTutorService aiTutor;
    private final AppProperties props;
    private final Clock clock;
    @org.springframework.beans.factory.annotation.Autowired
    private org.springframework.security.crypto.password.PasswordEncoder passwordEncoder;

    public AdminService(UserMapper userMapper, QuestionMapper questionMapper, QuestionAuditMapper auditMapper,
                        QuestionKpMapper questionKpMapper, KnowledgePointMapper kpMapper,
                        NotificationMapper notificationMapper, QaRecordMapper qaMapper, MessageMapper messageMapper,
                        WrongQuestionMapper wrongMapper, StudyPlanMapper planMapper, PaperMapper paperMapper,
                        AnswerRecordMapper answerMapper, ClazzMapper clazzMapper, PlanTaskMapper planTaskMapper,
                        CatalogService catalog, AiTutorService aiTutor, AppProperties props, Clock clock) {
        this.userMapper = userMapper;
        this.questionMapper = questionMapper;
        this.auditMapper = auditMapper;
        this.questionKpMapper = questionKpMapper;
        this.kpMapper = kpMapper;
        this.notificationMapper = notificationMapper;
        this.qaMapper = qaMapper;
        this.messageMapper = messageMapper;
        this.wrongMapper = wrongMapper;
        this.planMapper = planMapper;
        this.paperMapper = paperMapper;
        this.answerMapper = answerMapper;
        this.clazzMapper = clazzMapper;
        this.planTaskMapper = planTaskMapper;
        this.catalog = catalog;
        this.aiTutor = aiTutor;
        this.props = props;
        this.clock = clock;
    }

    // ==================== 概览 ====================

    public Overview overview() {
        long users = activeUsers(null);
        return new Overview(
                users,
                activeUsers("STUDENT"),
                activeUsers("TEACHER"),
                activeUsers("PARENT"),
                activeUsers("ADMIN"),
                questionMapper.selectCount(new LambdaQueryWrapper<Question>().isNull(Question::getDeletedAt)),
                auditMapper.selectCount(new LambdaQueryWrapper<QuestionAudit>().eq(QuestionAudit::getStatus, "PENDING")),
                blockedContent(),
                clazzMapper.selectCount(null),
                paperMapper.selectCount(null));
    }

    private long activeUsers(String role) {
        LambdaQueryWrapper<User> q = new LambdaQueryWrapper<User>().isNull(User::getDeletedAt);
        if (role != null) {
            q.eq(User::getRole, role);
        }
        return userMapper.selectCount(q);
    }

    /** 内容审核待处理量：答疑与消息里 audit_status=0 的条数之和 */
    private long blockedContent() {
        long qa = qaMapper.selectCount(new LambdaQueryWrapper<QaRecord>().eq(QaRecord::getAuditStatus, 0));
        long msg = messageMapper.selectCount(new LambdaQueryWrapper<Message>().eq(Message::getAuditStatus, 0));
        return qa + msg;
    }

    // ==================== 用户管理（A-01） ====================

    public PageResult<UserRow> users(String role, String keyword, Integer status, long page, long size) {
        LambdaQueryWrapper<User> q = new LambdaQueryWrapper<User>().isNull(User::getDeletedAt);
        if (role != null && !role.isBlank()) {
            q.eq(User::getRole, role.trim().toUpperCase());
        }
        if (status != null) {
            q.eq(User::getStatus, status);
        }
        if (keyword != null && !keyword.isBlank()) {
            String k = keyword.trim();
            q.and(w -> w.like(User::getPhone, k).or().like(User::getNickname, k));
        }
        q.orderByDesc(User::getId);
        Page<User> p = userMapper.selectPage(page(page, size), q);
        LocalDateTime now = LocalDateTime.now(clock);
        List<UserRow> rows = p.getRecords().stream().map(u -> new UserRow(
                u.getId(), u.getPhone(), u.getRole(), u.getNickname(), nz(u.getStatus()),
                u.getLockedUntil() != null && u.getLockedUntil().isAfter(now),
                u.getLastLoginAt(), u.getCreateTime())).toList();
        return new PageResult<>(rows, p.getTotal(), p.getCurrent(), p.getSize());
    }

    public UserDetail userDetail(Long id) {
        User u = requireUser(id);
        return new UserDetail(u.getId(), u.getPhone(), u.getRole(), u.getNickname(), u.getAvatar(),
                nz(u.getStatus()), nz(u.getFailCount()), u.getLockedUntil(), nz(u.getTokenVersion()),
                u.getLastLoginAt(), u.getCreateTime(),
                wrongMapper.selectCount(new LambdaQueryWrapper<WrongQuestion>()
                        .eq(WrongQuestion::getStudentId, id).isNull(WrongQuestion::getDeletedAt)),
                planMapper.selectCount(new LambdaQueryWrapper<StudyPlan>().eq(StudyPlan::getStudentId, id)),
                paperMapper.selectCount(new LambdaQueryWrapper<Paper>().eq(Paper::getCreatorId, id)),
                answerMapper.selectCount(new LambdaQueryWrapper<AnswerRecord>().eq(AnswerRecord::getStudentId, id)));
    }

    /**
     * 启用 / 禁用账号。
     * 保护规则：不能改自己（避免把自己锁在门外）；不能禁用最后一名可用管理员。
     * 禁用时 token_version +1，让该账号已签发的 token 立即失效。
     */
    @Transactional
    public UserRow setUserStatus(Long adminId, Long targetId, Integer status) {
        if (status == null || (status != 0 && status != 1)) {
            throw BizException.badRequest("状态只能是 1（启用）或 0（禁用）");
        }
        if (Objects.equals(adminId, targetId)) {
            throw BizException.conflict("SELF_OPERATION", "不能修改自己的账号状态", null);
        }
        User target = requireUser(targetId);
        if (nz(target.getStatus()) == status) {
            return userRow(target, LocalDateTime.now(clock));
        }
        if (status == 0 && "ADMIN".equals(target.getRole())) {
            long otherAdmins = userMapper.selectCount(new LambdaQueryWrapper<User>()
                    .eq(User::getRole, "ADMIN").eq(User::getStatus, 1)
                    .isNull(User::getDeletedAt).ne(User::getId, targetId));
            if (otherAdmins == 0) {
                throw BizException.conflict("LAST_ADMIN", "这是最后一名可用管理员，不能禁用", null);
            }
        }
        target.setStatus(status);
        if (status == 0) {
            target.setTokenVersion(nz(target.getTokenVersion()) + 1);
        }
        userMapper.updateById(target);
        return userRow(target, LocalDateTime.now(clock));
    }

    private User requireUser(Long id) {
        User u = id == null ? null : userMapper.selectById(id);
        if (u == null || u.getDeletedAt() != null) {
            throw new BizException(HttpStatus.NOT_FOUND, "NOT_FOUND", "用户不存在");
        }
        return u;
    }

    @Transactional
    public void resetPassword(Long adminId, Long userId, String password) {
        if (adminId.equals(userId)) throw BizException.conflict("SELF_OPERATION", "请在账号设置中修改自己的密码", null);
        if (password == null || !password.matches(com.studyplan.dto.AuthDtos.PASSWORD_REGEX)) {
            throw BizException.badRequest(com.studyplan.dto.AuthDtos.PASSWORD_MSG);
        }
        User target = userMapper.selectOne(new LambdaQueryWrapper<User>().eq(User::getId, userId).last("FOR UPDATE"));
        if (target == null || target.getDeletedAt() != null) throw BizException.forbidden();
        userMapper.update(null, new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<User>()
                .eq(User::getId, userId).set(User::getPasswordHash, passwordEncoder.encode(password))
                .setSql("token_version = token_version + 1").set(User::getFailCount, 0).set(User::getLockedUntil, null));
        Notification n = new Notification();
        n.setReceiverId(userId); n.setType("SYSTEM"); n.setSubType("SECURITY");
        n.setTitle("管理员重置了你的密码");
        n.setContent("账号密码已由管理员重置，原登录已失效。如非本人申请，请联系管理员。");
        n.setBizId(adminId); n.setReadFlag(0); n.setCreateTime(LocalDateTime.now(clock));
        notificationMapper.insert(n);
    }

    private UserRow userRow(User u, LocalDateTime now) {
        return new UserRow(u.getId(), u.getPhone(), u.getRole(), u.getNickname(), nz(u.getStatus()),
                u.getLockedUntil() != null && u.getLockedUntil().isAfter(now),
                u.getLastLoginAt(), u.getCreateTime());
    }

    // ==================== 题源审核（A-02） ====================

    public PageResult<AuditRow> audits(String status, long page, long size) {
        LambdaQueryWrapper<QuestionAudit> q = new LambdaQueryWrapper<>();
        if (status != null && !status.isBlank()) {
            q.eq(QuestionAudit::getStatus, status.trim().toUpperCase());
        }
        q.orderByDesc(QuestionAudit::getSubmitAt, QuestionAudit::getId);
        Page<QuestionAudit> p = auditMapper.selectPage(page(page, size), q);

        Map<Long, Question> questions = byId(p.getRecords().stream()
                .map(QuestionAudit::getQuestionId).distinct().toList(), questionMapper::selectBatchIds, Question::getId);
        Map<Long, User> submitters = byId(p.getRecords().stream()
                .map(QuestionAudit::getSubmitterId).distinct().toList(), userMapper::selectBatchIds, User::getId);

        List<AuditRow> rows = p.getRecords().stream().map(a -> {
            Question qt = questions.get(a.getQuestionId());
            User s = submitters.get(a.getSubmitterId());
            return new AuditRow(a.getId(), a.getQuestionId(),
                    qt == null ? null : qt.getStem(),
                    qt == null ? null : qt.getType(),
                    qt == null ? null : qt.getDifficulty(),
                    a.getSubmitterId(), s == null ? null : s.getNickname(),
                    a.getStatus(), a.getOpinion(), a.getSubmitAt(), a.getAuditAt());
        }).toList();
        return new PageResult<>(rows, p.getTotal(), p.getCurrent(), p.getSize());
    }

    /**
     * 审核一条待审题。通过把题目 audit_status 置 2（审核通过但语义上仍可用），拒绝置 0（不可用）。
     * 只能审 PENDING 的记录，避免重复审核覆盖前一次的结论。
     */
    @Transactional
    public AuditRow reviewAudit(Long adminId, Long auditId, ReviewInput in) {
        if (in == null || in.approve() == null) {
            throw BizException.badRequest("请给出审核结论");
        }
        QuestionAudit a = auditMapper.selectById(auditId);
        if (a == null) {
            throw new BizException(HttpStatus.NOT_FOUND, "NOT_FOUND", "审核记录不存在");
        }
        if (!"PENDING".equals(a.getStatus())) {
            throw BizException.conflict("ALREADY_REVIEWED", "该题已审核过", null);
        }
        String opinion = in.opinion() == null ? null : in.opinion().trim();
        if (!in.approve() && (opinion == null || opinion.isEmpty())) {
            throw BizException.badRequest("拒绝时请填写审核意见");
        }
        if (opinion != null && opinion.length() > 255) {
            throw BizException.badRequest("审核意见不能超过 255 字");
        }
        a.setStatus(in.approve() ? "APPROVED" : "REJECTED");
        a.setOpinion(opinion);
        a.setAuditorId(adminId);
        a.setAuditAt(LocalDateTime.now(clock));
        auditMapper.updateById(a);

        Question qt = questionMapper.selectById(a.getQuestionId());
        if (qt != null) {
            qt.setAuditStatus(in.approve() ? 2 : 0);
            qt.setUpdateTime(LocalDateTime.now(clock));
            questionMapper.updateById(qt);
        }
        User submitter = userMapper.selectById(a.getSubmitterId());
        return new AuditRow(a.getId(), a.getQuestionId(),
                qt == null ? null : qt.getStem(), qt == null ? null : qt.getType(),
                qt == null ? null : qt.getDifficulty(),
                a.getSubmitterId(), submitter == null ? null : submitter.getNickname(),
                a.getStatus(), a.getOpinion(), a.getSubmitAt(), a.getAuditAt());
    }

    // ==================== 知识点维护（A-03） ====================

    public List<KpRow> knowledgePoints(Long subjectId) {
        catalog.requireSubject(subjectId);
        List<KnowledgePoint> kps = catalog.knowledgePoints(subjectId);
        Map<Long, Long> counts = questionKpMapper.selectList(new LambdaQueryWrapper<QuestionKp>()
                        .in(QuestionKp::getKpId, kps.stream().map(KnowledgePoint::getId).toList()))
                .stream().collect(Collectors.groupingBy(QuestionKp::getKpId, Collectors.counting()));
        return kps.stream().map(k -> new KpRow(k.getId(), k.getSubjectId(), k.getParentId(), k.getName(),
                nz(k.getLevel()), counts.getOrDefault(k.getId(), 0L))).toList();
    }

    @Transactional
    public KpRow createKp(KpInput in) {
        if (in == null) {
            throw BizException.badRequest("参数不能为空");
        }
        catalog.requireSubject(in.subjectId());
        String name = requireKpName(in.name());
        Integer level = resolveLevel(in.subjectId(), in.parentId(), in.level());
        KnowledgePoint kp = new KnowledgePoint();
        kp.setSubjectId(in.subjectId());
        kp.setParentId(in.parentId());
        kp.setName(name);
        kp.setLevel(level);
        kpMapper.insert(kp);
        return new KpRow(kp.getId(), kp.getSubjectId(), kp.getParentId(), kp.getName(), nz(kp.getLevel()), 0L);
    }

    @Transactional
    public KpRow updateKp(Long id, KpUpdateInput in) {
        KnowledgePoint kp = requireKp(id);
        if (in == null) {
            throw BizException.badRequest("参数不能为空");
        }
        if (in.name() != null) {
            kp.setName(requireKpName(in.name()));
        }
        if (in.parentId() != null) {
            if (in.parentId().equals(id)) {
                throw BizException.badRequest("上级知识点不能是自己");
            }
            assertNotDescendant(id, in.parentId());
            KnowledgePoint parent = requireKp(in.parentId());
            if (!parent.getSubjectId().equals(kp.getSubjectId())) {
                throw BizException.badRequest("上级知识点不属于同一科目");
            }
            kp.setParentId(in.parentId());
        }
        kp.setLevel(resolveLevel(kp.getSubjectId(), kp.getParentId(), in.level()));
        kpMapper.updateById(kp);
        long count = questionKpMapper.selectCount(new LambdaQueryWrapper<QuestionKp>().eq(QuestionKp::getKpId, id));
        return new KpRow(kp.getId(), kp.getSubjectId(), kp.getParentId(), kp.getName(), nz(kp.getLevel()), count);
    }

    /**
     * 删除知识点。有下级、或被题目 / 错题 / 计划任务 / 答疑引用时拒绝（外键会拦住，这里先给出可读的原因）。
     */
    @Transactional
    public void deleteKp(Long id) {
        requireKp(id);
        long children = kpMapper.selectCount(new LambdaQueryWrapper<KnowledgePoint>().eq(KnowledgePoint::getParentId, id));
        if (children > 0) {
            throw BizException.conflict("HAS_CHILDREN", "该知识点还有下级，请先删除下级", null);
        }
        long used = questionKpMapper.selectCount(new LambdaQueryWrapper<QuestionKp>().eq(QuestionKp::getKpId, id))
                + wrongMapper.selectCount(new LambdaQueryWrapper<WrongQuestion>().eq(WrongQuestion::getKpId, id))
                + planTaskMapper.selectCount(new LambdaQueryWrapper<PlanTask>().eq(PlanTask::getKpId, id))
                + qaMapper.selectCount(new LambdaQueryWrapper<QaRecord>().eq(QaRecord::getKpId, id));
        if (used > 0) {
            throw BizException.conflict("KP_IN_USE", "该知识点已被题目、错题、计划任务或答疑引用，不能删除", null);
        }
        kpMapper.deleteById(id);
    }

    private KnowledgePoint requireKp(Long id) {
        KnowledgePoint kp = id == null ? null : kpMapper.selectById(id);
        if (kp == null) {
            throw new BizException(HttpStatus.NOT_FOUND, "NOT_FOUND", "知识点不存在");
        }
        return kp;
    }

    private String requireKpName(String name) {
        String n = name == null ? "" : name.trim();
        if (n.isEmpty()) {
            throw BizException.badRequest("知识点名称不能为空");
        }
        if (n.length() > 64) {
            throw BizException.badRequest("知识点名称不能超过 64 字");
        }
        return n;
    }

    /** 层级：显式给了就用（限 1~3），否则按上级推断 */
    private Integer resolveLevel(Long subjectId, Long parentId, Integer level) {
        if (parentId == null) {
            if (level != null && level != 1) {
                throw BizException.badRequest("顶层知识点的层级只能是 1");
            }
            return 1;
        }
        KnowledgePoint parent = requireKp(parentId);
        if (!parent.getSubjectId().equals(subjectId)) {
            throw BizException.badRequest("上级知识点不属于同一科目");
        }
        int derived = nz(parent.getLevel()) + 1;
        if (derived > 3) {
            throw BizException.badRequest("知识点最多三层");
        }
        if (level != null && level != derived) {
            throw BizException.badRequest("层级与上级不匹配，应为 " + derived);
        }
        return derived;
    }

    /** 防止把某节点挂到自己的后代下面，形成环 */
    private void assertNotDescendant(Long id, Long candidateParentId) {
        KnowledgePoint cur = requireKp(candidateParentId);
        for (int depth = 0; depth < 8 && cur != null; depth++) {
            if (cur.getId().equals(id)) {
                throw BizException.badRequest("不能把知识点移动到它自己的下级里");
            }
            cur = cur.getParentId() == null ? null : kpMapper.selectById(cur.getParentId());
        }
    }

    // ==================== 公告（A-05） ====================

    /**
     * 公告列表。公告复用 notification，同一批次共享 biz_id，这里按批次聚合成一行。
     * 数量级很小（管理员手动发送），因此聚合在内存里做。
     */
    public PageResult<AnnouncementRow> announcements(long page, long size) {
        List<Notification> all = notificationMapper.selectList(new LambdaQueryWrapper<Notification>()
                .eq(Notification::getType, ANNOUNCE_TYPE)
                .likeRight(Notification::getSubType, ANNOUNCE_PREFIX)
                .orderByDesc(Notification::getBizId, Notification::getId));
        Map<Long, List<Notification>> groups = new LinkedHashMap<>();
        for (Notification n : all) {
            groups.computeIfAbsent(n.getBizId() == null ? 0L : n.getBizId(), k -> new ArrayList<>()).add(n);
        }
        List<AnnouncementRow> rows = new ArrayList<>();
        for (Map.Entry<Long, List<Notification>> e : groups.entrySet()) {
            Notification first = e.getValue().get(0);
            LocalDateTime at = e.getValue().stream().map(Notification::getCreateTime)
                    .filter(Objects::nonNull).min(LocalDateTime::compareTo).orElse(first.getCreateTime());
            rows.add(new AnnouncementRow(e.getKey(), first.getTitle(), first.getContent(),
                    roleOfSubType(first.getSubType()), e.getValue().size(), at));
        }
        rows.sort((a, b) -> b.createTime() == null || a.createTime() == null ? 0 : b.createTime().compareTo(a.createTime()));
        long total = rows.size();
        long from = Math.max(0, (page - 1) * size);
        int to = (int) Math.min(rows.size(), from + size);
        List<AnnouncementRow> slice = from >= rows.size() ? List.of() : rows.subList((int) from, to);
        return new PageResult<>(List.copyOf(slice), total, page, size);
    }

    private String roleOfSubType(String subType) {
        if (subType == null || subType.length() <= ANNOUNCE_PREFIX.length()) {
            return null;
        }
        String rest = subType.substring(ANNOUNCE_PREFIX.length());
        return rest.startsWith("-") ? rest.substring(1) : null;
    }

    /** 发送公告：给目标角色（或全部）每个可用账号写一条 SYSTEM 通知，同一批次共享 biz_id */
    @Transactional
    public AnnouncementRow createAnnouncement(AnnouncementInput in) {
        if (in == null) {
            throw BizException.badRequest("参数不能为空");
        }
        String title = in.title() == null ? "" : in.title().trim();
        if (title.isEmpty()) {
            throw BizException.badRequest("公告标题不能为空");
        }
        if (title.length() > 64) {
            throw BizException.badRequest("公告标题不能超过 64 字");
        }
        String content = in.content() == null ? "" : in.content().trim();
        if (content.length() > 512) {
            throw BizException.badRequest("公告正文不能超过 512 字");
        }
        String role = in.role() == null || in.role().isBlank() ? null : in.role().trim().toUpperCase();
        if (role != null && !ANNOUNCE_ROLES.contains(role)) {
            throw BizException.badRequest("公告对象只能是 STUDENT / TEACHER / PARENT，或留空表示全部");
        }

        LambdaQueryWrapper<User> target = new LambdaQueryWrapper<User>()
                .eq(User::getStatus, 1).isNull(User::getDeletedAt);
        if (role != null) {
            target.eq(User::getRole, role);
        } else {
            target.in(User::getRole, ANNOUNCE_ROLES);
        }
        List<User> receivers = userMapper.selectList(target);
        if (receivers.isEmpty()) {
            throw BizException.conflict("NO_RECEIVER", "该范围内没有可用账号", null);
        }

        long groupId = nextAnnounceGroupId();
        LocalDateTime now = LocalDateTime.now(clock);
        String subType = role == null ? ANNOUNCE_PREFIX : ANNOUNCE_PREFIX + "-" + role;
        for (User u : receivers) {
            Notification n = new Notification();
            n.setReceiverId(u.getId());
            n.setType(ANNOUNCE_TYPE);
            n.setSubType(subType);
            n.setTitle(title);
            n.setContent(content.isEmpty() ? null : content);
            n.setBizId(groupId);
            n.setReadFlag(0);
            n.setCreateTime(now);
            notificationMapper.insert(n);
        }
        return new AnnouncementRow(groupId, title, content.isEmpty() ? null : content, role, receivers.size(), now);
    }

    private long nextAnnounceGroupId() {
        List<Notification> latest = notificationMapper.selectList(new LambdaQueryWrapper<Notification>()
                .eq(Notification::getType, ANNOUNCE_TYPE)
                .likeRight(Notification::getSubType, ANNOUNCE_PREFIX)
                .orderByDesc(Notification::getBizId)
                .last("limit 1"));
        if (latest.isEmpty() || latest.get(0).getBizId() == null) {
            return 1L;
        }
        return latest.get(0).getBizId() + 1;
    }

    @Transactional
    public int deleteAnnouncement(Long groupId) {
        if (groupId == null) {
            throw BizException.badRequest("缺少公告组号");
        }
        return notificationMapper.delete(new LambdaQueryWrapper<Notification>()
                .eq(Notification::getType, ANNOUNCE_TYPE)
                .likeRight(Notification::getSubType, ANNOUNCE_PREFIX)
                .eq(Notification::getBizId, groupId));
    }

    // ==================== 内容审核（A-06） ====================

    /** kind=QA 查答疑记录，kind=MESSAGE 查站内消息；auditStatus 为空表示全部 */
    public PageResult<ContentRow> content(String kind, Integer auditStatus, long page, long size) {
        String k = kind == null ? "QA" : kind.trim().toUpperCase();
        if ("MESSAGE".equals(k)) {
            LambdaQueryWrapper<Message> q = new LambdaQueryWrapper<>();
            if (auditStatus != null) {
                q.eq(Message::getAuditStatus, auditStatus);
            }
            q.orderByDesc(Message::getId);
            Page<Message> p = messageMapper.selectPage(page(page, size), q);
            Map<Long, User> owners = byId(p.getRecords().stream().map(Message::getSenderId).distinct().toList(),
                    userMapper::selectBatchIds, User::getId);
            List<ContentRow> rows = p.getRecords().stream().map(m -> new ContentRow(m.getId(), "MESSAGE",
                    m.getSenderId(), nameOf(owners, m.getSenderId()), m.getContent(),
                    nz(m.getAuditStatus()), m.getSendTime())).toList();
            return new PageResult<>(rows, p.getTotal(), p.getCurrent(), p.getSize());
        }
        if (!"QA".equals(k)) {
            throw BizException.badRequest("kind 只能是 QA 或 MESSAGE");
        }
        LambdaQueryWrapper<QaRecord> q = new LambdaQueryWrapper<>();
        if (auditStatus != null) {
            q.eq(QaRecord::getAuditStatus, auditStatus);
        }
        q.orderByDesc(QaRecord::getId);
        Page<QaRecord> p = qaMapper.selectPage(page(page, size), q);
        Map<Long, User> owners = byId(p.getRecords().stream().map(QaRecord::getStudentId).distinct().toList(),
                userMapper::selectBatchIds, User::getId);
        List<ContentRow> rows = p.getRecords().stream().map(r -> new ContentRow(r.getId(), "QA",
                r.getStudentId(), nameOf(owners, r.getStudentId()), r.getAskText(),
                nz(r.getAuditStatus()), r.getCreateTime())).toList();
        return new PageResult<>(rows, p.getTotal(), p.getCurrent(), p.getSize());
    }

    @Transactional
    public ContentRow auditQa(Long id, AuditStatusInput in) {
        int status = requireAuditStatus(in);
        QaRecord r = qaMapper.selectById(id);
        if (r == null) {
            throw new BizException(HttpStatus.NOT_FOUND, "NOT_FOUND", "答疑记录不存在");
        }
        r.setAuditStatus(status);
        qaMapper.updateById(r);
        User owner = userMapper.selectById(r.getStudentId());
        return new ContentRow(r.getId(), "QA", r.getStudentId(), owner == null ? null : owner.getNickname(),
                r.getAskText(), status, r.getCreateTime());
    }

    @Transactional
    public ContentRow auditMessage(Long id, AuditStatusInput in) {
        int status = requireAuditStatus(in);
        Message m = messageMapper.selectById(id);
        if (m == null) {
            throw new BizException(HttpStatus.NOT_FOUND, "NOT_FOUND", "消息不存在");
        }
        m.setAuditStatus(status);
        messageMapper.updateById(m);
        User owner = userMapper.selectById(m.getSenderId());
        return new ContentRow(m.getId(), "MESSAGE", m.getSenderId(), owner == null ? null : owner.getNickname(),
                m.getContent(), status, m.getSendTime());
    }

    private int requireAuditStatus(AuditStatusInput in) {
        if (in == null || in.auditStatus() == null || (in.auditStatus() != 0 && in.auditStatus() != 1)) {
            throw BizException.badRequest("审核状态只能是 1（正常）或 0（拦截）");
        }
        return in.auditStatus();
    }

    // ==================== AI 配置（A-04，只读） ====================

    /**
     * AI 配置为只读展示：实际取值来自 application.yml / 环境变量（app.ai.*），不落库。
     * 按决策 D7，后台涉及"不可落地的真实运维操作"时用只读或假数据。
     */
    public AiConfig aiConfig() {
        String provider = aiTutor.getClass().getSimpleName();
        boolean mock = provider.startsWith("Mock");
        return new AiConfig(provider, props.getAi().getTimeout().toMillis(),
                props.getAi().getQuestionsPerMinute(), mock,
                "取值来自 app.ai.*（application.yml / 环境变量），后台只读展示；换真实大模型只需替换 AiTutorService 实现");
    }

    // ==================== 工具 ====================

    private static <T> Page<T> page(long page, long size) {
        long p = Math.max(1, page);
        long s = Math.min(200, Math.max(1, size));
        return new Page<>(p, s);
    }

    /** 批量取，返回 id → 实体；ids 为空时返回空 Map（避免 selectBatchIds 收到空集合） */
    private static <T> Map<Long, T> byId(List<Long> ids, Function<List<Long>, List<T>> loader,
                                         Function<T, Long> idOf) {
        if (ids == null || ids.isEmpty()) {
            return Map.of();
        }
        return loader.apply(ids).stream().collect(Collectors.toMap(idOf, Function.identity(), (a, b) -> a));
    }

    private static String nameOf(Map<Long, User> users, Long id) {
        User u = users.get(id);
        return u == null ? null : u.getNickname();
    }

    private static int nz(Integer v) {
        return v == null ? 0 : v;
    }
}
