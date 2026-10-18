package com.studyplan.service;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;

import com.studyplan.common.Csv;
import com.studyplan.dto.AnalysisDtos.KnowledgePointStat;
import com.studyplan.dto.AnalysisDtos.WeaknessReport;
import com.studyplan.dto.TeacherAnalyticsDtos.ClassAnalysis;
import com.studyplan.dto.TeacherAnalyticsDtos.ClassKpStat;
import com.studyplan.dto.TeacherAnalyticsDtos.ClassWrongItem;
import com.studyplan.dto.TeacherAnalyticsDtos.FrequentWrong;
import com.studyplan.entity.ClassMember;
import com.studyplan.entity.Clazz;
import com.studyplan.service.ClassService.StudentInfo;

/**
 * 教学数据导出（UC-T-13）：班级学情与班级错题导出为 CSV（Excel 可直接打开）；PDF 由前端学情页"打印 / 另存为 PDF"生成。
 * 数字与页面上的班级学情（UC-T-04）、学生个人学情（UC-T-05）同一套计算，只统计本班学科。
 */
@Service
public class TeacherExportService {

    private static final Map<String, String> PERIOD = Map.of("WEEK", "本周", "MONTH", "本月", "ALL", "全部");
    private static final Map<String, String> TYPE = Map.of("CHOICE", "单选", "MULTI", "多选", "FILL", "填空", "SUBJECTIVE", "主观");
    private static final String[] MASTERY = { "未掌握", "复习中", "已掌握" };

    private final TeacherAnalyticsService analytics;
    private final AnalysisService analysis;
    private final ClassService classService;
    private final Clock clock;

    public TeacherExportService(TeacherAnalyticsService analytics, AnalysisService analysis, ClassService classService,
                                Clock clock) {
        this.analytics = analytics;
        this.analysis = analysis;
        this.classService = classService;
        this.clock = clock;
    }

    public record Export(String filename, byte[] bytes) {
    }

    /** 班级学情：概况、提示、薄弱知识点、高频错题、每个学生、提升建议 */
    public Export classAnalysis(Long teacherId, Long clazzId, AnalysisService.Period period) {
        ClassAnalysis a = analytics.classAnalysis(teacherId, clazzId, period, 50);
        Clazz c = classService.requireOwned(teacherId, clazzId);
        AnalysisService.Range range = analysis.rangeOf(period);
        List<Long> ids = classService.approvedMembers(c.getId()).stream().map(ClassMember::getStudentId).toList();
        Map<Long, StudentInfo> students = classService.students(ids);

        Csv csv = new Csv();
        csv.row("班级学情报告");
        csv.row("班级", a.className());
        csv.row("学科", a.subjectName() == null ? "未设置" : a.subjectName());
        csv.row("统计周期", PERIOD.getOrDefault(a.period(), a.period()),
                (a.from() == null ? "最早" : a.from().toString()) + " 至 " + a.to());
        csv.row("统计时间", a.generatedAt());
        csv.row("班级人数", a.memberCount());
        csv.row("有学习记录的学生", a.activeStudentCount());
        csv.row("新增错题", a.wrongTotal());
        csv.row("作答题数", a.answeredTotal());
        csv.row("正确率(%)", a.correctRate());
        for (String n : a.notices()) {
            csv.row("提示", n);
        }

        csv.blank().row("薄弱知识点");
        csv.row("知识点", "章节", "列为弱项的学生数", "答错过的学生数", "全班累计答错", "平均掌握度");
        for (ClassKpStat k : a.weakPoints()) {
            csv.row(k.kpName(), k.chapter(), k.weakStudentCount(), k.wrongStudentCount(), k.errorCount(), k.avgMastery());
        }

        csv.blank().row("高频错题");
        csv.row("题干", "题型", "知识点", "做错的学生数", "累计答错");
        for (FrequentWrong f : a.frequentWrongs()) {
            csv.row(f.stem(), TYPE.getOrDefault(f.questionType(), f.questionType()), f.kpName(), f.studentCount(), f.errorCount());
        }

        csv.blank().row("学生");
        csv.row("姓名", "学号", "新增错题", "作答题数", "正确率(%)", "弱项知识点");
        for (Long id : ids) {
            StudentInfo s = students.get(id);
            WeaknessReport r = analysis.analyze(id, range, Integer.MAX_VALUE, c.getSubjectId());
            csv.row(s == null ? null : s.displayName(), s == null ? null : s.studentNo(), r.wrongTotal(), r.answeredTotal(),
                    r.correctRate(), r.weakPoints().stream().map(KnowledgePointStat::kpName).collect(Collectors.joining("、")));
        }

        csv.blank().row("提升建议");
        for (String s : a.suggestions()) {
            csv.row(s);
        }
        return new Export(c.getName() + "-班级学情-" + PERIOD.getOrDefault(a.period(), a.period()) + "-" + today() + ".csv",
                csv.toBytes());
    }

    /** 班级错题：与班级错题集合同样的筛选；超过 1 万条 400 EXPORT_TOO_LARGE */
    public Export classWrong(Long teacherId, Long clazzId, Long studentId, Long questionId, Long kpId,
                             LocalDate from, LocalDate to) {
        Clazz c = classService.requireOwned(teacherId, clazzId);
        List<ClassWrongItem> items = analytics.classWrongExport(teacherId, clazzId, studentId, questionId, kpId, from, to);
        Csv csv = new Csv();
        csv.row("学生", "学科", "题型", "知识点", "章节", "题干", "当时的答案", "正确答案", "错因", "错的次数", "掌握情况", "来源", "录入时间");
        for (ClassWrongItem w : items) {
            csv.row(w.studentName(), w.subjectName(), TYPE.getOrDefault(w.questionType(), w.questionType()), w.kpName(),
                    w.chapter(), w.stem(), w.myAnswer(), w.correctAnswer(), w.wrongReason(), w.repeatCount(),
                    w.masteryStatus() >= 0 && w.masteryStatus() < MASTERY.length ? MASTERY[w.masteryStatus()] : null,
                    source(w.source()), w.firstAt());
        }
        return new Export(c.getName() + "-班级错题-" + today() + ".csv", csv.toBytes());
    }

    private static String source(String s) {
        if (s == null) {
            return null;
        }
        return switch (s) {
            case "PHOTO" -> "拍照录入";
            case "MANUAL" -> "手动录入";
            case "EXAM" -> "做题答错";
            default -> s;
        };
    }

    private String today() {
        return LocalDate.now(clock).toString().replace("-", "");
    }
}
