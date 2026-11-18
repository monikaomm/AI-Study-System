package com.studyplan.service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.studyplan.common.BizException;
import com.studyplan.dto.MessageDtos.ConversationView;
import com.studyplan.dto.MessageDtos.GroupCreateRequest;
import com.studyplan.dto.MessageDtos.GroupMember;
import com.studyplan.entity.ChatSession;
import com.studyplan.entity.ClassMember;
import com.studyplan.entity.Clazz;
import com.studyplan.entity.SessionMember;
import com.studyplan.entity.User;
import com.studyplan.mapper.ChatSessionMapper;
import com.studyplan.mapper.SessionMemberMapper;
import com.studyplan.mapper.UserMapper;
import com.studyplan.service.ClassService.StudentInfo;

/**
 * UC-T-11 通讯 · 群聊：老师建"师生群"（type=GROUP，群主 = 老师，成员 = 本班学生），管理成员。
 * 群里发消息、看消息走会话接口（{@link MessageService}）：学生成员仍在群主班里时可以发言和查看，离开班级后自动失去权限，
 * 不需要同步删成员。每位成员独立计未读，同一群的未读通知会合并。
 * 群不绑定某个班级（session 表没有班级字段）：建群时从一个班里选人，之后可以再拉群主其他班的学生。
 */
@Service
public class GroupChatService {

    static final int MAX_TITLE = 30;

    private final ChatSessionMapper sessionMapper;
    private final SessionMemberMapper memberMapper;
    private final UserMapper userMapper;
    private final ClassService classService;
    private final MessageService messages;
    private final Clock clock;

    public GroupChatService(ChatSessionMapper sessionMapper, SessionMemberMapper memberMapper, UserMapper userMapper,
                            ClassService classService, MessageService messages, Clock clock) {
        this.sessionMapper = sessionMapper;
        this.memberMapper = memberMapper;
        this.userMapper = userMapper;
        this.classService = classService;
        this.messages = messages;
        this.clock = clock;
    }

    /** 建群：studentIds 为空 = 全班已通过的成员；否则只拉这些人，必须都在这个班里（400）。别人的班级 403 */
    @Transactional
    public ConversationView create(Long teacherId, GroupCreateRequest req) {
        Clazz c = classService.requireOwned(teacherId, req.clazzId());
        Set<Long> inClass = new LinkedHashSet<>(classService.approvedMembers(c.getId()).stream()
                .map(ClassMember::getStudentId).toList());
        List<Long> picked = req.studentIds() == null || req.studentIds().isEmpty()
                ? new ArrayList<>(inClass) : req.studentIds().stream().distinct().toList();
        if (picked.isEmpty()) {
            throw BizException.conflict("CLASS_EMPTY", "班里还没有学生，先邀请学生加入班级", null);
        }
        if (!inClass.containsAll(picked)) {
            throw BizException.badRequest("所选学生不在本班");
        }
        String title = req.title() == null || req.title().isBlank() ? c.getName() + " 班级群" : req.title().trim();
        if (title.codePointCount(0, title.length()) > MAX_TITLE) {
            throw BizException.badRequest("群名称不能超过 " + MAX_TITLE + " 字");
        }
        LocalDateTime now = LocalDateTime.now(clock);
        ChatSession s = new ChatSession();
        s.setType("GROUP");
        s.setTitle(title);
        s.setOwnerId(teacherId);
        s.setCreateTime(now);
        sessionMapper.insert(s);
        addRows(s.getId(), teacherId, now, 0);
        picked.forEach(id -> addRows(s.getId(), id, now, 0));
        return messages.conversationOf(s.getId(), teacherId);
    }

    /** 群成员（群主在前）；只有群主能看成员管理，别人的群与不存在的群一样 403 */
    public List<GroupMember> members(Long teacherId, Long groupId) {
        ChatSession s = requireOwnedGroup(teacherId, groupId);
        List<Long> ids = memberMapper.selectList(new LambdaQueryWrapper<SessionMember>()
                        .eq(SessionMember::getSessionId, s.getId())
                        .orderByAsc(SessionMember::getId))
                .stream().map(SessionMember::getUserId).toList();
        Map<Long, StudentInfo> students = classService.students(ids);
        List<GroupMember> out = new ArrayList<>();
        for (User u : userMapper.selectBatchIds(ids)) {
            StudentInfo info = students.get(u.getId());
            String name = "STUDENT".equals(u.getRole()) && info != null && info.displayName() != null ? info.displayName()
                    : u.getNickname();
            out.add(new GroupMember(u.getId(), name, u.getRole(), u.getId().equals(s.getOwnerId())));
        }
        out.sort((a, b) -> Boolean.compare(b.owner(), a.owner()));
        return out;
    }

    /** 拉人：必须是群主班里的学生（400）；已在群里的跳过 */
    @Transactional
    public List<GroupMember> addMembers(Long teacherId, Long groupId, List<Long> studentIds) {
        ChatSession s = requireOwnedGroup(teacherId, groupId, true);
        List<Long> ids = studentIds.stream().distinct().toList();
        if (ids.stream().anyMatch(id -> !messages.teaches(teacherId, id))) {
            throw BizException.badRequest("只能拉自己班里的学生");
        }
        LocalDateTime now = LocalDateTime.now(clock);
        long latest = messages.latestMessageId(groupId);
        for (Long id : ids) {
            boolean exists = memberMapper.selectCount(new LambdaQueryWrapper<SessionMember>()
                    .eq(SessionMember::getSessionId, s.getId()).eq(SessionMember::getUserId, id)) > 0;
            if (!exists) {
                addRows(s.getId(), id, now, latest);
            }
        }
        return members(teacherId, groupId);
    }

    /** 移出：不能移出群主自己（400）；不在群里 400。历史消息保留 */
    @Transactional
    public List<GroupMember> removeMember(Long teacherId, Long groupId, Long userId) {
        ChatSession s = requireOwnedGroup(teacherId, groupId, true);
        if (userId.equals(s.getOwnerId())) {
            throw BizException.badRequest("不能把群主移出群");
        }
        int removed = memberMapper.delete(new LambdaQueryWrapper<SessionMember>()
                .eq(SessionMember::getSessionId, s.getId()).eq(SessionMember::getUserId, userId));
        if (removed == 0) {
            throw BizException.badRequest("这个人不在群里");
        }
        messages.clearGroupAlert(groupId, userId);
        return members(teacherId, groupId);
    }

    private ChatSession requireOwnedGroup(Long teacherId, Long groupId) {
        return requireOwnedGroup(teacherId, groupId, false);
    }

    private ChatSession requireOwnedGroup(Long teacherId, Long groupId, boolean lock) {
        ChatSession s = groupId == null ? null : sessionMapper.selectOne(new LambdaQueryWrapper<ChatSession>()
                .eq(ChatSession::getId, groupId).last(lock, "FOR UPDATE"));
        if (s == null || !"GROUP".equals(s.getType()) || !teacherId.equals(s.getOwnerId())) {
            throw BizException.forbidden();
        }
        return s;
    }

    private void addRows(Long sessionId, Long userId, LocalDateTime now, long lastReadMessageId) {
        SessionMember m = new SessionMember();
        m.setSessionId(sessionId);
        m.setUserId(userId);
        m.setJoinTime(now);
        m.setLastReadMessageId(lastReadMessageId);
        memberMapper.insert(m);
    }
}
