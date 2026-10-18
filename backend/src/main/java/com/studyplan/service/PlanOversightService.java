package com.studyplan.service;

import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.studyplan.common.BizException;
import com.studyplan.common.Texts;
import com.studyplan.dto.OversightDtos.ReminderRequest;
import com.studyplan.dto.OversightDtos.ReminderView;
import com.studyplan.dto.PlanDtos.PlanView;
import com.studyplan.entity.FamilyBinding;
import com.studyplan.entity.Notification;
import com.studyplan.mapper.FamilyBindingMapper;
import com.studyplan.mapper.NotificationMapper;
import com.studyplan.service.ClassService.StudentInfo;

/**
 * 家长学习方案监督（UC-P-06）：看计划与完成情况（沿用 PlanService.current）、设置学习提醒、向任课教师提建议。
 * <ul>
 *   <li>提醒存成 notification（type = REMIND，sub_type = PARENT，remind_at = 提醒时间），到点前消息中心不展示，
 *       到点即"推送"，不需要定时任务；给孩子的那条 biz_id 记设置提醒的家长，给家长自己的那条 biz_id 记孩子，
 *       这样不加表也能查出"这位家长给这个孩子设的提醒"；</li>
 *   <li>提醒时间必须晚于现在（E2），最多提前 30 天；每位家长对每个孩子最多 20 条未送达的提醒；</li>
 *   <li>建议以私聊消息发给孩子的任课老师，自动带上当前方案完成情况和学情卡片；家长不能修改计划（E3，决策 D1）。</li>
 * </ul>
 */
@Service
public class PlanOversightService {

    static final String SUB_TYPE = "PARENT";
    static final int MAX_DAYS_AHEAD = 30;
    static final int MAX_PENDING = 20;
    static final String DEFAULT_CONTENT = "该学习了，记得完成今天的学习任务并打卡。";

    private final NotificationMapper notificationMapper;
    private final FamilyBindingMapper bindingMapper;
    private final ClassService classService;
    private final PlanService planService;
    private final MessageService messageService;
    private final Clock clock;

    public PlanOversightService(NotificationMapper notificationMapper, FamilyBindingMapper bindingMapper,
                                ClassService classService, PlanService planService, MessageService messageService,
                                Clock clock) {
        this.notificationMapper = notificationMapper;
        this.bindingMapper = bindingMapper;
        this.classService = classService;
        this.planService = planService;
        this.messageService = messageService;
        this.clock = clock;
    }

    // ------------------------------------------------------------------ 学习提醒

    /** 设置提醒；调用方已校验绑定与可见范围。返回新建的提醒（BOTH 时两条） */
    @Transactional
    public List<ReminderView> addReminder(Long parentId, Long studentId, ReminderRequest req) {
        LocalDateTime now = LocalDateTime.now(clock);
        LocalDateTime at = req.remindAt().truncatedTo(ChronoUnit.MINUTES);
        if (!at.isAfter(now)) {
            throw new BizException(HttpStatus.BAD_REQUEST, "REMIND_IN_PAST",
                    "提醒时间已经过去了，请选一个以后的时间");
        }
        if (at.isAfter(now.plusDays(MAX_DAYS_AHEAD))) {
            throw new BizException(HttpStatus.BAD_REQUEST, "REMIND_TOO_FAR",
                    "提醒时间最多设在 " + MAX_DAYS_AHEAD + " 天以内");
        }
        String target = req.target() == null ? "CHILD" : req.target();
        int adding = "BOTH".equals(target) ? 2 : 1;
        long pending = notificationMapper.selectCount(mine(parentId, studentId).gt(Notification::getRemindAt, now));
        if (pending + adding > MAX_PENDING) {
            throw new BizException(HttpStatus.BAD_REQUEST, "TOO_MANY_REMINDERS",
                    "还没送达的提醒最多 " + MAX_PENDING + " 条，请先撤回一些");
        }
        String content = req.content() == null || req.content().isBlank() ? DEFAULT_CONTENT : req.content().trim();
        FamilyBinding binding = bindingMapper.selectOne(new LambdaQueryWrapper<FamilyBinding>()
                .eq(FamilyBinding::getParentId, parentId)
                .eq(FamilyBinding::getStudentId, studentId)
                .eq(FamilyBinding::getStatus, "BOUND"));
        String who = binding != null && binding.getRelation() != null && !binding.getRelation().isBlank()
                ? binding.getRelation() : "家长";
        StudentInfo child = classService.students(List.of(studentId)).get(studentId);
        String childName = child == null ? "孩子" : child.displayName();

        List<Notification> created = new ArrayList<>();
        if (!"SELF".equals(target)) {
            created.add(insert(studentId, who + "提醒你学习", content, parentId, at, now));
        }
        if (!"CHILD".equals(target)) {
            created.add(insert(parentId, "提醒：督促" + childName + "学习", content, studentId, at, now));
        }
        return created.stream().map(n -> view(n, parentId, now)).toList();
    }

    /** 这位家长给这个孩子设置的提醒（含已送达的），按提醒时间倒序，最多 50 条 */
    public List<ReminderView> reminders(Long parentId, Long studentId) {
        LocalDateTime now = LocalDateTime.now(clock);
        return notificationMapper.selectList(mine(parentId, studentId)
                        .orderByDesc(Notification::getRemindAt).orderByDesc(Notification::getId).last("LIMIT 50"))
                .stream().map(n -> view(n, parentId, now)).toList();
    }

    /** 撤回还没送达的提醒；别人的与不存在的同样 403，已送达的 409 */
    public void cancelReminder(Long parentId, Long studentId, Long id) {
        Notification n = id == null ? null : notificationMapper.selectOne(mine(parentId, studentId).eq(Notification::getId, id));
        if (n == null) {
            throw BizException.forbidden();
        }
        if (!n.getRemindAt().isAfter(LocalDateTime.now(clock))) {
            throw BizException.conflict("ALREADY_SENT", "这条提醒已经送达，不能撤回", null);
        }
        notificationMapper.deleteById(n.getId());
    }

    // ------------------------------------------------------------------ 向教师提建议

    /** 建议发给孩子的任课老师，自动附上当前方案完成情况；返回会话 id */
    public Long suggest(Long parentId, Long studentId, Long teacherId, String content) {
        StudentInfo child = classService.students(List.of(studentId)).get(studentId);
        String childName = child == null ? "孩子" : child.displayName();
        PlanView plan = planService.current(studentId);
        String status = plan == null ? "孩子目前没有进行中的学习方案"
                : "当前方案 " + plan.period() + "，已完成 " + plan.completedTasks() + " / " + plan.totalTasks() + " 个任务（"
                + plan.completionRate().setScale(0, RoundingMode.HALF_UP) + "%）";
        String text = "【对" + childName + "学习计划的建议】" + content.trim() + "\n（" + status + "）";
        return messageService.sendAboutStudent(parentId, studentId, teacherId, Texts.truncate(text, 500));
    }

    // ------------------------------------------------------------------ 内部

    /** 这位家长给这个孩子设置的提醒：给孩子的（biz_id = 家长）+ 给自己的（biz_id = 孩子） */
    private LambdaQueryWrapper<Notification> mine(Long parentId, Long studentId) {
        return new LambdaQueryWrapper<Notification>()
                .eq(Notification::getType, "REMIND")
                .eq(Notification::getSubType, SUB_TYPE)
                .and(w -> w.nested(x -> x.eq(Notification::getReceiverId, studentId).eq(Notification::getBizId, parentId))
                        .or().nested(x -> x.eq(Notification::getReceiverId, parentId).eq(Notification::getBizId, studentId)));
    }

    private Notification insert(Long receiverId, String title, String content, Long bizId, LocalDateTime at,
                                LocalDateTime now) {
        Notification n = new Notification();
        n.setReceiverId(receiverId);
        n.setType("REMIND");
        n.setSubType(SUB_TYPE);
        n.setTitle(Texts.truncate(title, 64));
        n.setContent(content);
        n.setBizId(bizId);
        n.setRemindAt(at);
        n.setReadFlag(0);
        n.setCreateTime(now);
        notificationMapper.insert(n);
        return n;
    }

    private static ReminderView view(Notification n, Long parentId, LocalDateTime now) {
        return new ReminderView(n.getId(), n.getReceiverId().equals(parentId) ? "SELF" : "CHILD", n.getRemindAt(),
                n.getTitle(), n.getContent(), !n.getRemindAt().isAfter(now), n.getReadFlag() != null && n.getReadFlag() == 1);
    }
}
