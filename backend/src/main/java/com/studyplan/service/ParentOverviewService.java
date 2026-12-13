package com.studyplan.service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.studyplan.dto.AnalysisDtos.KnowledgePointStat;
import com.studyplan.dto.AnalysisDtos.ReportView;
import com.studyplan.dto.AnalysisDtos.WeaknessReport;
import com.studyplan.dto.ParentHomeDtos.ChildOverview;
import com.studyplan.dto.ParentHomeDtos.PlanBrief;
import com.studyplan.dto.ParentHomeDtos.ReportBrief;
import com.studyplan.dto.ParentHomeDtos.WeakBrief;
import com.studyplan.dto.PlanDtos.PlanView;
import com.studyplan.entity.FamilyBinding;
import com.studyplan.entity.StudentProfile;
import com.studyplan.entity.User;
import com.studyplan.mapper.FamilyBindingMapper;
import com.studyplan.mapper.StudentProfileMapper;
import com.studyplan.mapper.UserMapper;
import com.studyplan.service.ParentAccessService.Scope;

/**
 * 家长首页概况（UC-P-03 / UC-P-04）：一次请求返回每个已绑定孩子的
 * 「进行中方案完成度 + 薄弱点 + 最近周报」，省掉首页逐个孩子点进去才能看到的情况。
 * <p>每一项都单独按孩子的可见范围（UC-C-07）判断，未授权的部分返回 null，不泄露也不报错。</p>
 */
@Service
public class ParentOverviewService {

    /** 首页最多展示的薄弱点个数，只用于取"最薄弱的一个"与其掌握度 */
    private static final int TOP_WEAK = 3;

    private final FamilyBindingMapper bindingMapper;
    private final UserMapper userMapper;
    private final StudentProfileMapper profileMapper;
    private final PlanService planService;
    private final AnalysisService analysisService;
    private final ReportService reportService;
    private final ParentAccessService access;

    public ParentOverviewService(FamilyBindingMapper bindingMapper, UserMapper userMapper,
                                 StudentProfileMapper profileMapper, PlanService planService,
                                 AnalysisService analysisService, ReportService reportService,
                                 ParentAccessService access) {
        this.bindingMapper = bindingMapper;
        this.userMapper = userMapper;
        this.profileMapper = profileMapper;
        this.planService = planService;
        this.analysisService = analysisService;
        this.reportService = reportService;
        this.access = access;
    }

    public List<ChildOverview> overview(Long parentId) {
        List<FamilyBinding> bindings = bindingMapper.selectList(new LambdaQueryWrapper<FamilyBinding>()
                .eq(FamilyBinding::getParentId, parentId)
                .eq(FamilyBinding::getStatus, "BOUND")
                .orderByAsc(FamilyBinding::getId));
        if (bindings.isEmpty()) {
            return List.of();
        }
        List<Long> ids = bindings.stream().map(FamilyBinding::getStudentId).toList();
        Map<Long, User> users = userMapper.selectBatchIds(ids).stream()
                .filter(u -> u.getDeletedAt() == null)
                .collect(Collectors.toMap(User::getId, Function.identity()));
        Map<Long, StudentProfile> profiles = profileMapper.selectList(new LambdaQueryWrapper<StudentProfile>()
                        .in(StudentProfile::getUserId, ids)).stream()
                .collect(Collectors.toMap(StudentProfile::getUserId, Function.identity()));

        List<ChildOverview> out = new ArrayList<>();
        for (FamilyBinding b : bindings) {
            User u = users.get(b.getStudentId());
            if (u == null) {
                continue;
            }
            Long sid = b.getStudentId();
            StudentProfile p = profiles.get(sid);
            out.add(new ChildOverview(sid, u.getNickname(),
                    p == null ? null : p.getRealName(),
                    p == null ? null : p.getGrade(),
                    b.getRelation(),
                    access.canViewChild(parentId, sid, Scope.plan) ? planBrief(sid) : null,
                    access.canViewChild(parentId, sid, Scope.report) ? weakBrief(sid) : null,
                    access.canViewChild(parentId, sid, Scope.report) ? latestReport(sid) : null));
        }
        out.sort(Comparator.comparing(ChildOverview::studentId));
        return out;
    }

    private PlanBrief planBrief(Long studentId) {
        PlanView plan = planService.current(studentId);
        if (plan == null) {
            return null;
        }
        return new PlanBrief(plan.period(), plan.goal(), plan.completedTasks(), plan.totalTasks(),
                plan.completionRate(), plan.statusText(), plan.deferredMessage(), plan.adjustRequest());
    }

    private WeakBrief weakBrief(Long studentId) {
        WeaknessReport report = analysisService.analyze(studentId, AnalysisService.Period.ALL, TOP_WEAK);
        if (!report.hasData()) {
            return null;
        }
        int count = (int) report.knowledgePoints().stream().filter(KnowledgePointStat::weak).count();
        KnowledgePointStat top = report.weakPoints().isEmpty() ? null : report.weakPoints().get(0);
        return new WeakBrief(count, top == null ? null : top.kpName(), top == null ? null : top.mastery());
    }

    private ReportBrief latestReport(Long studentId) {
        List<ReportView> reports = reportService.list(studentId);
        if (reports.isEmpty()) {
            return null;
        }
        ReportView r = reports.get(0);
        return new ReportBrief(r.id(), r.generatedAt(), r.wrongTotal(), r.correctRate(), r.planRate());
    }
}
