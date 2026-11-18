package com.studyplan.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.studyplan.common.BizException;
import com.studyplan.common.PageResult;
import com.studyplan.config.AppProperties;
import com.studyplan.dto.AnalysisDtos.KnowledgePointStat;
import com.studyplan.dto.AnalysisDtos.WeaknessReport;
import com.studyplan.dto.TeacherAnalyticsDtos.ClassAnalysis;
import com.studyplan.dto.TeacherAnalyticsDtos.ClassKpStat;
import com.studyplan.dto.TeacherAnalyticsDtos.ClassWrongItem;
import com.studyplan.dto.TeacherAnalyticsDtos.FrequentWrong;
import com.studyplan.dto.TeacherAnalyticsDtos.StudentAnalysis;
import com.studyplan.entity.ClassMember;
import com.studyplan.entity.Clazz;
import com.studyplan.entity.KnowledgePoint;
import com.studyplan.entity.Paper;
import com.studyplan.entity.Subject;
import com.studyplan.entity.WrongQuestion;
import com.studyplan.mapper.ClassMemberMapper;
import com.studyplan.mapper.PaperMapper;
import com.studyplan.mapper.WrongQuestionMapper;
import com.studyplan.service.ClassService.StudentInfo;

/**
 * 教师看学情（UC-T-03 / 04 / 05）。
 * <ul>
 *   <li>只统计本班已通过的成员（加入班级即视为对任课教师授权；家长侧的可见范围设置不影响教师）；</li>
 *   <li>班级设了学科时只看该学科的错题与作答；</li>
 *   <li>每个学生的弱项都由 {@link AnalysisService} 计算，与学生自己、家长周报用的是同一套公式，不另起一套统计；</li>
 *   <li>班级学情按 (班级, 周期, TOP N) 缓存，最长 5 分钟（UC-T-04 业务规则）；个人学情与错题列表是单个学生 / 分页查询，实时算；</li>
 *   <li>不是本人的班级、不是本班学生：与不存在一样返回 403（S6）。</li>
 * </ul>
 */
@Service
public class TeacherAnalyticsService {

    /** 导出上限（UC-T-04 E4：超过 1 万行提示缩小范围） */
    public static final int EXPORT_MAX_ROWS = 10_000;

    static final int MIN_SAMPLE = 3;
    private static final int KP_TOP = 10;

    private final ClassService classService;
    @org.springframework.beans.factory.annotation.Autowired
    private com.studyplan.mapper.AnswerRecordMapper answerRecords;
    private final ClassMemberMapper memberMapper;
    private final WrongQuestionMapper wrongMapper;
    private final PaperMapper paperMapper;
    private final AnalysisService analysis;
    private final CatalogService catalog;
    private final AppProperties.Analysis cfg;
    private final Clock clock;

    private record Cached(ClassAnalysis value, LocalDateTime expiresAt) {
    }

    private final Map<String, Cached> cache = new ConcurrentHashMap<>();

    public TeacherAnalyticsService(ClassService classService, ClassMemberMapper memberMapper, WrongQuestionMapper wrongMapper,
                                   PaperMapper paperMapper, AnalysisService analysis, CatalogService catalog,
                                   AppProperties props, Clock clock) {
        this.classService = classService;
        this.memberMapper = memberMapper;
        this.wrongMapper = wrongMapper;
        this.paperMapper = paperMapper;
        this.analysis = analysis;
        this.catalog = catalog;
        this.cfg = props.getAnalysis();
        this.clock = clock;
    }

    // ------------------------------------------------------------------ UC-T-04 班级学情分析

    public ClassAnalysis classAnalysis(Long teacherId, Long clazzId, AnalysisService.Period period, int topN) {
        Clazz c = classService.requireOwned(teacherId, clazzId);
        String key = c.getId() + "|" + period + "|" + topN;
        LocalDateTime now = LocalDateTime.now(clock);
        if (cfg.getClassCacheSeconds() <= 0) {
            return computeClassAnalysis(c, period, topN, now);
        }
        Cached hit = cache.get(key);
        if (hit != null && now.isBefore(hit.expiresAt())) {
            return hit.value();
        }
        ClassAnalysis fresh = computeClassAnalysis(c, period, topN, now);
        cache.put(key, new Cached(fresh, now.plusSeconds(cfg.getClassCacheSeconds())));
        return fresh;
    }

    private ClassAnalysis computeClassAnalysis(Clazz c, AnalysisService.Period period, int topN, LocalDateTime now) {
        AnalysisService.Range range = analysis.rangeOf(period);
        List<ClassMember> members = classService.approvedMembers(c.getId());
        Subject subject = c.getSubjectId() == null ? null : catalog.subjectMap().get(c.getSubjectId());
        List<String> notices = new ArrayList<>();
        LocalDate from = range.from() == null ? null : range.from().toLocalDate();
        LocalDate to = now.toLocalDate();

        if (members.isEmpty()) {
            notices.add("班级还没有学生：把邀请码发给学生，通过申请后这里才有数据。");
            return new ClassAnalysis(c.getId(), c.getName(), c.getSubjectId(), subject == null ? null : subject.getName(),
                    range.label(), from, to, 0, 0, true, false, 0, 0, null, List.of(), List.of(), List.of(), notices, now);
        }
        boolean small = members.size() < MIN_SAMPLE;
        if (small) {
            notices.add("班级只有 " + members.size() + " 名学生，样本不足，统计结果仅供参考。");
        }
        boolean hasHomework = paperMapper.selectCount(new LambdaQueryWrapper<Paper>()
                .eq(Paper::getType, "HOMEWORK")
                .eq(Paper::getClazzId, c.getId())
                .eq(Paper::getStatus, 1)
                .ge(range.from() != null, Paper::getPublishAt, range.from())) > 0;
        if (!hasHomework) {
            notices.add("这个周期没有布置作业，下面只基于学生的错题和自主练习统计。");
        }

        // 每个学生用同一套公式算一遍（只看本班学科），再按知识点汇总
        Map<Long, int[]> agg = new LinkedHashMap<>(); // kpId → [弱项学生数, 出错学生数, 累计答错]
        Map<Long, BigDecimal> masterySum = new HashMap<>();
        Map<Long, KnowledgePointStat> sample = new HashMap<>();
        int wrongTotal = 0;
        int answeredTotal = 0;
        double correctWeighted = 0;
        int active = 0;
        for (ClassMember m : members) {
            WeaknessReport r = analysis.analyze(m.getStudentId(), range, Integer.MAX_VALUE, c.getSubjectId());
            if (r.hasData()) {
                active++;
            }
            wrongTotal += r.wrongTotal();
            answeredTotal += r.answeredTotal();
            if (r.correctRate() != null) {
                correctWeighted += r.correctRate().doubleValue() * r.answeredTotal();
            }
            for (KnowledgePointStat s : r.knowledgePoints()) {
                if (s.errorCount() == 0) continue;
                int[] a = agg.computeIfAbsent(s.kpId(), k -> new int[3]);
                if (s.weak()) {
                    a[0]++;
                }
                a[1]++;
                a[2] += s.errorCount();
                masterySum.merge(s.kpId(), s.mastery(), BigDecimal::add);
                sample.putIfAbsent(s.kpId(), s);
            }
        }
        if (active == 0) {
            notices.add("这个周期全班都还没有错题和作答记录。");
        }

        List<ClassKpStat> weak = agg.entrySet().stream()
                .filter(e -> e.getValue()[0] > 0)
                .map(e -> {
                    KnowledgePointStat s = sample.get(e.getKey());
                    int[] a = e.getValue();
                    BigDecimal avg = masterySum.get(e.getKey()).divide(BigDecimal.valueOf(a[1]), 3, RoundingMode.HALF_UP);
                    return new ClassKpStat(s.kpId(), s.kpName(), s.chapter(), s.subjectId(), a[0], a[1], a[2], avg,
                            "「" + s.kpName() + "」有 " + a[0] + " 名学生是弱项，全班累计答错 " + a[2]
                                    + " 次：建议课上集中讲一次，再用这个知识点组卷练习");
                })
                .sorted(Comparator.comparing(ClassKpStat::weakStudentCount).reversed()
                        .thenComparing(Comparator.comparing(ClassKpStat::errorCount).reversed())
                        .thenComparing(ClassKpStat::avgMastery)
                        .thenComparing(ClassKpStat::kpId))
                .limit(KP_TOP)
                .toList();

        List<FrequentWrong> frequent = frequentWrongs(c, members, range, topN);
        List<String> suggestions = new ArrayList<>();
        weak.stream().limit(3).forEach(k -> suggestions.add(k.suggestion()));
        if (!frequent.isEmpty() && frequent.get(0).studentCount() >= 2) {
            FrequentWrong f = frequent.get(0);
            suggestions.add("错得最多的一道题（" + f.studentCount() + " 名学生做错，知识点「" + f.kpName() + "」）适合放进讲评。");
        }
        if (suggestions.isEmpty() && active > 0) {
            suggestions.add("这个周期全班没有达到弱项标准的知识点（同一知识点累计错 " + cfg.getWeakThreshold() + " 次），保持当前进度即可。");
        }
        BigDecimal correctRate = answeredTotal == 0 ? null
                : BigDecimal.valueOf(correctWeighted / answeredTotal).setScale(2, RoundingMode.HALF_UP);
        return new ClassAnalysis(c.getId(), c.getName(), c.getSubjectId(), subject == null ? null : subject.getName(),
                range.label(), from, to, members.size(), active, small, hasHomework, wrongTotal, answeredTotal, correctRate,
                weak, frequent, suggestions, notices, now);
    }

    /** 高频错题：只统计有原题的错题（拍照录入、没有对应题目的不在内），按做错的学生数、再按累计次数排序 */
    private List<FrequentWrong> frequentWrongs(Clazz c, List<ClassMember> members, AnalysisService.Range range, int topN) {
        List<WrongQuestion> rows = wrongMapper.selectList(confirmed(c, members.stream().map(ClassMember::getStudentId).toList())
                .isNotNull(WrongQuestion::getQuestionId));
        var attempts = answerRecords.selectList(new LambdaQueryWrapper<com.studyplan.entity.AnswerRecord>()
                .in(com.studyplan.entity.AnswerRecord::getStudentId, members.stream().map(ClassMember::getStudentId).toList())
                .eq(com.studyplan.entity.AnswerRecord::getIsCorrect, 0)
                .ne(com.studyplan.entity.AnswerRecord::getGradeStatus, 1));
        Map<Long, Integer> counts = new HashMap<>();
        for (WrongQuestion w : rows) {
            var matching = attempts.stream().filter(a -> Objects.equals(a.getStudentId(), w.getStudentId())
                    && Objects.equals(a.getQuestionId(), w.getQuestionId())
                    && a.getAnswer() != null && !a.getAnswer().isBlank()).toList();
            int errors = (int) matching.stream().filter(a -> a.getSubmitAt() != null
                    && (range.from() == null || !a.getSubmitAt().isBefore(range.from()))
                    && (range.to() == null || a.getSubmitAt().isBefore(range.to()))).count();
            if ((range.from() == null || !w.getFirstAt().isBefore(range.from()))
                    && (range.to() == null || w.getFirstAt().isBefore(range.to()))) {
                errors += Math.max(0, (w.getRepeatCount() == null ? 1 : w.getRepeatCount()) - matching.size());
            }
            if (errors > 0) counts.put(w.getId(), errors);
        }
        rows = rows.stream().filter(w -> counts.containsKey(w.getId())).toList();
        Map<Long, List<WrongQuestion>> byQuestion = rows.stream()
                .collect(Collectors.groupingBy(WrongQuestion::getQuestionId, LinkedHashMap::new, Collectors.toList()));
        Map<Long, KnowledgePoint> kps = catalog.kpMap(rows.stream().map(WrongQuestion::getKpId)
                .filter(Objects::nonNull).distinct().toList());
        return byQuestion.entrySet().stream()
                .map(e -> {
                    WrongQuestion w = e.getValue().get(0);
                    int students = (int) e.getValue().stream().map(WrongQuestion::getStudentId).distinct().count();
                    int errors = e.getValue().stream().mapToInt(x -> counts.get(x.getId())).sum();
                    KnowledgePoint kp = w.getKpId() == null ? null : kps.get(w.getKpId());
                    return new FrequentWrong(e.getKey(), w.getStemSnapshot(), w.getQuestionType(), w.getKpId(),
                            kp == null ? null : kp.getName(), students, errors);
                })
                .sorted(Comparator.comparing(FrequentWrong::studentCount).reversed()
                        .thenComparing(Comparator.comparing(FrequentWrong::errorCount).reversed())
                        .thenComparing(FrequentWrong::questionId))
                .limit(Math.max(topN, 0))
                .toList();
    }

    // ------------------------------------------------------------------ UC-T-03 班级错题集合

    public PageResult<ClassWrongItem> classWrongQuestions(Long teacherId, Long clazzId, Long studentId, Long questionId,
                                                          Long kpId, LocalDate from, LocalDate to, long page, long size) {
        LambdaQueryWrapper<WrongQuestion> q = classWrongQuery(teacherId, clazzId, studentId, questionId, kpId, from, to);
        if (q == null) {
            return new PageResult<>(List.of(), 0, page, size);
        }
        Page<WrongQuestion> p = wrongMapper.selectPage(new Page<>(page, size), q);
        return new PageResult<>(toItems(p.getRecords()), p.getTotal(), page, size);
    }

    /**
     * 班级错题导出（UC-T-13，UC-T-04 E4）：与「班级错题集合」同样的筛选，不分页；超过 {@value #EXPORT_MAX_ROWS} 行
     * 返回 400 EXPORT_TOO_LARGE（data 为实际行数），提示缩小范围。
     */
    public List<ClassWrongItem> classWrongExport(Long teacherId, Long clazzId, Long studentId, Long questionId,
                                                 Long kpId, LocalDate from, LocalDate to) {
        LambdaQueryWrapper<WrongQuestion> q = classWrongQuery(teacherId, clazzId, studentId, questionId, kpId, from, to);
        if (q == null) {
            return List.of();
        }
        long count = wrongMapper.selectCount(q);
        if (count > EXPORT_MAX_ROWS) {
            throw new BizException(HttpStatus.BAD_REQUEST, "EXPORT_TOO_LARGE",
                    "符合条件的错题有 " + count + " 条，一次最多导出 " + EXPORT_MAX_ROWS + " 条，请按学生、知识点或日期缩小范围", count);
        }
        return toItems(wrongMapper.selectList(q));
    }

    /** 班级错题的筛选条件（按录入时间倒序）；班里没有学生时返回 null */
    private LambdaQueryWrapper<WrongQuestion> classWrongQuery(Long teacherId, Long clazzId, Long studentId, Long questionId,
                                                              Long kpId, LocalDate from, LocalDate to) {
        Clazz c = classService.requireOwned(teacherId, clazzId);
        if (from != null && to != null && from.isAfter(to)) {
            throw BizException.badRequest("开始日期不能晚于结束日期");
        }
        List<Long> ids;
        if (studentId != null) {
            requireMember(c, studentId);
            ids = List.of(studentId);
        } else {
            ids = classService.approvedMembers(c.getId()).stream().map(ClassMember::getStudentId).toList();
        }
        if (ids.isEmpty()) {
            return null;
        }
        LambdaQueryWrapper<WrongQuestion> q = confirmed(c, ids)
                .eq(questionId != null, WrongQuestion::getQuestionId, questionId)
                .ge(from != null, WrongQuestion::getFirstAt, from == null ? null : from.atStartOfDay())
                .lt(to != null, WrongQuestion::getFirstAt, to == null ? null : to.plusDays(1).atStartOfDay());
        if (kpId != null) {
            KnowledgePoint kp = catalog.kpMap(List.of(kpId)).get(kpId);
            if (kp == null) {
                throw BizException.badRequest("知识点不存在");
            }
            q.in(WrongQuestion::getKpId, catalog.subtreeIds(kp));
        }
        return q.orderByDesc(WrongQuestion::getFirstAt).orderByDesc(WrongQuestion::getId);
    }

    private List<ClassWrongItem> toItems(List<WrongQuestion> rows) {
        Map<Long, StudentInfo> students = classService.students(rows.stream().map(WrongQuestion::getStudentId).toList());
        Map<Long, Subject> subjects = catalog.subjectMap();
        Map<Long, KnowledgePoint> kps = catalog.kpMap(rows.stream().map(WrongQuestion::getKpId)
                .filter(Objects::nonNull).distinct().toList());
        return rows.stream().map(w -> {
            StudentInfo s = students.get(w.getStudentId());
            KnowledgePoint kp = w.getKpId() == null ? null : kps.get(w.getKpId());
            return new ClassWrongItem(w.getId(), w.getStudentId(), s == null ? null : s.displayName(), w.getQuestionId(),
                    w.getStemSnapshot(), w.getQuestionType(), w.getSubjectId(),
                    WrongBookService.subjectName(subjects, w.getSubjectId()), w.getKpId(), kp == null ? null : kp.getName(),
                    w.getChapter(), w.getMyAnswer(), w.getCorrectAnswer(), w.getWrongReason(),
                    w.getRepeatCount() == null ? 1 : w.getRepeatCount(), w.getMasteryStatus() == null ? 0 : w.getMasteryStatus(),
                    w.getSource(), w.getFirstAt());
        }).toList();
    }

    // ------------------------------------------------------------------ UC-T-05 学生个人学情

    public StudentAnalysis studentAnalysis(Long teacherId, Long clazzId, Long studentId, AnalysisService.Period period) {
        Clazz c = classService.requireOwned(teacherId, clazzId);
        ClassMember m = requireMember(c, studentId);
        StudentInfo s = classService.students(List.of(studentId)).get(studentId);
        WeaknessReport r = analysis.analyze(studentId, analysis.rangeOf(period), KP_TOP, c.getSubjectId());
        long wrongCount = wrongMapper.selectCount(confirmed(c, List.of(studentId)));
        return new StudentAnalysis(studentId, s == null ? null : s.displayName(), s == null ? null : s.studentNo(),
                m.getJoinedAt(), (int) wrongCount, r);
    }

    public void requireStudentInClass(Long teacherId, Long clazzId, Long studentId) {
        requireMember(classService.requireOwned(teacherId, clazzId), studentId);
    }

    // ------------------------------------------------------------------ 内部

    /** 本班已通过的成员；否则与不存在同样 403（S6） */
    private ClassMember requireMember(Clazz c, Long studentId) {
        ClassMember m = studentId == null ? null : memberMapper.selectOne(new LambdaQueryWrapper<ClassMember>()
                .eq(ClassMember::getClazzId, c.getId())
                .eq(ClassMember::getStudentId, studentId)
                .eq(ClassMember::getJoinStatus, 1));
        if (m == null) {
            throw BizException.forbidden();
        }
        return m;
    }

    /** 这些学生已确认、未删除的错题，班级设了学科时只看该学科（与弱项分析口径一致） */
    private static LambdaQueryWrapper<WrongQuestion> confirmed(Clazz c, List<Long> studentIds) {
        return new LambdaQueryWrapper<WrongQuestion>()
                .in(WrongQuestion::getStudentId, studentIds)
                .eq(WrongQuestion::getRecognizeStatus, 1)
                .isNull(WrongQuestion::getDeletedAt)
                .eq(c.getSubjectId() != null, WrongQuestion::getSubjectId, c.getSubjectId());
    }
}
