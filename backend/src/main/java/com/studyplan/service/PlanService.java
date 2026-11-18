package com.studyplan.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.temporal.IsoFields;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.studyplan.common.BizException;
import com.studyplan.common.Texts;
import com.studyplan.config.AppProperties;
import com.studyplan.dto.AnalysisDtos.KnowledgePointStat;
import com.studyplan.dto.PlanDtos.AdjustmentView;
import com.studyplan.dto.PlanDtos.AdjustmentTarget;
import com.studyplan.dto.PlanDtos.ReviewCard;
import com.studyplan.mapper.WrongQuestionMapper;
import com.studyplan.entity.WrongQuestion;
import com.studyplan.dto.PlanDtos.CheckinRequest;
import com.studyplan.dto.PlanDtos.CheckinResult;
import com.studyplan.dto.PlanDtos.KpRef;
import com.studyplan.dto.PlanDtos.PlanSummary;
import com.studyplan.dto.PlanDtos.PlanView;
import com.studyplan.dto.PlanDtos.SaveRequest;
import com.studyplan.dto.PlanDtos.TaskInput;
import com.studyplan.dto.PlanDtos.TaskView;
import com.studyplan.dto.PracticeDtos.PaperView;
import com.studyplan.dto.PracticeDtos.StartRequest;
import com.studyplan.entity.KnowledgePoint;
import com.studyplan.entity.Notification;
import com.studyplan.entity.PlanCheckin;
import com.studyplan.entity.PlanTask;
import com.studyplan.entity.StudyPlan;
import com.studyplan.entity.Subject;
import com.studyplan.entity.User;
import com.studyplan.mapper.NotificationMapper;
import com.studyplan.mapper.PlanCheckinMapper;
import com.studyplan.mapper.PlanTaskMapper;
import com.studyplan.mapper.QuestionMapper;
import com.studyplan.mapper.StudyPlanMapper;
import com.studyplan.mapper.UserMapper;
import com.studyplan.mapper.ClassMemberMapper;
import com.studyplan.mapper.ClazzMapper;
import com.studyplan.entity.ClassMember;
import com.studyplan.entity.Clazz;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * 个性化学习方案（UC-S-09）与执行打卡（UC-S-10）。
 * <ul>
 *   <li>方案周期：从生成当天起连续 7 天，period 记为当天所在的 ISO 周（如 2026-W42）</li>
 *   <li>取弱项分析的弱项（按掌握度从低到高），最多 7 个，其余顺延到下周（E2）</li>
 *   <li>每日题量 = 每日时长 ÷ 3 分钟；每日任务数 = 题量 ÷ 5，限制在 1~4 个</li>
 *   <li>知识点轮流排入，同一天不重复，同一知识点不连续 3 天（业务规则）</li>
 *   <li>题库里该知识点没有可练习的题时，降级为"复习知识点卡片"任务（REVIEW，E3）</li>
 *   <li>同一时间只能有 1 个进行中的方案；家长只读不可修改（决策 D1，接口在 /api/parent 下且只有 GET）</li>
 * </ul>
 */
@Service
public class PlanService {

    public static final int ACTIVE = 1;
    public static final int COMPLETED = 2;
    public static final int ABANDONED = 0;
    private static final int DAYS = 7;
    private static final int DEFAULT_MINUTES = 30;
    private static final LocalTime REMIND_AT = LocalTime.of(18, 0);

    private final StudyPlanMapper planMapper;
    private final PlanTaskMapper taskMapper;
    private final PlanCheckinMapper checkinMapper;
    private final NotificationMapper notificationMapper;
    private final QuestionMapper questionMapper;
    private final UserMapper userMapper;
    private final AnalysisService analysis;
    private final CatalogService catalog;
    private final PracticeService practiceService;
    private final AppProperties.Plan cfg;
    private final Clock clock;
    @Autowired
    private ClassMemberMapper classMembers;
    @Autowired
    private ClazzMapper classes;
    @Autowired
    private WrongQuestionMapper wrongQuestions;
    @Autowired
    private WrongBookService wrongBook;

    public PlanService(StudyPlanMapper planMapper, PlanTaskMapper taskMapper, PlanCheckinMapper checkinMapper,
                       NotificationMapper notificationMapper, QuestionMapper questionMapper, UserMapper userMapper,
                       AnalysisService analysis, CatalogService catalog, PracticeService practiceService,
                       AppProperties props, Clock clock) {
        this.planMapper = planMapper;
        this.taskMapper = taskMapper;
        this.checkinMapper = checkinMapper;
        this.notificationMapper = notificationMapper;
        this.questionMapper = questionMapper;
        this.userMapper = userMapper;
        this.analysis = analysis;
        this.catalog = catalog;
        this.practiceService = practiceService;
        this.cfg = props.getPlan();
        this.clock = clock;
    }

    /** 生成结果（未保存） */
    private record Draft(List<PlanTask> tasks, List<KnowledgePoint> chosen, List<KnowledgePoint> deferred, String goal) {
    }

    // ------------------------------------------------------------------ 生成 / 保存

    public PlanView preview(Long studentId, Integer dailyMinutes) {
        int minutes = dailyMinutes == null ? DEFAULT_MINUTES : dailyMinutes;
        Draft d = generate(studentId, minutes);
        StudyPlan plan = new StudyPlan();
        plan.setPeriod(periodLabel(today()));
        plan.setGoal(d.goal());
        plan.setDailyMin(minutes);
        plan.setCreatorType("AI");
        plan.setDeferredKps(joinIds(d.deferred()));
        return toView(plan, d.tasks(), Map.of());
    }

    @Transactional
    public PlanView save(Long studentId, SaveRequest req) {
        lockStudent(studentId);
        StudyPlan active = activePlan(studentId);
        if (active != null) {
            if (!req.replaceExisting()) {
                throw BizException.conflict("PLAN_EXISTS", "已有进行中的方案，是否替换？", active.getId());
            }
            end(active, ABANDONED);
        }
        int minutes = req.dailyMinutes() == null ? DEFAULT_MINUTES : req.dailyMinutes();
        Draft generated = generate(studentId, minutes);
        boolean manual = req.tasks() != null;
        List<PlanTask> tasks = manual ? validateManual(req.tasks()) : generated.tasks();

        StudyPlan plan = new StudyPlan();
        plan.setStudentId(studentId);
        plan.setPeriod(periodLabel(today()));
        plan.setGoal(Texts.trimToNull(req.goal()) != null ? req.goal().trim() : generated.goal());
        plan.setDailyMin(minutes);
        plan.setCreatorType(manual ? "MANUAL" : "AI");
        plan.setDeferredKps(joinIds(generated.deferred()));
        plan.setStatus(ACTIVE);
        planMapper.insert(plan);

        Map<LocalDate, Integer> seq = new HashMap<>();
        for (PlanTask t : tasks) {
            t.setPlanId(plan.getId());
            t.setSeqNo(seq.merge(t.getPlanDate(), 1, Integer::sum));
            t.setDoneCnt(0);
            t.setStatus(0);
            t.setIsDeferred(0);
            taskMapper.insert(t);
        }
        scheduleReminders(studentId, plan, tasks);
        return view(plan);
    }

    /**
     * 按弱项生成 7 天的任务。没有弱项时提示先去做题（E1）。
     */
    private Draft generate(Long studentId, int minutes) {
        List<KnowledgePointStat> weak = analysis.analyze(studentId, AnalysisService.Period.ALL, Integer.MAX_VALUE).weakPoints();
        if (weak.isEmpty()) {
            throw new BizException(HttpStatus.BAD_REQUEST, "NO_WEAKNESS", "先做几道题，我才能了解你的薄弱点");
        }
        Map<Long, KnowledgePoint> kps = catalog.kpMap(weak.stream().map(KnowledgePointStat::kpId).toList());
        List<KnowledgePoint> ordered = weak.stream().map(s -> kps.get(s.kpId())).filter(Objects::nonNull).toList();
        List<KnowledgePoint> chosen = ordered.subList(0, Math.min(cfg.getMaxWeakPoints(), ordered.size()));
        List<KnowledgePoint> deferred = ordered.subList(chosen.size(), ordered.size());

        int dailyQuestions = Math.max(1, minutes / cfg.getMinutesPerQuestion());
        int tasksPerDay = Math.max(1, Math.min(cfg.getMaxTasksPerDay(),
                Math.round((float) dailyQuestions / cfg.getQuestionsPerTask())));
        int perTask = Math.max(1, Math.min(50, dailyQuestions / tasksPerDay));

        Map<Long, Long> available = new HashMap<>();
        for (KnowledgePoint kp : chosen) {
            available.put(kp.getId(), questionMapper.countPracticePool(kp.getSubjectId(), studentId, catalog.subtreeIds(kp)));
        }

        LocalDate start = today();
        List<PlanTask> tasks = new ArrayList<>();
        List<Set<Long>> usedByDay = new ArrayList<>();
        int pointer = 0;
        for (int d = 0; d < DAYS; d++) {
            Set<Long> today = new HashSet<>();
            for (int slot = 0; slot < tasksPerDay; slot++) {
                KnowledgePoint pick = null;
                for (int k = 0; k < chosen.size(); k++) {
                    KnowledgePoint c = chosen.get((pointer + k) % chosen.size());
                    boolean thirdDayInRow = d >= 2 && usedByDay.get(d - 1).contains(c.getId())
                            && usedByDay.get(d - 2).contains(c.getId());
                    if (!today.contains(c.getId()) && !thirdDayInRow) {
                        pick = c;
                        pointer = (pointer + k + 1) % chosen.size();
                        break;
                    }
                }
                if (pick == null) {
                    break; // 可排的知识点用完了：当天少排几个任务，不违反"连续 3 天"规则
                }
                today.add(pick.getId());
                long pool = available.getOrDefault(pick.getId(), 0L);
                PlanTask t = new PlanTask();
                t.setKpId(pick.getId());
                t.setPlanDate(start.plusDays(d));
                t.setSeqNo(today.size());
                t.setTaskType(pool == 0 ? "REVIEW" : "PRACTICE");
                t.setQuestionCnt(pool == 0 ? 0 : (int) Math.min(perTask, pool));
                tasks.add(t);
            }
            usedByDay.add(today);
        }
        String names = chosen.stream().limit(3).map(k -> "「" + k.getName() + "」").collect(Collectors.joining(""));
        String goal = Texts.truncate("本周攻克" + names + (chosen.size() > 3 ? "等 " + chosen.size() + " 个" : "")
                + "薄弱知识点，把掌握度提到 0.6 以上", 255);
        return new Draft(tasks, chosen, deferred, goal);
    }

    /** 学生微调后的任务：校验日期范围、知识点存在、同一天不重复、同一知识点不连续 3 天 */
    private List<PlanTask> validateManual(List<TaskInput> inputs) {
        if (inputs.isEmpty()) {
            throw BizException.badRequest("方案至少要有 1 个任务");
        }
        LocalDate start = today();
        LocalDate end = start.plusDays(DAYS - 1L);
        Map<Long, KnowledgePoint> kps = catalog.kpMap(inputs.stream().map(TaskInput::kpId).distinct().toList());
        Map<LocalDate, Set<Long>> byDay = new TreeMap<>();
        List<PlanTask> tasks = new ArrayList<>();
        for (TaskInput in : inputs) {
            KnowledgePoint kp = kps.get(in.kpId());
            if (kp == null) {
                throw BizException.badRequest("知识点不存在：" + in.kpId());
            }
            if (in.planDate().isBefore(start) || in.planDate().isAfter(end)) {
                throw BizException.badRequest("任务日期需在 " + start + " ~ " + end + " 之间");
            }
            if (!byDay.computeIfAbsent(in.planDate(), k -> new HashSet<>()).add(kp.getId())) {
                throw BizException.badRequest("同一天不能重复安排「" + kp.getName() + "」");
            }
            String type = in.taskType() == null ? "PRACTICE" : in.taskType();
            int cnt = "REVIEW".equals(type) ? 0 : (in.questionCnt() == null ? cfg.getQuestionsPerTask() : in.questionCnt());
            if ("PRACTICE".equals(type) && cnt == 0) {
                throw BizException.badRequest("练习任务的推荐题量至少为 1");
            }
            PlanTask t = new PlanTask();
            t.setKpId(kp.getId());
            t.setPlanDate(in.planDate());
            t.setTaskType(type);
            t.setQuestionCnt(cnt);
            tasks.add(t);
        }
        for (Map.Entry<LocalDate, Set<Long>> e : byDay.entrySet()) {
            Set<Long> prev1 = byDay.getOrDefault(e.getKey().minusDays(1), Set.of());
            Set<Long> prev2 = byDay.getOrDefault(e.getKey().minusDays(2), Set.of());
            for (Long kpId : e.getValue()) {
                if (prev1.contains(kpId) && prev2.contains(kpId)) {
                    throw BizException.badRequest("同一知识点不能连续 3 天安排：「" + kps.get(kpId).getName() + "」");
                }
            }
        }
        tasks.sort(Comparator.comparing(PlanTask::getPlanDate));
        return tasks;
    }

    // ------------------------------------------------------------------ 查询

    /** 当前进行中的方案；没有则返回 null */
    public PlanView current(Long studentId) {
        StudyPlan plan = activePlan(studentId);
        return plan == null ? null : view(plan);
    }

    public PlanView get(Long studentId, Long planId) {
        return view(requireOwn(studentId, planId));
    }

    public List<PlanSummary> history(Long studentId) {
        return planMapper.selectList(new LambdaQueryWrapper<StudyPlan>()
                        .eq(StudyPlan::getStudentId, studentId)
                        .orderByDesc(StudyPlan::getId)
                        .last("LIMIT 50"))
                .stream()
                .map(p -> {
                    List<PlanTask> tasks = tasksOf(p.getId());
                    return new PlanSummary(p.getId(), p.getPeriod(), p.getGoal(), p.getStatus(), statusText(p.getStatus()),
                            completionRate(tasks), p.getCreateTime());
                })
                .toList();
    }

    /** 进行中方案的完成率（%），没有进行中的方案返回 null；周报的 plan_rate 用 */
    public BigDecimal activeCompletionRate(Long studentId) {
        StudyPlan plan = activePlan(studentId);
        return plan == null ? null : completionRate(tasksOf(plan.getId()));
    }

    /** 周报只取统计区间内安排的任务，并排除统计截止后补打的卡。 */
    public BigDecimal completionRateInRange(Long studentId, AnalysisService.Range range) {
        List<StudyPlan> plans = planMapper.selectList(new LambdaQueryWrapper<StudyPlan>()
                .eq(StudyPlan::getStudentId, studentId));
        if (plans.isEmpty()) return null;
        List<PlanTask> tasks = taskMapper.selectList(new LambdaQueryWrapper<PlanTask>()
                .in(PlanTask::getPlanId, plans.stream().map(StudyPlan::getId).toList())
                .ge(range.from() != null, PlanTask::getPlanDate, range.from() == null ? null : range.from().toLocalDate())
                .lt(range.to() != null, PlanTask::getPlanDate, range.to() == null ? null : range.to().toLocalDate()));
        if (tasks.isEmpty()) return null;
        List<PlanCheckin> checkins = checkinMapper.selectList(new LambdaQueryWrapper<PlanCheckin>()
                .in(PlanCheckin::getTaskId, tasks.stream().map(PlanTask::getId).toList())
                .lt(range.to() != null, PlanCheckin::getCreateTime, range.to()));
        Map<Long, Integer> done = new HashMap<>();
        checkins.forEach(c -> done.merge(c.getTaskId(), c.getDoneCnt(), Integer::sum));
        long finished = tasks.stream().filter(t -> done.containsKey(t.getId())
                && ("REVIEW".equals(t.getTaskType()) || done.get(t.getId()) >= t.getQuestionCnt())).count();
        return BigDecimal.valueOf(finished * 100).divide(BigDecimal.valueOf(tasks.size()), 2, RoundingMode.HALF_UP);
    }

    // ------------------------------------------------------------------ 执行

    @Transactional
    public void abandon(Long studentId, Long planId) {
        StudyPlan plan = requireOwn(studentId, planId);
        if (plan.getStatus() != ACTIVE) {
            throw BizException.conflict("PLAN_NOT_ACTIVE", "方案已结束", null);
        }
        end(plan, ABANDONED);
    }

    /** 方案调整申请（UC-S-10），通知已加入班级的教师并等待建议。 */
    @Transactional
    public PlanView requestAdjustment(Long studentId, Long planId, String content) {
        lockStudent(studentId);
        StudyPlan plan = requireOwn(studentId, planId);
        if (plan.getStatus() != ACTIVE) {
            throw BizException.conflict("PLAN_NOT_ACTIVE", "方案已结束", null);
        }
        LocalDateTime requestedAt = LocalDateTime.now(clock).truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        if (plan.getAdjustRequestedAt() != null && !requestedAt.isAfter(plan.getAdjustRequestedAt())) {
            requestedAt = plan.getAdjustRequestedAt().plusNanos(1000);
        }
        planMapper.update(null, new LambdaUpdateWrapper<StudyPlan>()
                .eq(StudyPlan::getId, planId)
                .set(StudyPlan::getAdjustRequest, content.trim())
                .set(StudyPlan::getAdjustRequestedAt, requestedAt)
                .set(StudyPlan::getAdjustReply, null)
                .set(StudyPlan::getAdjustTeacherId, null)
                .set(StudyPlan::getAdjustRepliedAt, null));
        List<Long> clazzIds = classMembers.selectList(new LambdaQueryWrapper<ClassMember>()
                .eq(ClassMember::getStudentId, studentId).eq(ClassMember::getJoinStatus, 1))
                .stream().map(ClassMember::getClazzId).toList();
        if (!clazzIds.isEmpty()) {
            classes.selectBatchIds(clazzIds).stream().filter(c -> c.getDeletedAt() == null && Integer.valueOf(1).equals(c.getStatus()))
                    .map(Clazz::getTeacherId).distinct().forEach(teacher -> {
                        Notification n = new Notification();
                        n.setReceiverId(teacher);
                        n.setType("SYSTEM");
                        n.setSubType("PLAN_ADJUST");
                        n.setTitle("学生申请调整学习方案");
                        n.setContent("请在班级学情的学生详情中查看并回复调整申请。");
                        n.setBizId(planId);
                        n.setReadFlag(0);
                        n.setCreateTime(LocalDateTime.now(clock));
                        notificationMapper.insert(n);
                    });
        }
        return view(planMapper.selectById(planId));
    }

    public AdjustmentView teacherPlan(Long teacherId, Long clazzId, Long studentId) {
        return teacherPlan(teacherId, clazzId, studentId, null);
    }

    public AdjustmentView teacherPlan(Long teacherId, Long clazzId, Long studentId, Long planId) {
        requireTeacherMember(teacherId, clazzId, studentId);
        StudyPlan plan = planId == null ? activePlan(studentId) : requireOwn(studentId, planId);
        return plan == null ? null : adjustmentView(plan);
    }

    /** 教师给建议，方案是否替换仍由学生决定。锁住学生行避免同时回复/重新申请。 */
    @Transactional
    public AdjustmentView replyAdjustment(Long teacherId, Long clazzId, Long studentId, Long planId,
                                   String reply, LocalDateTime requestedAt) {
        requireTeacherMember(teacherId, clazzId, studentId);
        lockStudent(studentId);
        StudyPlan plan = requireOwn(studentId, planId);
        if (plan.getStatus() != ACTIVE || plan.getAdjustRequest() == null
                || plan.getAdjustRepliedAt() != null || !Objects.equals(plan.getAdjustRequestedAt(), requestedAt)) {
            throw BizException.conflict("ADJUST_REQUEST_CHANGED", "申请已变更或已处理，请刷新后重试", null);
        }
        planMapper.update(null, new LambdaUpdateWrapper<StudyPlan>().eq(StudyPlan::getId, planId)
                .set(StudyPlan::getAdjustReply, reply.trim()).set(StudyPlan::getAdjustTeacherId, teacherId)
                .set(StudyPlan::getAdjustRepliedAt, LocalDateTime.now(clock)));
        Notification n = new Notification();
        n.setReceiverId(studentId);
        n.setType("SYSTEM");
        n.setSubType("PLAN_ADJUST");
        n.setTitle("老师回复了方案调整申请");
        n.setContent("请在学习方案中查看老师的建议，自行决定是否重新生成方案。");
        n.setBizId(planId);
        n.setReadFlag(0);
        n.setCreateTime(LocalDateTime.now(clock));
        notificationMapper.insert(n);
        return adjustmentView(planMapper.selectById(planId));
    }

    private AdjustmentView adjustmentView(StudyPlan plan) {
        return new AdjustmentView(plan.getId(), plan.getAdjustRequest(),
                plan.getAdjustRequestedAt(), plan.getAdjustReply(), plan.getAdjustRepliedAt(), plan.getStatus());
    }

    private void requireTeacherMember(Long teacherId, Long clazzId, Long studentId) {
        Clazz c = classes.selectById(clazzId);
        if (c == null || c.getDeletedAt() != null || !teacherId.equals(c.getTeacherId())
                || classMembers.selectCount(new LambdaQueryWrapper<ClassMember>().eq(ClassMember::getClazzId, clazzId)
                .eq(ClassMember::getStudentId, studentId).eq(ClassMember::getJoinStatus, 1)) == 0) {
            throw BizException.forbidden();
        }
    }

    /**
     * 打卡：只能给进行中方案里、日期已到的任务打卡（可补打之前的）；同一天重复打卡覆盖当天记录。
     * 练习任务累计完成题量达到推荐题量即完成；复习任务打卡即完成；全部任务完成后方案自动变为已完成。
     */
    @Transactional
    public CheckinResult checkin(Long studentId, Long taskId, CheckinRequest req) {
        PlanTask task = requireOwnTask(studentId, taskId);
        StudyPlan plan = planMapper.selectById(task.getPlanId());
        if (plan.getStatus() != ACTIVE) {
            throw BizException.conflict("PLAN_NOT_ACTIVE", "方案已结束，不能打卡", null);
        }
        LocalDate today = today();
        if (task.getPlanDate().isAfter(today)) {
            throw new BizException(HttpStatus.BAD_REQUEST, "TASK_NOT_STARTED", "还没到这个任务的日期（" + task.getPlanDate() + "）");
        }
        PlanCheckin existing = checkinMapper.selectOne(new LambdaQueryWrapper<PlanCheckin>()
                .eq(PlanCheckin::getTaskId, taskId)
                .eq(PlanCheckin::getCheckinDate, today));
        if (existing == null) {
            PlanCheckin c = new PlanCheckin();
            c.setTaskId(taskId);
            c.setStudentId(studentId);
            c.setCheckinDate(today);
            c.setDoneCnt(req.doneCnt());
            c.setCostMin(req.costMin());
            c.setRemark(Texts.trimToNull(req.remark()));
            c.setCreateTime(LocalDateTime.now(clock));
            checkinMapper.insert(c);
        } else {
            checkinMapper.update(null, new LambdaUpdateWrapper<PlanCheckin>()
                    .eq(PlanCheckin::getId, existing.getId())
                    .set(PlanCheckin::getDoneCnt, req.doneCnt())
                    .set(PlanCheckin::getCostMin, req.costMin())
                    .set(PlanCheckin::getRemark, Texts.trimToNull(req.remark())));
        }
        int done = checkinMapper.selectList(new LambdaQueryWrapper<PlanCheckin>().eq(PlanCheckin::getTaskId, taskId))
                .stream().mapToInt(PlanCheckin::getDoneCnt).sum();
        boolean finished = "REVIEW".equals(task.getTaskType()) || done >= task.getQuestionCnt();
        int status = finished ? 2 : 1;
        taskMapper.update(null, new LambdaUpdateWrapper<PlanTask>()
                .eq(PlanTask::getId, taskId)
                .set(PlanTask::getDoneCnt, done)
                .set(PlanTask::getStatus, status));

        List<PlanTask> tasks = tasksOf(plan.getId());
        int planStatus = ACTIVE;
        if (tasks.stream().allMatch(t -> t.getStatus() == 2)) {
            end(plan, COMPLETED);
            planStatus = COMPLETED;
        }
        return new CheckinResult(taskId, status, done, task.getQuestionCnt(), planStatus, completionRate(tasks));
    }

    /** 从方案任务直接开始练习（每日推荐）：抽该知识点的题，题量为任务推荐题量 */
    @Transactional
    public PaperView startTaskPractice(Long studentId, Long taskId) {
        PlanTask task = requireOwnTask(studentId, taskId);
        StudyPlan plan = planMapper.selectById(task.getPlanId());
        if (plan.getStatus() != ACTIVE) {
            throw BizException.conflict("PLAN_NOT_ACTIVE", "方案已结束", null);
        }
        if (!"PRACTICE".equals(task.getTaskType())) {
            throw BizException.badRequest("复习任务不需要做题，看完知识点卡片直接打卡即可");
        }
        KnowledgePoint kp = catalog.kpMap(List.of(task.getKpId())).get(task.getKpId());
        return practiceService.start(studentId, new StartRequest(kp.getSubjectId(), kp.getId(),
                Math.max(1, task.getQuestionCnt()), true));
    }

    /** 通知只提供方案 ID；重新校验接收者和当前班级关系，不信任前端传来的学生身份。 */
    public AdjustmentTarget adjustmentTarget(Long teacherId, Long planId) {
        if (notificationMapper.selectCount(new LambdaQueryWrapper<Notification>()
                .eq(Notification::getReceiverId, teacherId).eq(Notification::getType, "SYSTEM")
                .eq(Notification::getSubType, "PLAN_ADJUST").eq(Notification::getBizId, planId)) == 0) {
            throw BizException.forbidden();
        }
        StudyPlan plan = planMapper.selectById(planId);
        if (plan == null) throw BizException.forbidden();
        List<Long> clazzIds = classMembers.selectList(new LambdaQueryWrapper<ClassMember>()
                .eq(ClassMember::getStudentId, plan.getStudentId()).eq(ClassMember::getJoinStatus, 1))
                .stream().map(ClassMember::getClazzId).toList();
        if (clazzIds.isEmpty()) throw BizException.forbidden();
        Clazz clazz = classes.selectList(new LambdaQueryWrapper<Clazz>()
                .in(Clazz::getId, clazzIds).eq(Clazz::getTeacherId, teacherId)
                .isNull(Clazz::getDeletedAt).eq(Clazz::getStatus, 1).orderByAsc(Clazz::getId))
                .stream().findFirst().orElseThrow(BizException::forbidden);
        return new AdjustmentTarget(clazz.getId(), plan.getStudentId(), planId);
    }

    /** 历史方案也可阅读卡片，内容只取本人已确认、未删除的错题。 */
    public ReviewCard reviewCard(Long studentId, Long taskId) {
        PlanTask task = requireOwnTask(studentId, taskId);
        if (!"REVIEW".equals(task.getTaskType())) throw BizException.badRequest("该任务不是复习任务");
        KnowledgePoint kp = catalog.kpMap(List.of(task.getKpId())).get(task.getKpId());
        if (kp == null) throw BizException.badRequest("知识点已不存在");
        var examples = wrongQuestions.selectList(new LambdaQueryWrapper<WrongQuestion>()
                .eq(WrongQuestion::getStudentId, studentId)
                .eq(WrongQuestion::getRecognizeStatus, 1)
                .isNull(WrongQuestion::getDeletedAt)
                .in(WrongQuestion::getKpId, catalog.subtreeIds(kp))
                .orderByDesc(WrongQuestion::getFirstAt, WrongQuestion::getId)
                .last("LIMIT 3")).stream().map(w -> wrongBook.detail(studentId, w.getId())).toList();
        return new ReviewCard(taskId, task.getPlanId(), kp.getId(), kp.getName(),
                catalog.chapterOf(kp), examples);
    }

    // ------------------------------------------------------------------ 内部

    public PlanView view(StudyPlan plan) {
        List<PlanTask> tasks = tasksOf(plan.getId());
        Set<Long> checkedToday = tasks.isEmpty() ? Set.of() : checkinMapper.selectList(new LambdaQueryWrapper<PlanCheckin>()
                        .in(PlanCheckin::getTaskId, tasks.stream().map(PlanTask::getId).toList())
                        .eq(PlanCheckin::getCheckinDate, today()))
                .stream().map(PlanCheckin::getTaskId).collect(Collectors.toSet());
        Map<Long, Boolean> flags = new HashMap<>();
        checkedToday.forEach(id -> flags.put(id, true));
        return toView(plan, tasks, flags);
    }

    private PlanView toView(StudyPlan plan, List<PlanTask> tasks, Map<Long, Boolean> checkedToday) {
        Map<Long, KnowledgePoint> kps = catalog.kpMap(tasks.stream().map(PlanTask::getKpId).distinct().toList());
        Map<Long, Subject> subjects = catalog.subjectMap();
        List<TaskView> views = tasks.stream()
                .sorted(Comparator.comparing(PlanTask::getPlanDate).thenComparing(t -> t.getSeqNo() == null ? 0 : t.getSeqNo()))
                .map(t -> {
                    KnowledgePoint kp = kps.get(t.getKpId());
                    Long subjectId = kp == null ? null : kp.getSubjectId();
                    return new TaskView(t.getId(), t.getPlanDate(), t.getSeqNo() == null ? 0 : t.getSeqNo(), t.getKpId(),
                            kp == null ? null : kp.getName(), subjectId, WrongBookService.subjectName(subjects, subjectId),
                            t.getTaskType(), t.getQuestionCnt(), t.getDoneCnt() == null ? 0 : t.getDoneCnt(),
                            t.getStatus() == null ? 0 : t.getStatus(), t.getIsDeferred() != null && t.getIsDeferred() == 1,
                            t.getId() != null && checkedToday.getOrDefault(t.getId(), false));
                })
                .toList();
        List<Long> deferredIds = parseIds(plan.getDeferredKps());
        Map<Long, KnowledgePoint> deferredKps = catalog.kpMap(deferredIds);
        List<KpRef> deferred = deferredIds.stream().filter(deferredKps::containsKey)
                .map(id -> new KpRef(id, deferredKps.get(id).getName())).toList();
        LocalDate start = tasks.stream().map(PlanTask::getPlanDate).min(LocalDate::compareTo).orElse(null);
        LocalDate end = tasks.stream().map(PlanTask::getPlanDate).max(LocalDate::compareTo).orElse(null);
        int completed = (int) tasks.stream().filter(t -> t.getStatus() != null && t.getStatus() == 2).count();
        int qTotal = tasks.stream().mapToInt(PlanTask::getQuestionCnt).sum();
        int qDone = tasks.stream().mapToInt(t -> Math.min(t.getDoneCnt() == null ? 0 : t.getDoneCnt(), t.getQuestionCnt())).sum();
        return new PlanView(plan.getId(), plan.getPeriod(), start, end, plan.getGoal(),
                plan.getDailyMin() == null ? DEFAULT_MINUTES : plan.getDailyMin(), plan.getCreatorType(), plan.getStatus(),
                plan.getStatus() == null ? "预览" : statusText(plan.getStatus()), deferred,
                deferred.isEmpty() ? null : "弱项较多，" + deferred.size() + " 个知识点将排入下周",
                plan.getAdjustRequest(), tasks.size(), completed, completionRate(tasks), qTotal, qDone, today(), views,
                plan.getCreateTime(), plan.getAdjustReply(), plan.getAdjustRequestedAt(), plan.getAdjustRepliedAt());
    }

    /** 按任务日期给学生发学习提醒（每天 18:00，有任务的日子各一条） */
    private void scheduleReminders(Long studentId, StudyPlan plan, List<PlanTask> tasks) {
        Map<LocalDate, Long> perDay = tasks.stream()
                .collect(Collectors.groupingBy(PlanTask::getPlanDate, LinkedHashMap::new, Collectors.counting()));
        LocalDateTime now = LocalDateTime.now(clock);
        perDay.forEach((date, count) -> {
            LocalDateTime at = date.atTime(REMIND_AT);
            if (at.isBefore(now)) {
                at = now; // 当天已过 18:00：立即提醒
            }
            Notification n = new Notification();
            n.setReceiverId(studentId);
            n.setType("REMIND");
            n.setSubType("PLAN");
            n.setTitle("今天的学习计划");
            n.setContent("今天有 " + count + " 个学习任务，完成后记得打卡。");
            n.setBizId(plan.getId());
            n.setRemindAt(at);
            n.setReadFlag(0);
            n.setCreateTime(now);
            notificationMapper.insert(n);
        });
    }

    /** 结束方案（完成或放弃），并撤回尚未到点、未读的学习提醒 */
    private void end(StudyPlan plan, int status) {
        planMapper.update(null, new LambdaUpdateWrapper<StudyPlan>()
                .eq(StudyPlan::getId, plan.getId())
                .set(StudyPlan::getStatus, status));
        notificationMapper.delete(new LambdaQueryWrapper<Notification>()
                .eq(Notification::getReceiverId, plan.getStudentId())
                .eq(Notification::getType, "REMIND")
                .eq(Notification::getSubType, "PLAN")
                .eq(Notification::getBizId, plan.getId())
                .eq(Notification::getReadFlag, 0)
                .gt(Notification::getRemindAt, LocalDateTime.now(clock)));
    }

    public StudyPlan activePlan(Long studentId) {
        return planMapper.selectOne(new LambdaQueryWrapper<StudyPlan>()
                .eq(StudyPlan::getStudentId, studentId)
                .eq(StudyPlan::getStatus, ACTIVE)
                .orderByDesc(StudyPlan::getId)
                .last("LIMIT 1"));
    }

    private StudyPlan requireOwn(Long studentId, Long planId) {
        StudyPlan plan = planId == null ? null : planMapper.selectById(planId);
        if (plan == null || !plan.getStudentId().equals(studentId)) {
            throw BizException.forbidden();
        }
        return plan;
    }

    private PlanTask requireOwnTask(Long studentId, Long taskId) {
        PlanTask task = taskId == null ? null : taskMapper.selectById(taskId);
        if (task == null) {
            throw BizException.forbidden();
        }
        requireOwn(studentId, task.getPlanId());
        return task;
    }

    private List<PlanTask> tasksOf(Long planId) {
        return taskMapper.selectList(new LambdaQueryWrapper<PlanTask>()
                .eq(PlanTask::getPlanId, planId)
                .orderByAsc(PlanTask::getPlanDate, PlanTask::getSeqNo));
    }

    /** 锁住学生的用户行：同一学生并发保存方案时排队，避免出现两个进行中的方案 */
    private void lockStudent(Long studentId) {
        userMapper.selectOne(new LambdaQueryWrapper<User>().eq(User::getId, studentId).last("FOR UPDATE"));
    }

    private LocalDate today() {
        return LocalDate.now(clock);
    }

    static String periodLabel(LocalDate date) {
        return String.format("%d-W%02d", date.get(IsoFields.WEEK_BASED_YEAR), date.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR));
    }

    static BigDecimal completionRate(List<PlanTask> tasks) {
        if (tasks.isEmpty()) {
            return BigDecimal.ZERO.setScale(2);
        }
        long done = tasks.stream().filter(t -> t.getStatus() != null && t.getStatus() == 2).count();
        return BigDecimal.valueOf(done * 100).divide(BigDecimal.valueOf(tasks.size()), 2, RoundingMode.HALF_UP);
    }

    static String statusText(Integer status) {
        if (status == null) return "预览";
        return switch (status) {
            case ACTIVE -> "进行中";
            case COMPLETED -> "已完成";
            default -> "已放弃";
        };
    }

    private static String joinIds(List<KnowledgePoint> kps) {
        return kps.isEmpty() ? null : Texts.truncate(kps.stream().map(k -> String.valueOf(k.getId())).collect(Collectors.joining(",")), 255);
    }

    private static List<Long> parseIds(String s) {
        if (s == null || s.isBlank()) {
            return List.of();
        }
        return Arrays.stream(s.split(",")).map(String::trim).filter(x -> x.matches("\\d+")).map(Long::valueOf).toList();
    }
}
