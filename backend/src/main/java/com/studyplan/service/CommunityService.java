package com.studyplan.service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.studyplan.common.BizException;
import com.studyplan.common.PageResult;
import com.studyplan.dto.CommunityDtos.Community;
import com.studyplan.dto.CommunityDtos.Post;
import com.studyplan.entity.ChatSession;
import com.studyplan.entity.ClassMember;
import com.studyplan.entity.Clazz;
import com.studyplan.entity.Message;
import com.studyplan.entity.SessionMember;
import com.studyplan.entity.User;
import com.studyplan.mapper.ChatSessionMapper;
import com.studyplan.mapper.ClassMemberMapper;
import com.studyplan.mapper.ClazzMapper;
import com.studyplan.mapper.MessageMapper;
import com.studyplan.mapper.SessionMemberMapper;
import com.studyplan.mapper.UserMapper;

/**
 * UC-C-06 班级社区。
 * <p>数据模型（不新增表）：一个班对应一条 {@code session}(type=COMMUNITY, clazz_id=班级)，
 * 帖子就是这条会话里的 {@code message}，按时间倒序展示。
 * <p>权限：学生只看本班社区、只能删自己的帖子；教师只能进自己的班，可删本班任意帖子；
 * 家长不开放（UC-C-06 规约里家长只与任课教师沟通）。
 * <p>内容审核：学生发帖先过敏感词，命中直接 400；管理员在后台把某条帖子的
 * {@code audit_status} 置 0 后，学生端不再显示，教师端仍可见并标记为已拦截。
 */
@Service
public class CommunityService {

    /** 会话类型 */
    private static final String COMMUNITY = "COMMUNITY";
    /** 每人每分钟最多发几条，防刷屏 */
    private static final int RATE_PER_MINUTE = 10;

    private final ChatSessionMapper sessionMapper;
    private final SessionMemberMapper memberMapper;
    private final MessageMapper messageMapper;
    private final ClazzMapper clazzMapper;
    private final ClassMemberMapper classMemberMapper;
    private final UserMapper userMapper;
    private final Clock clock;

    public CommunityService(ChatSessionMapper sessionMapper, SessionMemberMapper memberMapper,
                            MessageMapper messageMapper, ClazzMapper clazzMapper,
                            ClassMemberMapper classMemberMapper, UserMapper userMapper, Clock clock) {
        this.sessionMapper = sessionMapper;
        this.memberMapper = memberMapper;
        this.messageMapper = messageMapper;
        this.clazzMapper = clazzMapper;
        this.classMemberMapper = classMemberMapper;
        this.userMapper = userMapper;
        this.clock = clock;
    }

    // ------------------------------------------------------------------ 学生端

    /** 学生所在班级的社区；还没有班级时 404 */
    public Community studentCommunity(Long studentId) {
        return studentCommunity(studentId, null);
    }

    public Community studentCommunity(Long studentId, Long clazzId) {
        Clazz c = clazzOfStudent(studentId, clazzId);
        ChatSession s = ensureSession(c);
        User teacher = userMapper.selectById(c.getTeacherId());
        return new Community(c.getId(), c.getName(), teacher == null ? null : teacher.getNickname(),
                countPosts(s.getId()), false);
    }

    public PageResult<Post> studentPosts(Long studentId, long page, long size) {
        return studentPosts(studentId, null, page, size);
    }

    public PageResult<Post> studentPosts(Long studentId, Long clazzId, long page, long size) {
        Clazz c = clazzOfStudent(studentId, clazzId);
        return posts(ensureSession(c).getId(), studentId, false, page, size);
    }

    public Post studentPost(Long studentId, String content) {
        return studentPost(studentId, null, content);
    }

    public Post studentPost(Long studentId, Long clazzId, String content) {
        Clazz c = clazzOfStudent(studentId, clazzId);
        return create(ensureSession(c).getId(), studentId, content);
    }

    public void studentDelete(Long studentId, Long postId) {
        studentDelete(studentId, null, postId);
    }

    public void studentDelete(Long studentId, Long clazzId, Long postId) {
        Clazz c = clazzOfStudent(studentId, clazzId);
        remove(ensureSession(c).getId(), studentId, false, postId);
    }

    // ------------------------------------------------------------------ 教师端

    public Community teacherCommunity(Long teacherId, Long clazzId) {
        Clazz c = ownClazz(teacherId, clazzId);
        ChatSession s = ensureSession(c);
        User teacher = userMapper.selectById(c.getTeacherId());
        return new Community(c.getId(), c.getName(), teacher == null ? null : teacher.getNickname(),
                countPosts(s.getId()), true);
    }

    public PageResult<Post> teacherPosts(Long teacherId, Long clazzId, long page, long size) {
        Clazz c = ownClazz(teacherId, clazzId);
        return posts(ensureSession(c).getId(), teacherId, true, page, size);
    }

    public Post teacherPost(Long teacherId, Long clazzId, String content) {
        Clazz c = ownClazz(teacherId, clazzId);
        return create(ensureSession(c).getId(), teacherId, content);
    }

    public void teacherDelete(Long teacherId, Long clazzId, Long postId) {
        Clazz c = ownClazz(teacherId, clazzId);
        remove(ensureSession(c).getId(), teacherId, true, postId);
    }

    // ------------------------------------------------------------------ 内部

    /** 帖子分页。教师可见全部（被拦截的带 blocked 标记），学生只看得到正常内容 */
    private PageResult<Post> posts(Long sessionId, Long viewerId, boolean teacherView, long page, long size) {
        long p = page < 1 ? 1 : page;
        long s = size < 1 ? 20 : Math.min(size, 50);
        LambdaQueryWrapper<Message> q = new LambdaQueryWrapper<Message>()
                .eq(Message::getSessionId, sessionId);
        if (!teacherView) {
            q.eq(Message::getAuditStatus, 1);
        }
        q.orderByDesc(Message::getSendTime).orderByDesc(Message::getId);
        Page<Message> pg = messageMapper.selectPage(new Page<>(p, s), q);
        List<Message> rows = pg.getRecords();
        Map<Long, User> users = usersOf(rows);
        List<Post> out = rows.stream()
                .map(m -> toPost(m, users.get(m.getSenderId()), viewerId))
                .toList();
        return new PageResult<>(out, pg.getTotal(), p, s);
    }

    @Transactional
    protected Post create(Long sessionId, Long senderId, String content) {
        String text = content == null ? "" : content.trim();
        if (text.isEmpty()) {
            throw BizException.badRequest("内容不能为空");
        }
        if (text.length() > 500) {
            throw BizException.badRequest("内容不能超过 500 字");
        }
        LocalDateTime now = LocalDateTime.now(clock);
        long recent = messageMapper.selectCount(new LambdaQueryWrapper<Message>()
                .eq(Message::getSessionId, sessionId)
                .eq(Message::getSenderId, senderId)
                .ge(Message::getSendTime, now.minusMinutes(1)));
        if (recent >= RATE_PER_MINUTE) {
            throw new BizException(HttpStatus.TOO_MANY_REQUESTS, "TOO_FREQUENT", "发得太频繁了，歇一会儿再发");
        }
        if (QaService.sensitive(text)) {
            throw new BizException(HttpStatus.BAD_REQUEST, "SENSITIVE_CONTENT", "内容里有不合适的内容，请修改后再发");
        }
        Message m = new Message();
        m.setSessionId(sessionId);
        m.setSenderId(senderId);
        m.setContent(text);
        m.setContentType("TEXT");
        m.setAuditStatus(1);
        m.setReadFlag(1);
        m.setSendTime(now);
        messageMapper.insert(m);
        sessionMapper.update(null, new LambdaUpdateWrapper<ChatSession>()
                .eq(ChatSession::getId, sessionId)
                .set(ChatSession::getLastMsgAt, now));
        return toPost(m, userMapper.selectById(senderId), senderId);
    }

    /** 删帖：作者本人，或本班班主任 */
    @Transactional
    protected void remove(Long sessionId, Long userId, boolean teacherView, Long postId) {
        Message m = messageMapper.selectById(postId);
        if (m == null || !sessionId.equals(m.getSessionId())) {
            throw new BizException(HttpStatus.NOT_FOUND, "NOT_FOUND", "帖子不存在");
        }
        boolean author = userId.equals(m.getSenderId());
        boolean owner = false;
        if (teacherView) {
            ChatSession s = sessionMapper.selectById(sessionId);
            owner = s != null && userId.equals(s.getOwnerId());
        }
        if (!author && !owner) {
            throw BizException.forbidden();
        }
        messageMapper.deleteById(postId);
    }

    /** 懒创建班级社区：第一次有人进来时建会话，并把班主任与已通过的学生写入成员表 */
    private ChatSession ensureSession(Clazz c) {
        ChatSession s = sessionMapper.selectOne(new LambdaQueryWrapper<ChatSession>()
                .eq(ChatSession::getType, COMMUNITY)
                .eq(ChatSession::getClazzId, c.getId()));
        if (s != null) {
            return s;
        }
        LocalDateTime now = LocalDateTime.now(clock);
        ChatSession fresh = new ChatSession();
        fresh.setType(COMMUNITY);
        fresh.setClazzId(c.getId());
        fresh.setTitle(c.getName() + " · 社区");
        fresh.setOwnerId(c.getTeacherId());
        fresh.setCreateTime(now);
        try {
            sessionMapper.insert(fresh);
        } catch (DuplicateKeyException e) {
            // 并发时另一个请求先建好了，直接用它的
            ChatSession again = sessionMapper.selectOne(new LambdaQueryWrapper<ChatSession>()
                    .eq(ChatSession::getType, COMMUNITY)
                    .eq(ChatSession::getClazzId, c.getId()));
            if (again == null) {
                throw e;
            }
            return again;
        }
        LinkedHashSet<Long> people = new LinkedHashSet<>();
        people.add(c.getTeacherId());
        classMemberMapper.selectList(new LambdaQueryWrapper<ClassMember>()
                        .eq(ClassMember::getClazzId, c.getId())
                        .eq(ClassMember::getJoinStatus, 1))
                .forEach(m -> people.add(m.getStudentId()));
        for (Long uid : people) {
            SessionMember sm = new SessionMember();
            sm.setSessionId(fresh.getId());
            sm.setUserId(uid);
            sm.setJoinTime(now);
            memberMapper.insert(sm);
        }
        return fresh;
    }

    private long countPosts(Long sessionId) {
        return messageMapper.selectCount(new LambdaQueryWrapper<Message>()
                .eq(Message::getSessionId, sessionId)
                .eq(Message::getAuditStatus, 1));
    }

    private Clazz clazzOfStudent(Long studentId, Long clazzId) {
        List<ClassMember> mine = classMemberMapper.selectList(new LambdaQueryWrapper<ClassMember>()
                .eq(ClassMember::getStudentId, studentId)
                .eq(clazzId != null, ClassMember::getClazzId, clazzId)
                .eq(ClassMember::getJoinStatus, 1)
                .orderByAsc(ClassMember::getId));
        for (ClassMember m : mine) {
            Clazz c = clazzMapper.selectById(m.getClazzId());
            if (c != null && c.getDeletedAt() == null && Integer.valueOf(1).equals(c.getStatus())) {
                return c;
            }
        }
        if (clazzId != null) throw BizException.forbidden();
        throw new BizException(HttpStatus.NOT_FOUND, "NOT_IN_CLASS", "你还没有加入任何班级，加入后才能进入班级社区");
    }

    private Clazz ownClazz(Long teacherId, Long clazzId) {
        Clazz c = clazzMapper.selectById(clazzId);
        if (c == null || c.getDeletedAt() != null) {
            throw new BizException(HttpStatus.NOT_FOUND, "NOT_FOUND", "班级不存在");
        }
        if (!teacherId.equals(c.getTeacherId())) {
            throw BizException.forbidden();
        }
        return c;
    }

    private Map<Long, User> usersOf(List<Message> rows) {
        List<Long> ids = new ArrayList<>(new LinkedHashSet<>(rows.stream().map(Message::getSenderId).toList()));
        if (ids.isEmpty()) {
            return Map.of();
        }
        return userMapper.selectBatchIds(ids).stream()
                .collect(Collectors.toMap(User::getId, Function.identity()));
    }

    private Post toPost(Message m, User sender, Long viewerId) {
        String name = sender == null ? null : sender.getNickname();
        if (name == null || name.isBlank()) {
            String role = sender == null ? "" : sender.getRole();
            name = "TEACHER".equals(role) ? "老师" : "STUDENT".equals(role) ? "同学" : "用户";
        }
        return new Post(m.getId(), m.getSenderId(), name,
                sender == null ? null : sender.getRole(),
                m.getContent(), m.getSendTime(),
                viewerId != null && viewerId.equals(m.getSenderId()),
                m.getAuditStatus() != null && m.getAuditStatus() == 0);
    }
}
