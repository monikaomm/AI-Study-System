package com.studyplan.service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;

import org.springframework.stereotype.Service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.studyplan.common.BizException;
import com.studyplan.common.PageResult;
import com.studyplan.common.Texts;
import com.studyplan.dto.NotificationDtos.NotificationView;
import com.studyplan.entity.Notification;
import com.studyplan.mapper.NotificationMapper;

/**
 * 消息中心（UC-C-05，三端共用）。只读写本人的通知；计划提醒（remind_at 在未来）到点前不展示，
 * 由列表查询按时间过滤实现"到点推送"，不需要额外的定时任务。
 */
@Service
public class NotificationService {

    private final NotificationMapper mapper;
    private final Clock clock;

    public NotificationService(NotificationMapper mapper, Clock clock) {
        this.mapper = mapper;
        this.clock = clock;
    }

    /** 发一条即时通知（标题 64 字、正文 512 字以内，超出截断） */
    public void send(Long receiverId, String type, String subType, String title, String content, Long bizId) {
        Notification n = new Notification();
        n.setReceiverId(receiverId);
        n.setType(type);
        n.setSubType(subType);
        n.setTitle(Texts.truncate(title, 64));
        n.setContent(Texts.truncate(content, 512));
        n.setBizId(bizId);
        n.setReadFlag(0);
        n.setCreateTime(LocalDateTime.now(clock));
        mapper.insert(n);
    }

    public PageResult<NotificationView> list(Long userId, String type, boolean unreadOnly, long page, long size) {
        LambdaQueryWrapper<Notification> q = visible(userId)
                .eq(type != null, Notification::getType, type)
                .eq(unreadOnly, Notification::getReadFlag, 0)
                // 按展示时间倒序：学习提醒用提醒时间，其余用创建时间
                .last("ORDER BY COALESCE(remind_at, create_time) DESC, id DESC");
        Page<Notification> p = mapper.selectPage(new Page<>(page, size), q);
        List<NotificationView> records = p.getRecords().stream().map(NotificationService::view).toList();
        return new PageResult<>(records, p.getTotal(), page, size);
    }

    public long unreadCount(Long userId) {
        return mapper.selectCount(visible(userId).eq(Notification::getReadFlag, 0));
    }

    /** 标为已读；不是本人的通知与不存在同样返回 403 */
    public NotificationView markRead(Long userId, Long id) {
        Notification n = id == null ? null : mapper.selectById(id);
        if (n == null || !n.getReceiverId().equals(userId)) {
            throw BizException.forbidden();
        }
        if (n.getReadFlag() == null || n.getReadFlag() == 0) {
            mapper.update(null, new LambdaUpdateWrapper<Notification>()
                    .eq(Notification::getId, id)
                    .set(Notification::getReadFlag, 1));
            n.setReadFlag(1);
        }
        return view(n);
    }

    /** 全部标为已读：只处理已经展示出来的，没到点的提醒不受影响 */
    public int markAllRead(Long userId) {
        LocalDateTime now = LocalDateTime.now(clock);
        return mapper.update(null, new LambdaUpdateWrapper<Notification>()
                .eq(Notification::getReceiverId, userId)
                .eq(Notification::getReadFlag, 0)
                .and(w -> w.isNull(Notification::getRemindAt).or().le(Notification::getRemindAt, now))
                .set(Notification::getReadFlag, 1));
    }

    private LambdaQueryWrapper<Notification> visible(Long userId) {
        LocalDateTime now = LocalDateTime.now(clock);
        return new LambdaQueryWrapper<Notification>()
                .eq(Notification::getReceiverId, userId)
                .and(w -> w.isNull(Notification::getRemindAt).or().le(Notification::getRemindAt, now));
    }

    private static NotificationView view(Notification n) {
        return new NotificationView(n.getId(), n.getType(), n.getSubType(), n.getTitle(), n.getContent(), n.getBizId(),
                n.getReadFlag() != null && n.getReadFlag() == 1,
                n.getRemindAt() != null ? n.getRemindAt() : n.getCreateTime());
    }
}
