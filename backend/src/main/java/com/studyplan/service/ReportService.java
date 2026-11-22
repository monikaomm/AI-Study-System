package com.studyplan.service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.dao.DuplicateKeyException;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.studyplan.common.BizException;
import com.studyplan.dto.AnalysisDtos.ReportView;
import com.studyplan.dto.AnalysisDtos.WeakSnapshotItem;
import com.studyplan.dto.AnalysisDtos.WeeklyCommentView;
import com.studyplan.dto.AnalysisDtos.WeaknessReport;
import com.studyplan.entity.FamilyBinding;
import com.studyplan.entity.Notification;
import com.studyplan.entity.Report;
import com.studyplan.entity.User;
import com.studyplan.mapper.FamilyBindingMapper;
import com.studyplan.mapper.NotificationMapper;
import com.studyplan.mapper.ReportMapper;
import com.studyplan.mapper.UserMapper;

/**
 * 学情报告（report 表）：把某一时刻的弱项分析结果存档，供学生回看、家长查看周报（UC-P-04）。
 * 每周一 08:00 由 WeeklyReportJob 为所有学生生成上周周报，并通知已绑定的家长。
 */
@Service
public class ReportService {

    private static final Logger log = LoggerFactory.getLogger(ReportService.class);
    private static final int SNAPSHOT_TOP = 5;

    private final ReportMapper reportMapper;
    private final UserMapper userMapper;
    private final FamilyBindingMapper bindingMapper;
    private final NotificationMapper notificationMapper;
    private final AnalysisService analysis;
    private final PlanService planService;
    private final ParentAccessService parentAccess;
    private final ObjectMapper objectMapper;
    private final Clock clock;
    private final TransactionTemplate transactions;

    public ReportService(ReportMapper reportMapper, UserMapper userMapper, FamilyBindingMapper bindingMapper,
                         NotificationMapper notificationMapper, AnalysisService analysis, PlanService planService,
                         ParentAccessService parentAccess, ObjectMapper objectMapper, Clock clock,
                         TransactionTemplate transactions) {
        this.reportMapper = reportMapper;
        this.userMapper = userMapper;
        this.bindingMapper = bindingMapper;
        this.notificationMapper = notificationMapper;
        this.analysis = analysis;
        this.planService = planService;
        this.parentAccess = parentAccess;
        this.objectMapper = objectMapper;
        this.clock = clock;
        this.transactions = transactions;
    }

    @Transactional
    public ReportView generate(Long studentId, AnalysisService.Range range) {
        return generate(studentId, range, null);
    }

    private ReportView generate(Long studentId, AnalysisService.Range range, String scheduledKey) {
        WeaknessReport w = analysis.analyze(studentId, range, SNAPSHOT_TOP);
        List<WeakSnapshotItem> snapshot = w.weakPoints().stream()
                .map(s -> new WeakSnapshotItem(s.kpId(), s.kpName(), s.errorCount(), s.mastery())).toList();
        Report r = new Report();
        r.setOwnerId(studentId);
        r.setType("PERSONAL");
        r.setPeriod(range.label());
        r.setPeriodStart(range.from());
        r.setPeriodEnd(range.to() == null ? LocalDateTime.now(clock) : range.to());
        r.setScheduledKey(scheduledKey);
        r.setErrorTotal(w.errorTotal());
        r.setWrongTotal(w.wrongTotal());
        r.setTotalCnt(w.answeredTotal());
        r.setCorrectRate(w.correctRate());
        r.setWeakSnapshot(toJson(snapshot));
        r.setSuggestion(w.hasData() ? w.suggestion() : "本周期无新增学习记录");
        r.setPlanRate(scheduledKey == null ? planService.activeCompletionRate(studentId)
                : planService.completionRateInRange(studentId, range));
        r.setGeneratedAt(LocalDateTime.now(clock));
        reportMapper.insert(r);
        return toView(r);
    }

    public List<ReportView> list(Long studentId) {
        return reportMapper.selectList(new LambdaQueryWrapper<Report>()
                        .eq(Report::getOwnerId, studentId)
                        .eq(Report::getType, "PERSONAL")
                        .orderByDesc(Report::getGeneratedAt, Report::getId)
                        .last("LIMIT 20"))
                .stream().map(this::toView).toList();
    }

    public ReportView get(Long studentId, Long reportId) {
        return toView(requirePersonalReport(studentId, reportId));
    }

    /**
     * 按报告 id 反查所属学生（家长端消息深链用：通知里只有 reportId，需要知道是哪个孩子的周报）。
     * 不存在或不是个人报告时返回 null，由调用方再做绑定与可见范围校验，避免泄露报告是否存在。
     */
    public Long ownerOf(Long reportId) {
        Report r = reportId == null ? null : reportMapper.selectById(reportId);
        return r == null || !"PERSONAL".equals(r.getType()) ? null : r.getOwnerId();
    }

    public List<WeeklyCommentView> weeklyComments(Long teacherId, Long studentId) {
        return reportMapper.selectList(new LambdaQueryWrapper<Report>()
                        .eq(Report::getOwnerId, studentId).eq(Report::getType, "PERSONAL")
                        .eq(Report::getPeriod, "WEEK")
                        .orderByDesc(Report::getGeneratedAt, Report::getId).last("LIMIT 20"))
                .stream().map(r -> commentView(teacherId, r)).toList();
    }

    @Transactional
    public WeeklyCommentView saveWeeklyComment(Long teacherId, Long studentId, Long reportId, String content) {
        Report r = requirePersonalReport(studentId, reportId);
        if (!"WEEK".equals(r.getPeriod())) {
            throw BizException.forbidden();
        }
        String trimmed = content.trim();
        if (teacherId.equals(r.getTeacherCommentAuthorId()) && trimmed.equals(r.getTeacherComment())) {
            return commentView(teacherId, r);
        }
        int updated = reportMapper.update(null, new LambdaUpdateWrapper<Report>()
                .eq(Report::getId, reportId)
                .and(w -> w.eq(Report::getTeacherCommentAuthorId, teacherId)
                        .or(blank -> blank.isNull(Report::getTeacherCommentAuthorId)
                                .and(text -> text.isNull(Report::getTeacherComment).or().eq(Report::getTeacherComment, ""))))
                .set(Report::getTeacherComment, trimmed)
                .set(Report::getTeacherCommentAuthorId, teacherId));
        if (updated == 0) {
            throw BizException.conflict("COMMENT_ALREADY_WRITTEN", "这份周报已有评语，只能由原作者修改", null);
        }
        r.setTeacherComment(trimmed);
        r.setTeacherCommentAuthorId(teacherId);
        return commentView(teacherId, r);
    }

    private Report requirePersonalReport(Long studentId, Long reportId) {
        Report r = reportId == null ? null : reportMapper.selectById(reportId);
        if (r == null || !"PERSONAL".equals(r.getType()) || !r.getOwnerId().equals(studentId)) {
            throw BizException.forbidden();
        }
        return r;
    }

    private WeeklyCommentView commentView(Long teacherId, Report r) {
        boolean own = teacherId.equals(r.getTeacherCommentAuthorId());
        boolean empty = r.getTeacherCommentAuthorId() == null
                && (r.getTeacherComment() == null || r.getTeacherComment().isEmpty());
        return new WeeklyCommentView(r.getId(), r.getGeneratedAt(), r.getPeriodStart(), r.getPeriodEnd(),
                own ? r.getTeacherComment() : null, own || empty);
    }

    /** 为所有正常状态的学生生成上周周报，并给已绑定的家长发通知；单个学生失败不影响其他人 */
    public int generateWeeklyForAll() {
        AnalysisService.Range lastWeek = analysis.lastWeek();
        List<User> students = userMapper.selectList(new LambdaQueryWrapper<User>()
                .eq(User::getRole, "STUDENT")
                .eq(User::getStatus, 1)
                .isNull(User::getDeletedAt));
        int ok = 0;
        for (User s : students) {
            try {
                String key = lastWeek.from().toLocalDate().toString();
                Boolean generated = transactions.execute(status -> {
                    // 锁住学生行，串行化同一学生的定时生成与通知。
                    userMapper.selectOne(new LambdaQueryWrapper<User>().eq(User::getId, s.getId()).last("FOR UPDATE"));
                    if (reportMapper.selectCount(new LambdaQueryWrapper<Report>()
                            .eq(Report::getOwnerId, s.getId()).eq(Report::getType, "PERSONAL")
                            .eq(Report::getScheduledKey, key)) > 0) return false;
                    ReportView report = generate(s.getId(), lastWeek, key);
                    notifyParents(s, report);
                    return true;
                });
                if (Boolean.TRUE.equals(generated)) ok++;
            } catch (DuplicateKeyException e) {
                log.debug("学生 {} 的该周周报已由另一任务生成", s.getId());
            } catch (RuntimeException e) {
                log.warn("生成学生 {} 的周报失败", s.getId(), e);
            }
        }
        return ok;
    }

    private void notifyParents(User student, ReportView report) {
        List<FamilyBinding> bindings = bindingMapper.selectList(new LambdaQueryWrapper<FamilyBinding>()
                .eq(FamilyBinding::getStudentId, student.getId())
                .eq(FamilyBinding::getStatus, "BOUND"));
        LocalDateTime now = LocalDateTime.now(clock);
        String name = student.getNickname() == null ? "孩子" : student.getNickname();
        String weak = report.weakSnapshot().isEmpty() ? "暂无明显弱项" : "薄弱点：" + report.weakSnapshot().get(0).kpName();
        for (FamilyBinding b : bindings) {
            if (!parentAccess.canViewChild(b.getParentId(), student.getId(), ParentAccessService.Scope.report)) {
                continue;
            }
            Notification n = new Notification();
            n.setReceiverId(b.getParentId());
            n.setType("WEEKLY");
            n.setTitle(name + "的学情周报已生成");
            n.setContent("上周新增错题 " + report.wrongTotal() + " 道，" + weak + "。");
            n.setBizId(report.id());
            n.setReadFlag(0);
            n.setCreateTime(now);
            notificationMapper.insert(n);
        }
    }

    private ReportView toView(Report r) {
        return new ReportView(r.getId(), r.getType(), r.getPeriod(), r.getWrongTotal(), r.getTotalCnt(),
                r.getCorrectRate(), parseSnapshot(r.getWeakSnapshot()), r.getSuggestion(), r.getTeacherComment(),
                r.getPlanRate(), r.getGeneratedAt(), r.getPeriodStart(), r.getPeriodEnd(), r.getErrorTotal());
    }

    private String toJson(Object o) {
        try {
            return objectMapper.writeValueAsString(o);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private List<WeakSnapshotItem> parseSnapshot(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<List<WeakSnapshotItem>>() { });
        } catch (Exception e) {
            return List.of();
        }
    }
}
