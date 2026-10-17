package com.studyplan.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import com.studyplan.dto.AnalysisDtos.WeaknessReport;

/** 教师看学情：班级错题集合（UC-T-03）、班级学情分析（UC-T-04）、学生个人学情（UC-T-05） */
public final class TeacherAnalyticsDtos {

    private TeacherAnalyticsDtos() {
    }

    /**
     * 班级里的一个薄弱知识点。weakStudentCount：把它列为弱项的学生数；errorCount：全班累计答错次数；
     * avgMastery：答错过该知识点的学生的平均掌握度；suggestion 指名到具体知识点（可追溯）。
     */
    public record ClassKpStat(Long kpId, String kpName, String chapter, Long subjectId, int weakStudentCount,
                              int wrongStudentCount, int errorCount, BigDecimal avgMastery, String suggestion) {
    }

    /** 高频错题：同一道题在本班多少名学生的错题本里、累计答错几次 */
    public record FrequentWrong(Long questionId, String stem, String questionType, Long kpId, String kpName,
                                int studentCount, int errorCount) {
    }

    /**
     * 班级学情（UC-T-04）。
     * notices：E1 无学生 / E2 人数 &lt; 3 样本不足 / E3 周期内无作业只看错题 等提示，前端原样展示。
     * generatedAt：统计时间（结果缓存不超过 5 分钟，业务规则）。
     */
    public record ClassAnalysis(Long clazzId, String className, Long subjectId, String subjectName, String period,
                                LocalDate from, LocalDate to, int memberCount, int activeStudentCount,
                                boolean sampleTooSmall, boolean hasHomework, int wrongTotal, int answeredTotal,
                                BigDecimal correctRate, List<ClassKpStat> weakPoints, List<FrequentWrong> frequentWrongs,
                                List<String> suggestions, List<String> notices, LocalDateTime generatedAt) {
    }

    /** 班级错题集合里的一条（UC-T-03）：哪个学生、哪道题、错了几次 */
    public record ClassWrongItem(Long id, Long studentId, String studentName, Long questionId, String stem,
                                 String questionType, Long subjectId, String subjectName, Long kpId, String kpName,
                                 String chapter, String myAnswer, String correctAnswer, String wrongReason,
                                 int repeatCount, int masteryStatus, String source, LocalDateTime firstAt) {
    }

    /** 学生个人学情（UC-T-05）：学生信息 + 与学生自己看到的同一套弱项分析（限本班学科） */
    public record StudentAnalysis(Long studentId, String studentName, String studentNo, LocalDateTime joinedAt,
                                  int wrongQuestionCount, WeaknessReport analysis) {
    }
}
