package com.studyplan.service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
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
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.studyplan.common.BizException;
import com.studyplan.common.Texts;
import com.studyplan.dto.AnalysisDtos.WeaknessReport;
import com.studyplan.dto.MessageDtos.AckResult;
import com.studyplan.dto.MessageDtos.CardPoint;
import com.studyplan.dto.MessageDtos.ClassNoticeRequest;
import com.studyplan.dto.MessageDtos.ConversationView;
import com.studyplan.dto.MessageDtos.FeedbackRequest;
import com.studyplan.dto.MessageDtos.MessagePage;
import com.studyplan.dto.MessageDtos.MessageView;
import com.studyplan.dto.MessageDtos.MyTeacher;
import com.studyplan.dto.MessageDtos.NoticeResult;
import com.studyplan.dto.MessageDtos.ParentRef;
import com.studyplan.dto.MessageDtos.StudentCard;
import com.studyplan.dto.MessageDtos.StudentParents;
import com.studyplan.dto.MessageDtos.TeacherRef;
import com.studyplan.entity.ChatSession;
import com.studyplan.entity.ClassMember;
import com.studyplan.entity.Clazz;
import com.studyplan.entity.FamilyBinding;
import com.studyplan.entity.Message;
import com.studyplan.entity.Notification;
import com.studyplan.entity.SessionMember;
import com.studyplan.entity.User;
import com.studyplan.entity.WrongQuestion;
import com.studyplan.mapper.ChatSessionMapper;
import com.studyplan.mapper.ClassMemberMapper;
import com.studyplan.mapper.ClazzMapper;
import com.studyplan.mapper.FamilyBindingMapper;
import com.studyplan.mapper.MessageMapper;
import com.studyplan.mapper.NotificationMapper;
import com.studyplan.mapper.SessionMemberMapper;
import com.studyplan.mapper.UserMapper;
import com.studyplan.mapper.WrongQuestionMapper;
import com.studyplan.service.ClassService.StudentInfo;

/**
 * 家校沟通（UC-T-12 教师端 / UC-P-08 家长端 / UC-P-03 查看教师反馈）。
 * <ul>
 *   <li>私聊只在"教师 ↔ 家长"之间，且家长须已绑定（BOUND）一个在该教师班级里的孩子；不满足时不投递（E1 / E4，UC-C-06 权限）；</li>
 *   <li>消息 1~500 字（E2）；每人每分钟最多发 {@value #RATE_PER_MINUTE} 条（E3）；</li>
 *   <li>学情卡片 = 教师消息附带的学生学情片段（message.content_type=CARD、ref_student_id），按查看时的数据生成；
 *       查看者已不再有权限看这个学生时不显示卡片；</li>
 *   <li>对方有未读时不重复发通知，避免一段对话刷屏消息中心；</li>
 *   <li>班级通知不进会话，发到本班学生和他们已绑定家长的消息中心。</li>
 *   <li>UC-T-11 通讯：老师 ↔ 本班学生私聊；老师建"师生群"（群主 + 本班学生），学生成员仍在群主班里时可以发言、可以看，
 *       离开班级后自动失去发言与查看权限；家长在群里只读（种子数据里的家校群）。学生发的消息先过敏感词（与 AI 答疑同一词表）；</li>
 *   <li>UC-P-10 消息反馈：家长 / 学生对老师的私聊消息可以回复，也可以"确认收到"（一条 content_type=ACK 的消息，
 *       确认此前老师发来的全部消息；老师那边对应消息显示"已确认"）。</li>
 * </ul>
 * 所有消息都保留（管理员审查为 P2）；不是会话成员的与不存在的会话一样返回 403（S6）。
 */
@Service
public class MessageService {

    static final int RATE_PER_MINUTE = 10;
    private static final String GROUP_MESSAGE = "GROUP_MESSAGE";
    static final String ACK = "ACK";
    static final String ACK_TEXT = "已确认收到";
    private static final int PAGE = 30;

    private final ChatSessionMapper sessionMapper;
    private final SessionMemberMapper memberMapper;
    private final MessageMapper messageMapper;
    private final UserMapper userMapper;
    private final FamilyBindingMapper bindingMapper;
    private final ClazzMapper clazzMapper;
    private final ClassMemberMapper classMemberMapper;
    private final WrongQuestionMapper wrongMapper;
    private final NotificationMapper notificationMapper;
    private final ClassService classService;
    private final AnalysisService analysis;
    private final NotificationService notifications;
    private final Clock clock;

    public MessageService(ChatSessionMapper sessionMapper, SessionMemberMapper memberMapper, MessageMapper messageMapper,
                          UserMapper userMapper, FamilyBindingMapper bindingMapper, ClazzMapper clazzMapper,
                          ClassMemberMapper classMemberMapper, WrongQuestionMapper wrongMapper,
                          NotificationMapper notificationMapper, ClassService classService, AnalysisService analysis,
                          NotificationService notifications, Clock clock) {
        this.sessionMapper = sessionMapper;
        this.memberMapper = memberMapper;
        this.messageMapper = messageMapper;
        this.userMapper = userMapper;
        this.bindingMapper = bindingMapper;
        this.clazzMapper = clazzMapper;
        this.classMemberMapper = classMemberMapper;
        this.wrongMapper = wrongMapper;
        this.notificationMapper = notificationMapper;
        this.classService = classService;
        this.analysis = analysis;
        this.notifications = notifications;
        this.clock = clock;
    }

    // ------------------------------------------------------------------ 选人

    /** 教师端：本班每个学生与其已绑定的家长（没有家长的也列出，前端提示 E1） */
    public List<StudentParents> classParents(Long teacherId, Long clazzId) {
        classService.requireOwned(teacherId, clazzId);
        List<Long> studentIds = classService.approvedMembers(clazzId).stream().map(ClassMember::getStudentId).toList();
        if (studentIds.isEmpty()) {
            return List.of();
        }
        Map<Long, StudentInfo> students = classService.students(studentIds);
        Map<Long, List<FamilyBinding>> byStudent = bound(studentIds, null).stream()
                .collect(Collectors.groupingBy(FamilyBinding::getStudentId));
        Map<Long, User> parents = users(byStudent.values().stream().flatMap(List::stream).map(FamilyBinding::getParentId).toList());
        return studentIds.stream().map(sid -> {
            StudentInfo s = students.get(sid);
            List<ParentRef> refs = byStudent.getOrDefault(sid, List.of()).stream()
                    .filter(b -> parents.containsKey(b.getParentId()))
                    .map(b -> new ParentRef(b.getParentId(), parents.get(b.getParentId()).getNickname(), b.getRelation()))
                    .toList();
            return new StudentParents(sid, s == null ? null : s.displayName(), refs);
        }).toList();
    }

    /** 家长端：每个已绑定孩子所在班级的老师 */
    public List<TeacherRef> parentTeachers(Long parentId) {
        List<FamilyBinding> mine = bound(null, parentId);
        if (mine.isEmpty()) {
            return List.of();
        }
        List<Long> kids = mine.stream().map(FamilyBinding::getStudentId).toList();
        List<ClassMember> memberships = classMemberMapper.selectList(new LambdaQueryWrapper<ClassMember>()
                .in(ClassMember::getStudentId, kids)
                .eq(ClassMember::getJoinStatus, 1));
        if (memberships.isEmpty()) {
            return List.of();
        }
        Map<Long, Clazz> classes = clazzMapper.selectBatchIds(memberships.stream().map(ClassMember::getClazzId).distinct().toList())
                .stream().filter(c -> c.getDeletedAt() == null).collect(Collectors.toMap(Clazz::getId, Function.identity()));
        Map<Long, User> teachers = users(classes.values().stream().map(Clazz::getTeacherId).toList());
        Map<Long, StudentInfo> students = classService.students(kids);
        List<TeacherRef> out = new ArrayList<>();
        for (ClassMember m : memberships) {
            Clazz c = classes.get(m.getClazzId());
            User t = c == null ? null : teachers.get(c.getTeacherId());
            if (t == null || t.getDeletedAt() != null) {
                continue;
            }
            StudentInfo s = students.get(m.getStudentId());
            out.add(new TeacherRef(t.getId(), t.getNickname(), m.getStudentId(), s == null ? null : s.displayName(), c.getName()));
        }
        return out;
    }

    // ------------------------------------------------------------------ 发消息

    /** 教师给某个学生的某位家长发学习反馈（可附学情卡片）；返回会话 id */
    @Transactional
    public Long sendFeedback(Long teacherId, FeedbackRequest req) {
        boolean inMyClass = classMemberMapper.selectCount(new LambdaQueryWrapper<ClassMember>()
                .eq(ClassMember::getStudentId, req.studentId())
                .eq(ClassMember::getJoinStatus, 1)
                .inSql(ClassMember::getClazzId, "SELECT id FROM clazz WHERE teacher_id = " + teacherId + " AND deleted_at IS NULL")) > 0;
        if (!inMyClass) {
            throw BizException.forbidden(); // 只能给本班学生的家长发（业务规则）
        }
        List<FamilyBinding> parents = bound(List.of(req.studentId()), null);
        if (parents.isEmpty()) {
            throw BizException.conflict("NO_PARENT", "该生暂无绑定家长", null);
        }
        if (parents.stream().noneMatch(b -> b.getParentId().equals(req.parentId()))) {
            throw BizException.conflict("PARENT_UNBOUND", "这位家长已不再绑定该学生，消息不会送达", null);
        }
        Long sessionId = findOrCreatePrivate(teacherId, req.parentId());
        deliver(sessionId, teacherId, req.parentId(), req.content(), req.withCard() ? req.studentId() : null);
        return sessionId;
    }

    /** 家长给孩子的任课老师发消息；返回会话 id */
    @Transactional
    public Long sendToTeacher(Long parentId, Long teacherId, String content) {
        if (!linked(teacherId, parentId)) {
            throw BizException.forbidden(); // 家长只能联系孩子的任课老师（UC-C-06）
        }
        Long sessionId = findOrCreatePrivate(teacherId, parentId);
        deliver(sessionId, parentId, teacherId, content, null);
        return sessionId;
    }

    /**
     * 家长就某个孩子给这个孩子的任课老师发消息（UC-P-06 向教师提建议），附该孩子的学情卡片；返回会话 id。
     * 老师不教这个孩子时 403（与不存在的老师一样）。调用方已校验家长绑定着该孩子。
     */
    @Transactional
    public Long sendAboutStudent(Long parentId, Long studentId, Long teacherId, String content) {
        boolean teaches = teacherId != null && classMemberMapper.selectCount(new LambdaQueryWrapper<ClassMember>()
                .eq(ClassMember::getStudentId, studentId)
                .eq(ClassMember::getJoinStatus, 1)
                .inSql(ClassMember::getClazzId, "SELECT id FROM clazz WHERE teacher_id = " + teacherId + " AND deleted_at IS NULL")) > 0;
        if (!teaches) {
            throw BizException.forbidden();
        }
        Long sessionId = findOrCreatePrivate(teacherId, parentId);
        deliver(sessionId, parentId, teacherId, content, studentId);
        return sessionId;
    }

    /** UC-T-11：老师给本班学生发私信；学生不在这位老师的班里与学生不存在一样 403。返回会话 id */
    @Transactional
    public Long sendToStudent(Long teacherId, Long studentId, String content) {
        if (!teaches(teacherId, studentId)) {
            throw BizException.forbidden();
        }
        Long sessionId = findOrCreatePrivate(teacherId, studentId);
        deliver(sessionId, teacherId, studentId, content, null, "TEXT");
        return sessionId;
    }

    /** UC-T-11（学生一侧，UC-C-06）：学生只能给自己所在班级的老师发私信，否则 403。返回会话 id */
    @Transactional
    public Long studentToTeacher(Long studentId, Long teacherId, String content) {
        if (!teaches(teacherId, studentId)) {
            throw BizException.forbidden();
        }
        Long sessionId = findOrCreatePrivate(teacherId, studentId);
        deliver(sessionId, studentId, teacherId, content, null, "TEXT");
        return sessionId;
    }

    /** 学生端选人：我所在（已通过、未删除）班级的老师，一个班一行 */
    public List<MyTeacher> studentTeachers(Long studentId) {
        List<ClassMember> memberships = classMemberMapper.selectList(new LambdaQueryWrapper<ClassMember>()
                .eq(ClassMember::getStudentId, studentId)
                .eq(ClassMember::getJoinStatus, 1));
        if (memberships.isEmpty()) {
            return List.of();
        }
        List<Clazz> classes = clazzMapper.selectBatchIds(memberships.stream().map(ClassMember::getClazzId).toList())
                .stream().filter(c -> c.getDeletedAt() == null).toList();
        Map<Long, User> teachers = users(classes.stream().map(Clazz::getTeacherId).toList());
        return classes.stream()
                .filter(c -> teachers.get(c.getTeacherId()) != null && teachers.get(c.getTeacherId()).getDeletedAt() == null)
                .map(c -> new MyTeacher(c.getTeacherId(), teachers.get(c.getTeacherId()).getNickname(), c.getId(), c.getName()))
                .toList();
    }

    /**
     * 在已有会话里回复。私聊：老师 ↔ 家长要求家长仍绑定着该老师班上的孩子（E4），老师 ↔ 学生要求学生仍在该老师班里；
     * 群聊：建群的老师可以发言，学生成员仍在群主班里时也可以（师生群）；家长在群里只读。
     */
    @Transactional
    public MessageView reply(Long userId, Long sessionId, String content) {
        // 与群成员变更和已读进度串行化，按消息 ID 顺序提交。
        ChatSession s = requireMember(sessionId, userId, true);
        Long receiver = "PRIVATE".equals(s.getType()) ? requirePrivatePeer(s, userId) : requireGroupSpeaker(s, userId);
        Message m = deliver(sessionId, userId, receiver, content, null, "TEXT");
        if ("GROUP".equals(s.getType())) {
            notifyGroup(s, userId);
        }
        return view(m, userId, Map.of(userId, userMapper.selectById(userId)), null, null);
    }

    /**
     * UC-P-10 确认收到：家长或学生对老师私聊消息的确认，覆盖此前老师发来的全部消息；
     * 没有待确认的消息时幂等返回上一条确认（created=false）。老师自己不能确认；群消息不需要确认（400）。
     */
    @Transactional
    public AckResult acknowledge(Long userId, Long sessionId) {
        ChatSession s = requireMember(sessionId, userId);
        if (!"PRIVATE".equals(s.getType())) {
            throw BizException.badRequest("群消息不需要确认");
        }
        User me = userMapper.selectById(userId);
        if ("TEACHER".equals(me.getRole())) {
            throw BizException.badRequest("只有家长或学生可以确认老师的消息");
        }
        Message lastAck = messageMapper.selectOne(new LambdaQueryWrapper<Message>()
                .eq(Message::getSessionId, sessionId)
                .eq(Message::getSenderId, userId)
                .eq(Message::getContentType, ACK)
                .orderByDesc(Message::getId)
                .last("LIMIT 1"));
        boolean pending = messageMapper.selectCount(new LambdaQueryWrapper<Message>()
                .eq(Message::getSessionId, sessionId)
                .ne(Message::getSenderId, userId)
                .gt(lastAck != null, Message::getId, lastAck == null ? null : lastAck.getId())) > 0;
        if (!pending) {
            if (lastAck == null) {
                throw BizException.conflict("NOTHING_TO_CONFIRM", "老师还没有发来消息", null);
            }
            return new AckResult(view(lastAck, userId, Map.of(userId, me), null, null), false);
        }
        Long receiver = requirePrivatePeer(s, userId);
        Message m = deliver(sessionId, userId, receiver, ACK_TEXT, null, ACK);
        return new AckResult(view(m, userId, Map.of(userId, me), null, null), true);
    }

    /** 私聊双方仍可以通讯时返回对方 id，否则 409（不投递） */
    private Long requirePrivatePeer(ChatSession s, Long userId) {
        Long receiver = otherMember(s.getId(), userId);
        User me = userMapper.selectById(userId);
        User peer = receiver == null ? null : userMapper.selectById(receiver);
        if (peer == null || peer.getDeletedAt() != null) {
            throw BizException.conflict("PEER_GONE", "对方账号已注销，消息不会送达", null);
        }
        boolean iAmTeacher = "TEACHER".equals(me.getRole());
        Long teacher = iAmTeacher ? userId : receiver;
        Long other = iAmTeacher ? receiver : userId;
        String otherRole = iAmTeacher ? peer.getRole() : me.getRole();
        if ("STUDENT".equals(otherRole)) {
            if (!teaches(teacher, other)) {
                throw BizException.conflict("NOT_IN_CLASS", "学生已不在这位老师的班里，消息不会送达", null);
            }
        } else if (!linked(teacher, other)) {
            throw BizException.conflict("PARENT_UNBOUND", "家长已不再绑定这位老师班上的孩子，消息不会送达", null);
        }
        return receiver;
    }

    /** 群聊发言权限；群消息没有单个接收者（返回 null） */
    private Long requireGroupSpeaker(ChatSession s, Long userId) {
        if (userId.equals(s.getOwnerId())) {
            return null;
        }
        User me = userMapper.selectById(userId);
        if ("STUDENT".equals(me.getRole())) {
            if (teaches(s.getOwnerId(), userId)) {
                return null;
            }
            throw BizException.conflict("NOT_IN_CLASS", "你已不在这位老师的班里，不能在群里发言", null);
        }
        throw BizException.conflict("READ_ONLY", "这个群只有创建的老师能发言", null);
    }

    /** 学生是否仍在这位老师（未删除）的某个班里（已通过） */
    boolean teaches(Long teacherId, Long studentId) {
        return teacherId != null && studentId != null && classMemberMapper.selectCount(new LambdaQueryWrapper<ClassMember>()
                .eq(ClassMember::getStudentId, studentId)
                .eq(ClassMember::getJoinStatus, 1)
                .inSql(ClassMember::getClazzId, "SELECT id FROM clazz WHERE teacher_id = " + teacherId + " AND deleted_at IS NULL")) > 0;
    }

    /** 供群聊管理返回会话行（GroupChatService） */
    ConversationView conversationOf(Long sessionId, Long userId) {
        return conversation(requireMember(sessionId, userId), userId);
    }

    /** 学生成员已离开群主的班级时，群对他不可见（列表不显示、拉消息 403） */
    private boolean groupVisible(ChatSession s, Long userId) {
        if ("PRIVATE".equals(s.getType()) || userId.equals(s.getOwnerId())) {
            return true;
        }
        User me = userMapper.selectById(userId);
        return !"STUDENT".equals(me.getRole()) || teaches(s.getOwnerId(), userId);
    }

    /** 班级通知：本班学生与其已绑定家长各收到一条消息中心通知；同一班 1 分钟内只能发一次 */
    @Transactional
    public NoticeResult classNotice(Long teacherId, Long clazzId, ClassNoticeRequest req) {
        Clazz c = classService.requireOwned(teacherId, clazzId);
        LocalDateTime now = LocalDateTime.now(clock);
        boolean recent = notificationMapper.selectCount(new LambdaQueryWrapper<Notification>()
                .eq(Notification::getSubType, "CLASS_NOTICE")
                .eq(Notification::getBizId, clazzId)
                .ge(Notification::getCreateTime, now.minusMinutes(1))) > 0;
        if (recent) {
            throw new BizException(HttpStatus.TOO_MANY_REQUESTS, "TOO_FREQUENT", "刚发过通知，请 1 分钟后再发");
        }
        List<Long> students = classService.approvedMembers(clazzId).stream().map(ClassMember::getStudentId).toList();
        Set<Long> parents = students.isEmpty() ? Set.of()
                : bound(students, null).stream().map(FamilyBinding::getParentId).collect(Collectors.toCollection(LinkedHashSet::new));
        String title = "【" + c.getName() + "】" + req.title().trim();
        for (Long id : students) {
            notifications.send(id, "SYSTEM", "CLASS_NOTICE", title, req.content().trim(), clazzId);
        }
        for (Long id : parents) {
            notifications.send(id, "SYSTEM", "CLASS_NOTICE", title, req.content().trim(), clazzId);
        }
        return new NoticeResult(parents.size(), students.size());
    }

    // ------------------------------------------------------------------ 查看

    public List<ConversationView> conversations(Long userId) {
        List<Long> ids = memberMapper.selectList(new LambdaQueryWrapper<SessionMember>().eq(SessionMember::getUserId, userId))
                .stream().map(SessionMember::getSessionId).toList();
        if (ids.isEmpty()) {
            return List.of();
        }
        List<ChatSession> sessions = sessionMapper.selectBatchIds(ids);
        return sessions.stream()
                .filter(s -> groupVisible(s, userId))
                .map(s -> conversation(s, userId))
                .sorted(Comparator.comparing(ConversationView::lastMsgAt, Comparator.nullsLast(Comparator.reverseOrder())))
                .toList();
    }

    public long unreadCount(Long userId) {
        List<Long> ids = memberMapper.selectList(new LambdaQueryWrapper<SessionMember>().eq(SessionMember::getUserId, userId))
                .stream().map(SessionMember::getSessionId).toList();
        if (ids.isEmpty()) {
            return 0;
        }
        List<ChatSession> sessions = sessionMapper.selectBatchIds(ids);
        List<Long> privateIds = sessions.stream()
                .filter(s -> "PRIVATE".equals(s.getType())).map(ChatSession::getId).toList();
        long privateUnread = privateIds.isEmpty() ? 0 : messageMapper.selectCount(new LambdaQueryWrapper<Message>()
                .in(Message::getSessionId, privateIds)
                .ne(Message::getSenderId, userId)
                .eq(Message::getReadFlag, 0));
        List<Long> groupIds = sessions.stream().filter(s -> "GROUP".equals(s.getType()) && groupVisible(s, userId))
                .map(ChatSession::getId).toList();
        return privateUnread + (groupIds.isEmpty() ? 0 : messageMapper.countGroupUnread(userId, groupIds));
    }

    /** 拉一页消息（时间正序），并把对方发来的标为已读 */
    @Transactional
    public MessagePage messages(Long userId, Long sessionId, Long before) {
        ChatSession s = requireMember(sessionId, userId, before == null);
        if (!groupVisible(s, userId)) {
            throw BizException.forbidden();
        }
        List<Message> rows = messageMapper.selectList(new LambdaQueryWrapper<Message>()
                .eq(Message::getSessionId, sessionId)
                .lt(before != null, Message::getId, before)
                .orderByDesc(Message::getId)
                .last("LIMIT " + (PAGE + 1)));
        boolean hasMore = rows.size() > PAGE;
        List<Message> page = new ArrayList<>(rows.subList(0, Math.min(PAGE, rows.size())));
        page.sort(Comparator.comparing(Message::getId));
        if ("PRIVATE".equals(s.getType())) {
            messageMapper.update(null, new LambdaUpdateWrapper<Message>()
                    .eq(Message::getSessionId, sessionId)
                    .ne(Message::getSenderId, userId)
                    .eq(Message::getReadFlag, 0)
                    .set(Message::getReadFlag, 1));
        } else if ("GROUP".equals(s.getType()) && before == null && !page.isEmpty()) {
            Long newest = page.get(page.size() - 1).getId();
            memberMapper.update(null, new LambdaUpdateWrapper<SessionMember>()
                    .eq(SessionMember::getSessionId, sessionId).eq(SessionMember::getUserId, userId)
                    .lt(SessionMember::getLastReadMessageId, newest)
                    .set(SessionMember::getLastReadMessageId, newest));
            clearGroupAlert(sessionId, userId);
        }
        Map<Long, User> senders = users(page.stream().map(Message::getSenderId).toList());
        // 最近一条"确认收到"：它之前、由另一方（老师）发的消息都算已确认（UC-P-10）
        Message lastAck = "PRIVATE".equals(s.getType()) ? messageMapper.selectOne(new LambdaQueryWrapper<Message>()
                .eq(Message::getSessionId, sessionId)
                .eq(Message::getContentType, ACK)
                .orderByDesc(Message::getId)
                .last("LIMIT 1")) : null;
        Long ackId = lastAck == null ? null : lastAck.getId();
        Long ackBy = lastAck == null ? null : lastAck.getSenderId();
        Map<Long, StudentCard> cards = new HashMap<>();
        List<MessageView> views = page.stream().map(m -> {
            MessageView v = view(m, userId, senders, ackId, ackBy);
            if ("CARD".equals(m.getContentType()) && m.getRefStudentId() != null) {
                StudentCard card = cards.computeIfAbsent(m.getRefStudentId(), sid -> card(userId, sid));
                v = new MessageView(v.id(), v.senderId(), v.senderName(), v.mine(), v.content(), v.contentType(), card,
                        v.read(), v.sendTime(), v.confirmed());
            }
            return v;
        }).toList();
        return new MessagePage(conversation(s, userId), views, hasMore);
    }

    // ------------------------------------------------------------------ 内部

    private Message deliver(Long sessionId, Long senderId, Long receiverId, String content, Long refStudentId) {
        return deliver(sessionId, senderId, receiverId, content, refStudentId, refStudentId == null ? "TEXT" : "CARD");
    }

    private Message deliver(Long sessionId, Long senderId, Long receiverId, String content, Long refStudentId,
                            String contentType) {
        String text = content == null ? "" : content.trim();
        if (text.isEmpty()) {
            throw BizException.badRequest("消息不能为空");
        }
        if (text.length() > 500) {
            throw BizException.badRequest("消息不能超过 500 字");
        }
        User sender = userMapper.selectById(senderId);
        if ("STUDENT".equals(sender.getRole()) && QaService.sensitive(text)) {
            throw new BizException(HttpStatus.BAD_REQUEST, "SENSITIVE_CONTENT", "消息里有不合适的内容，请修改后再发");
        }
        LocalDateTime now = LocalDateTime.now(clock);
        long recent = messageMapper.selectCount(new LambdaQueryWrapper<Message>()
                .eq(Message::getSenderId, senderId)
                .ge(Message::getSendTime, now.minusMinutes(1)));
        if (recent >= RATE_PER_MINUTE) {
            throw new BizException(HttpStatus.TOO_MANY_REQUESTS, "TOO_FREQUENT", "发送太频繁，请稍后再发");
        }
        boolean peerHadUnread = receiverId != null && messageMapper.selectCount(new LambdaQueryWrapper<Message>()
                .eq(Message::getSessionId, sessionId)
                .eq(Message::getSenderId, senderId)
                .eq(Message::getReadFlag, 0)) > 0;
        Message m = new Message();
        m.setSessionId(sessionId);
        m.setSenderId(senderId);
        m.setContent(text);
        m.setContentType(contentType);
        m.setRefStudentId(refStudentId);
        m.setAuditStatus(1);
        m.setReadFlag(0);
        m.setSendTime(now);
        messageMapper.insert(m);
        sessionMapper.update(null, new LambdaUpdateWrapper<ChatSession>()
                .eq(ChatSession::getId, sessionId)
                .set(ChatSession::getLastMsgAt, now));
        if (ACK.equals(contentType)) {
            String who = sender.getNickname() == null ? ("STUDENT".equals(sender.getRole()) ? "学生" : "家长") : sender.getNickname();
            notifications.send(receiverId, "FEEDBACK", "ACK", who + " 已确认收到你的消息", ACK_TEXT, sessionId);
        } else if (receiverId != null && !peerHadUnread) {
            boolean fromTeacher = "TEACHER".equals(sender.getRole());
            String who = sender.getNickname() == null ? (fromTeacher ? "老师" : "STUDENT".equals(sender.getRole()) ? "学生" : "家长")
                    : sender.getNickname();
            notifications.send(receiverId, "FEEDBACK", fromTeacher ? "TEACHER_MESSAGE" : "PARENT_MESSAGE",
                    who + (fromTeacher ? " 老师发来消息" : " 发来消息"), Texts.truncate(text, 60), sessionId);
        }
        return m;
    }

    private void notifyGroup(ChatSession group, Long senderId) {
        List<SessionMember> members = memberMapper.selectList(new LambdaQueryWrapper<SessionMember>()
                .eq(SessionMember::getSessionId, group.getId()).ne(SessionMember::getUserId, senderId));
        if (members.isEmpty()) return;

        Set<Long> alerted = notificationMapper.selectList(new LambdaQueryWrapper<Notification>()
                        .select(Notification::getReceiverId)
                        .eq(Notification::getType, "FEEDBACK").eq(Notification::getSubType, GROUP_MESSAGE)
                        .eq(Notification::getBizId, group.getId()).eq(Notification::getReadFlag, 0))
                .stream().map(Notification::getReceiverId).collect(Collectors.toSet());
        for (SessionMember member : members) {
            Long recipient = member.getUserId();
            if (!alerted.contains(recipient) && groupVisible(group, recipient)) {
                notifications.send(recipient, "FEEDBACK", GROUP_MESSAGE, "群聊有新消息", "打开会话查看群消息。", group.getId());
            }
        }
    }

    void clearGroupAlert(Long sessionId, Long userId) {
        notificationMapper.update(null, new LambdaUpdateWrapper<Notification>()
                .eq(Notification::getReceiverId, userId).eq(Notification::getBizId, sessionId)
                .eq(Notification::getType, "FEEDBACK").eq(Notification::getSubType, GROUP_MESSAGE)
                .eq(Notification::getReadFlag, 0).set(Notification::getReadFlag, 1));
    }

    /** 教师与家长之间已有的私聊会话；没有就建一个 */
    private Long findOrCreatePrivate(Long teacherId, Long parentId) {
        List<Long> mine = memberMapper.selectList(new LambdaQueryWrapper<SessionMember>().eq(SessionMember::getUserId, teacherId))
                .stream().map(SessionMember::getSessionId).toList();
        if (!mine.isEmpty()) {
            List<Long> shared = memberMapper.selectList(new LambdaQueryWrapper<SessionMember>()
                            .eq(SessionMember::getUserId, parentId)
                            .in(SessionMember::getSessionId, mine)).stream()
                    .map(SessionMember::getSessionId).toList();
            if (!shared.isEmpty()) {
                List<ChatSession> privates = sessionMapper.selectList(new LambdaQueryWrapper<ChatSession>()
                        .in(ChatSession::getId, shared)
                        .eq(ChatSession::getType, "PRIVATE")
                        .orderByAsc(ChatSession::getId));
                if (!privates.isEmpty()) {
                    return privates.get(0).getId();
                }
            }
        }
        LocalDateTime now = LocalDateTime.now(clock);
        ChatSession s = new ChatSession();
        s.setType("PRIVATE");
        s.setOwnerId(teacherId);
        s.setCreateTime(now);
        sessionMapper.insert(s);
        for (Long uid : List.of(teacherId, parentId)) {
            SessionMember m = new SessionMember();
            m.setSessionId(s.getId());
            m.setUserId(uid);
            m.setJoinTime(now);
            memberMapper.insert(m);
        }
        return s.getId();
    }

    /** 家长当前绑定着（BOUND）至少一个在该教师（未删除）班级里的孩子 */
    private boolean linked(Long teacherId, Long parentId) {
        List<Long> kids = bound(null, parentId).stream().map(FamilyBinding::getStudentId).toList();
        if (kids.isEmpty()) {
            return false;
        }
        return classMemberMapper.selectCount(new LambdaQueryWrapper<ClassMember>()
                .in(ClassMember::getStudentId, kids)
                .eq(ClassMember::getJoinStatus, 1)
                .inSql(ClassMember::getClazzId, "SELECT id FROM clazz WHERE teacher_id = " + teacherId + " AND deleted_at IS NULL")) > 0;
    }

    private List<FamilyBinding> bound(Collection<Long> studentIds, Long parentId) {
        return bindingMapper.selectList(new LambdaQueryWrapper<FamilyBinding>()
                .in(studentIds != null, FamilyBinding::getStudentId, studentIds)
                .eq(parentId != null, FamilyBinding::getParentId, parentId)
                .eq(FamilyBinding::getStatus, "BOUND"));
    }

    private ChatSession requireMember(Long sessionId, Long userId) {
        return requireMember(sessionId, userId, false);
    }

    private ChatSession requireMember(Long sessionId, Long userId, boolean lock) {
        ChatSession s = sessionId == null ? null : sessionMapper.selectOne(new LambdaQueryWrapper<ChatSession>()
                .eq(ChatSession::getId, sessionId).last(lock, "FOR UPDATE"));
        if (s == null || memberMapper.selectCount(new LambdaQueryWrapper<SessionMember>()
                .eq(SessionMember::getSessionId, sessionId)
                .eq(SessionMember::getUserId, userId)) == 0) {
            throw BizException.forbidden();
        }
        return s;
    }

    private Long otherMember(Long sessionId, Long userId) {
        return memberMapper.selectList(new LambdaQueryWrapper<SessionMember>()
                        .eq(SessionMember::getSessionId, sessionId)
                        .ne(SessionMember::getUserId, userId)).stream()
                .map(SessionMember::getUserId).findFirst().orElse(null);
    }

    private Message latestMessage(Long sessionId) {
        return messageMapper.selectOne(new LambdaQueryWrapper<Message>()
                .eq(Message::getSessionId, sessionId).orderByDesc(Message::getId).last("LIMIT 1"));
    }

    long latestMessageId(Long sessionId) {
        Message message = latestMessage(sessionId);
        return message == null ? 0 : message.getId();
    }

    private ConversationView conversation(ChatSession s, Long userId) {
        Message last = latestMessage(s.getId());
        String preview = last == null ? null
                : ACK.equals(last.getContentType()) ? "[已确认收到]"
                : ("CARD".equals(last.getContentType()) ? "[学情反馈] " : "") + Texts.truncate(last.getContent(), 40);
        if (!"PRIVATE".equals(s.getType())) {
            boolean canSend = userId.equals(s.getOwnerId())
                    || ("STUDENT".equals(userMapper.selectById(userId).getRole()) && teaches(s.getOwnerId(), userId));
            long unread = "GROUP".equals(s.getType()) ? messageMapper.countGroupUnread(userId, List.of(s.getId())) : 0;
            return new ConversationView(s.getId(), s.getType(), s.getTitle(), null, null, preview, s.getLastMsgAt(), unread,
                    canSend);
        }
        Long peerId = otherMember(s.getId(), userId);
        User peer = peerId == null ? null : userMapper.selectById(peerId);
        long unread = messageMapper.selectCount(new LambdaQueryWrapper<Message>()
                .eq(Message::getSessionId, s.getId())
                .ne(Message::getSenderId, userId)
                .eq(Message::getReadFlag, 0));
        return new ConversationView(s.getId(), s.getType(), title(peer, userId), peerId, peer == null ? null : peer.getRole(),
                preview, s.getLastMsgAt(), unread, peer != null && peer.getDeletedAt() == null);
    }

    /** 教师看到"某某（孩子名的家长）"，家长看到"某某 老师" */
    private String title(User peer, Long viewerId) {
        if (peer == null) {
            return "（已注销）";
        }
        String name = peer.getNickname() == null ? "未设置昵称" : peer.getNickname();
        if (peer.getDeletedAt() != null) {
            return name + "（已注销）";
        }
        if ("TEACHER".equals(peer.getRole())) {
            return name + " 老师";
        }
        if ("STUDENT".equals(peer.getRole())) {
            StudentInfo info = classService.students(List.of(peer.getId())).get(peer.getId());
            return (info == null || info.displayName() == null ? name : info.displayName()) + "（学生）";
        }
        List<Long> kids = bound(null, peer.getId()).stream().map(FamilyBinding::getStudentId).toList();
        List<Long> mineKids = kids.isEmpty() ? List.of() : classMemberMapper.selectList(new LambdaQueryWrapper<ClassMember>()
                        .in(ClassMember::getStudentId, kids)
                        .eq(ClassMember::getJoinStatus, 1)
                        .inSql(ClassMember::getClazzId, "SELECT id FROM clazz WHERE teacher_id = " + viewerId + " AND deleted_at IS NULL"))
                .stream().map(ClassMember::getStudentId).distinct().toList();
        if (mineKids.isEmpty()) {
            return name;
        }
        String names = classService.students(mineKids).values().stream().map(StudentInfo::displayName)
                .filter(Objects::nonNull).collect(Collectors.joining("、"));
        return names.isEmpty() ? name : name + "（" + names + "的家长）";
    }

    /** 学情卡片：近 7 天新错题数 + 弱项 TOP 3；查看者已无权看这个学生时返回 null */
    private StudentCard card(Long viewerId, Long studentId) {
        User viewer = userMapper.selectById(viewerId);
        boolean allowed = switch (viewer.getRole()) {
            case "PARENT" -> !bound(List.of(studentId), viewerId).isEmpty();
            case "TEACHER" -> classMemberMapper.selectCount(new LambdaQueryWrapper<ClassMember>()
                    .eq(ClassMember::getStudentId, studentId)
                    .eq(ClassMember::getJoinStatus, 1)
                    .inSql(ClassMember::getClazzId, "SELECT id FROM clazz WHERE teacher_id = " + viewerId + " AND deleted_at IS NULL")) > 0;
            default -> false;
        };
        if (!allowed) {
            return null;
        }
        StudentInfo s = classService.students(List.of(studentId)).get(studentId);
        WeaknessReport r = analysis.analyze(studentId, AnalysisService.Period.ALL, 3);
        int recent = Math.toIntExact(wrongMapper.selectCount(new LambdaQueryWrapper<WrongQuestion>()
                .eq(WrongQuestion::getStudentId, studentId)
                .eq(WrongQuestion::getRecognizeStatus, 1)
                .isNull(WrongQuestion::getDeletedAt)
                .ge(WrongQuestion::getFirstAt, LocalDateTime.now(clock).minusDays(7))));
        return new StudentCard(studentId, s == null ? null : s.displayName(), recent,
                r.weakPoints().stream().map(k -> new CardPoint(k.kpName(), k.errorCount(), k.mastery())).toList());
    }

    /** ackId / ackBy：会话里最近一条"确认收到"及其发送者；在它之前、由另一方发的消息算已确认 */
    private MessageView view(Message m, Long viewerId, Map<Long, User> senders, Long ackId, Long ackBy) {
        User u = senders.get(m.getSenderId());
        boolean confirmed = ackId != null && !ACK.equals(m.getContentType()) && m.getId() < ackId
                && !m.getSenderId().equals(ackBy);
        return new MessageView(m.getId(), m.getSenderId(), u == null ? null : u.getNickname(), m.getSenderId().equals(viewerId),
                m.getContent(), m.getContentType(), null, m.getReadFlag() != null && m.getReadFlag() == 1, m.getSendTime(),
                confirmed);
    }

    private Map<Long, User> users(Collection<Long> ids) {
        List<Long> distinct = ids.stream().filter(Objects::nonNull).distinct().toList();
        if (distinct.isEmpty()) {
            return Map.of();
        }
        Map<Long, User> out = new LinkedHashMap<>();
        userMapper.selectBatchIds(distinct).forEach(u -> out.put(u.getId(), u));
        return out;
    }
}
