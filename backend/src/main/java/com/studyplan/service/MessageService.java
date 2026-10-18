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
import com.studyplan.dto.MessageDtos.CardPoint;
import com.studyplan.dto.MessageDtos.ClassNoticeRequest;
import com.studyplan.dto.MessageDtos.ConversationView;
import com.studyplan.dto.MessageDtos.FeedbackRequest;
import com.studyplan.dto.MessageDtos.MessagePage;
import com.studyplan.dto.MessageDtos.MessageView;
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
 * </ul>
 * 所有消息都保留（管理员审查为 P2）；不是会话成员的与不存在的会话一样返回 403（S6）。
 */
@Service
public class MessageService {

    static final int RATE_PER_MINUTE = 10;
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

    /** 在已有会话里回复：私聊双方都要仍满足"家长绑定着该老师班上的孩子"，否则不投递（E4）；群聊只有创建者能发 */
    @Transactional
    public MessageView reply(Long userId, Long sessionId, String content) {
        ChatSession s = requireMember(sessionId, userId);
        Long receiver = null;
        if ("PRIVATE".equals(s.getType())) {
            receiver = otherMember(sessionId, userId);
            User me = userMapper.selectById(userId);
            User peer = receiver == null ? null : userMapper.selectById(receiver);
            if (peer == null || peer.getDeletedAt() != null) {
                throw BizException.conflict("PEER_GONE", "对方账号已注销，消息不会送达", null);
            }
            Long teacher = "TEACHER".equals(me.getRole()) ? userId : receiver;
            Long parent = "TEACHER".equals(me.getRole()) ? receiver : userId;
            if (!linked(teacher, parent)) {
                throw BizException.conflict("PARENT_UNBOUND", "家长已不再绑定这位老师班上的孩子，消息不会送达", null);
            }
        } else if (!userId.equals(s.getOwnerId())) {
            throw BizException.conflict("READ_ONLY", "这个群只有创建的老师能发言", null);
        }
        Message m = deliver(sessionId, userId, receiver, content, null);
        return view(m, userId, Map.of(userId, userMapper.selectById(userId)));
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
        List<Long> privateIds = sessionMapper.selectBatchIds(ids).stream()
                .filter(s -> "PRIVATE".equals(s.getType())).map(ChatSession::getId).toList();
        return privateIds.isEmpty() ? 0 : messageMapper.selectCount(new LambdaQueryWrapper<Message>()
                .in(Message::getSessionId, privateIds)
                .ne(Message::getSenderId, userId)
                .eq(Message::getReadFlag, 0));
    }

    /** 拉一页消息（时间正序），并把对方发来的标为已读 */
    @Transactional
    public MessagePage messages(Long userId, Long sessionId, Long before) {
        ChatSession s = requireMember(sessionId, userId);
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
        }
        Map<Long, User> senders = users(page.stream().map(Message::getSenderId).toList());
        Map<Long, StudentCard> cards = new HashMap<>();
        List<MessageView> views = page.stream().map(m -> {
            MessageView v = view(m, userId, senders);
            if ("CARD".equals(m.getContentType()) && m.getRefStudentId() != null) {
                StudentCard card = cards.computeIfAbsent(m.getRefStudentId(), sid -> card(userId, sid));
                v = new MessageView(v.id(), v.senderId(), v.senderName(), v.mine(), v.content(), v.contentType(), card,
                        v.read(), v.sendTime());
            }
            return v;
        }).toList();
        return new MessagePage(conversation(s, userId), views, hasMore);
    }

    // ------------------------------------------------------------------ 内部

    private Message deliver(Long sessionId, Long senderId, Long receiverId, String content, Long refStudentId) {
        String text = content == null ? "" : content.trim();
        if (text.isEmpty()) {
            throw BizException.badRequest("消息不能为空");
        }
        if (text.length() > 500) {
            throw BizException.badRequest("消息不能超过 500 字");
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
        m.setContentType(refStudentId == null ? "TEXT" : "CARD");
        m.setRefStudentId(refStudentId);
        m.setAuditStatus(1);
        m.setReadFlag(0);
        m.setSendTime(now);
        messageMapper.insert(m);
        sessionMapper.update(null, new LambdaUpdateWrapper<ChatSession>()
                .eq(ChatSession::getId, sessionId)
                .set(ChatSession::getLastMsgAt, now));
        if (receiverId != null && !peerHadUnread) {
            User sender = userMapper.selectById(senderId);
            boolean fromTeacher = "TEACHER".equals(sender.getRole());
            String who = sender.getNickname() == null ? (fromTeacher ? "老师" : "家长") : sender.getNickname();
            notifications.send(receiverId, "FEEDBACK", fromTeacher ? "TEACHER_MESSAGE" : "PARENT_MESSAGE",
                    who + (fromTeacher ? " 老师发来消息" : " 发来消息"), Texts.truncate(text, 60), sessionId);
        }
        return m;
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
        ChatSession s = sessionId == null ? null : sessionMapper.selectById(sessionId);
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

    private ConversationView conversation(ChatSession s, Long userId) {
        Message last = messageMapper.selectOne(new LambdaQueryWrapper<Message>()
                .eq(Message::getSessionId, s.getId())
                .orderByDesc(Message::getId)
                .last("LIMIT 1"));
        String preview = last == null ? null
                : ("CARD".equals(last.getContentType()) ? "[学情反馈] " : "") + Texts.truncate(last.getContent(), 40);
        if (!"PRIVATE".equals(s.getType())) {
            return new ConversationView(s.getId(), s.getType(), s.getTitle(), null, null, preview, s.getLastMsgAt(), 0,
                    userId.equals(s.getOwnerId()));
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

    private MessageView view(Message m, Long viewerId, Map<Long, User> senders) {
        User u = senders.get(m.getSenderId());
        return new MessageView(m.getId(), m.getSenderId(), u == null ? null : u.getNickname(), m.getSenderId().equals(viewerId),
                m.getContent(), m.getContentType(), null, m.getReadFlag() != null && m.getReadFlag() == 1, m.getSendTime());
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
