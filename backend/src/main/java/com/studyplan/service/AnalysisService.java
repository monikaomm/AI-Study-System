package com.studyplan.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.studyplan.common.BizException;
import com.studyplan.config.AppProperties;
import com.studyplan.dto.AnalysisDtos.KnowledgePointStat;
import com.studyplan.dto.AnalysisDtos.SubjectSummary;
import com.studyplan.dto.AnalysisDtos.WeaknessReport;
import com.studyplan.entity.AnswerRecord;
import com.studyplan.entity.KnowledgePoint;
import com.studyplan.entity.Question;
import com.studyplan.entity.Subject;
import com.studyplan.entity.WrongQuestion;
import com.studyplan.mapper.AnswerRecordMapper;
import com.studyplan.mapper.QuestionMapper;
import com.studyplan.mapper.WrongQuestionMapper;

/**
 * 弱项分析（UC-S-08）。按知识点聚合错题与作答，计算掌握度：
 * <pre>
 *   错误次数 E      = 周期内已判分的错误作答 + 没有作答流水的历史/手工录入错误
 *   衰减错误 D      = Σ 每次错误 × 2^(−距该次错误天数 / 半衰期)          （默认半衰期 14 天）
 *   作答正确率 A    = 统计周期内该知识点题目的 正确次数 / 已判分作答次数   （没做过记 0）
 *   掌握度 M        = 0.5 × A + 0.5 × K / (K + D)                          （K = 弱项阈值，默认 3）
 *   弱项            = E ≥ K 且掌握度 < 0.6；最近连续答对 3 次解除弱项
 * </pre>
 * 新增错题数按首次录入时间；作答与错误次数按提交时间，两者不混用。
 * 没有独立流水的历史错误按首次录入时间计入，不凭空推断发生日期。
 */
@Service
public class AnalysisService {

    public enum Period { WEEK, MONTH, ALL }

    /** 统计区间 [from, to)；from 为 null 表示不限 */
    public record Range(String label, LocalDateTime from, LocalDateTime to) {
    }

    private final WrongQuestionMapper wrongMapper;
    private final AnswerRecordMapper answerMapper;
    private final QuestionMapper questionMapper;
    private final CatalogService catalog;
    private final AppProperties.Analysis cfg;
    private final Clock clock;

    public AnalysisService(WrongQuestionMapper wrongMapper, AnswerRecordMapper answerMapper,
                           QuestionMapper questionMapper, CatalogService catalog, AppProperties props, Clock clock) {
        this.wrongMapper = wrongMapper;
        this.answerMapper = answerMapper;
        this.questionMapper = questionMapper;
        this.catalog = catalog;
        this.cfg = props.getAnalysis();
        this.clock = clock;
    }

    public static Period parsePeriod(String s) {
        try {
            return Period.valueOf(s == null ? "ALL" : s);
        } catch (IllegalArgumentException e) {
            throw BizException.badRequest("统计周期只能是 WEEK / MONTH / ALL");
        }
    }

    /** 本周（周一起）/ 本月 / 全部 */
    public Range rangeOf(Period period) {
        LocalDateTime now = LocalDateTime.now(clock);
        LocalDate today = now.toLocalDate();
        return switch (period) {
            case WEEK -> new Range("WEEK", today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).atStartOfDay(), null);
            case MONTH -> new Range("MONTH", today.withDayOfMonth(1).atStartOfDay(), null);
            case ALL -> new Range("ALL", null, null);
        };
    }

    /** 上一个完整自然周 [上周一, 本周一)，周报定时任务使用 */
    public Range lastWeek() {
        LocalDate thisMonday = LocalDate.now(clock).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        return new Range("WEEK", thisMonday.minusWeeks(1).atStartOfDay(), thisMonday.atStartOfDay());
    }

    public WeaknessReport analyze(Long studentId, Period period, int topN) {
        return analyze(studentId, rangeOf(period), topN);
    }

    public WeaknessReport analyze(Long studentId, Range range, int topN) {
        return analyze(studentId, range, topN, null);
    }

    /**
     * 同上，subjectId 不为空时只统计该科目的错题与作答（教师看本班学科的学情，UC-T-04 / UC-T-05）。
     * 公式与学生自己看到的完全一样，只是范围收窄。
     */
    public WeaknessReport analyze(Long studentId, Range range, int topN, Long subjectId) {
        LocalDateTime now = LocalDateTime.now(clock);
        LocalDateTime asOf = range.to() == null ? now : range.to();
        List<WrongQuestion> allWrongs = wrongMapper.selectList(new LambdaQueryWrapper<WrongQuestion>()
                .eq(WrongQuestion::getStudentId, studentId)
                .eq(subjectId != null, WrongQuestion::getSubjectId, subjectId)
                .eq(WrongQuestion::getRecognizeStatus, 1)
                .isNull(WrongQuestion::getDeletedAt)
                .lt(range.to() != null, WrongQuestion::getFirstAt, range.to()));
        List<WrongQuestion> wrongs = allWrongs.stream().filter(w -> inRange(w.getFirstAt(), range)).toList();
        // 读取完整流水以扣除已记录的错误，避免 repeat_count 和作答记录重复计算。
        List<AnswerRecord> allAnswers = answerMapper.selectList(new LambdaQueryWrapper<AnswerRecord>()
                .eq(AnswerRecord::getStudentId, studentId)
                .ne(AnswerRecord::getGradeStatus, 1));

        Map<Long, Question> questions = allAnswers.isEmpty() ? Map.of() : questionMapper.selectBatchIds(
                        allAnswers.stream().map(AnswerRecord::getQuestionId).distinct().toList()).stream()
                .collect(Collectors.toMap(Question::getId, Function.identity()));
        if (subjectId != null) {
            allAnswers = allAnswers.stream().filter(a -> {
                Question q = questions.get(a.getQuestionId());
                return q != null && subjectId.equals(q.getSubjectId());
            }).toList();
        }
        List<AnswerRecord> answers = allAnswers.stream()
                .filter(a -> inRange(a.getSubmitAt(), range)).toList();
        Map<Long, List<AnswerRecord>> answersByKp = new LinkedHashMap<>();
        Map<Long, Integer> errorCounts = new HashMap<>();
        Map<Long, Double> errorWeights = new HashMap<>();
        Map<Long, Set<Long>> wrongQuestions = new HashMap<>();
        int errorTotal = 0;
        Map<Long, int[]> attemptsByKp = new LinkedHashMap<>(); // kpId → [作答次数, 正确次数]
        int correctTotal = 0;
        for (AnswerRecord a : answers) {
            boolean correct = a.getIsCorrect() != null && a.getIsCorrect() == 1;
            if (correct) {
                correctTotal++;
            }
            Question q = questions.get(a.getQuestionId());
            if (q != null && q.getKpId() != null) {
                answersByKp.computeIfAbsent(q.getKpId(), k -> new ArrayList<>()).add(a);
                int[] c = attemptsByKp.computeIfAbsent(q.getKpId(), k -> new int[2]);
                c[0]++;
                if (correct) {
                    c[1]++;
                }
            }
            if (isError(a)) {
                errorTotal++;
                if (q != null && q.getKpId() != null) {
                    errorCounts.merge(q.getKpId(), 1, Integer::sum);
                    errorWeights.merge(q.getKpId(), decay(a.getSubmitAt(), asOf), Double::sum);
                    wrongQuestions.computeIfAbsent(q.getKpId(), k -> new HashSet<>()).add(q.getId());
                }
            }
        }

        Map<Long, Long> recordedErrors = allAnswers.stream().filter(AnalysisService::isError)
                .collect(Collectors.groupingBy(AnswerRecord::getQuestionId, Collectors.counting()));
        // 手工/拍照及旧数据没有逐次流水；只将无法由流水解释的次数归到首次录入日。
        for (WrongQuestion w : wrongs) {
            long residual = Math.max(0, (w.getRepeatCount() == null ? 1 : w.getRepeatCount())
                    - recordedErrors.getOrDefault(w.getQuestionId(), 0L));
            errorTotal += (int) residual;
            if (w.getKpId() != null && residual > 0) {
                errorCounts.merge(w.getKpId(), (int) residual, Integer::sum);
                errorWeights.merge(w.getKpId(), residual * decay(w.getFirstAt(), asOf), Double::sum);
                wrongQuestions.computeIfAbsent(w.getKpId(), k -> new HashSet<>())
                        .add(w.getQuestionId() == null ? -w.getId() : w.getQuestionId());
            }
        }

        Map<Long, List<WrongQuestion>> byKp = wrongs.stream().filter(w -> w.getKpId() != null)
                .collect(Collectors.groupingBy(WrongQuestion::getKpId, LinkedHashMap::new, Collectors.toList()));
        int unclassified = (int) wrongs.stream().filter(w -> w.getKpId() == null).count();
        Set<Long> kpIds = new HashSet<>(byKp.keySet());
        kpIds.addAll(attemptsByKp.keySet());
        kpIds.addAll(errorCounts.keySet());
        Map<Long, KnowledgePoint> kps = catalog.kpMap(new ArrayList<>(kpIds));
        Map<Long, Subject> subjects = catalog.subjectMap();

        List<KnowledgePointStat> stats = new ArrayList<>();
        for (Long kpId : kpIds) {
            KnowledgePoint kp = kps.get(kpId);
            if (kp == null) {
                continue;
            }
            int errors = errorCounts.getOrDefault(kpId, 0);
            double decayed = errorWeights.getOrDefault(kpId, 0.0);
            int[] att = attemptsByKp.getOrDefault(kp.getId(), new int[2]);
            BigDecimal accuracy = att[0] == 0 ? null : ratio(att[1], att[0]);
            BigDecimal mastery = mastery(accuracy, decayed);
            List<AnswerRecord> recent = answersByKp.getOrDefault(kpId, List.of()).stream()
                    .sorted(Comparator.comparing(AnswerRecord::getSubmitAt).reversed()
                            .thenComparing(AnswerRecord::getId, Comparator.nullsLast(Comparator.reverseOrder())))
                    .limit(3).toList();
            boolean recovered = recent.size() == 3 && recent.stream().allMatch(a -> Objects.equals(a.getIsCorrect(), 1));
            if (recovered) mastery = mastery.max(new BigDecimal("0.800"));
            boolean weak = errors >= cfg.getWeakThreshold() && mastery.compareTo(new BigDecimal("0.600")) < 0;
            String subjectName = WrongBookService.subjectName(subjects, kp.getSubjectId());
            stats.add(new KnowledgePointStat(kp.getId(), kp.getName(), catalog.chapterOf(kp), kp.getSubjectId(),
                    subjectName, wrongQuestions.getOrDefault(kpId, Set.of()).size(), errors, scale(decayed), att[0], accuracy, mastery, weak,
                    weak ? suggestionFor(kp.getName(), errors, accuracy) : null));
        }
        stats.sort(Comparator.comparing(KnowledgePointStat::mastery)
                .thenComparing(KnowledgePointStat::errorCount, Comparator.reverseOrder())
                .thenComparing(KnowledgePointStat::kpId));
        List<KnowledgePointStat> weak = stats.stream().filter(KnowledgePointStat::weak).limit(Math.max(topN, 0)).toList();

        List<SubjectSummary> bySubject = wrongs.stream().filter(w -> w.getSubjectId() != null)
                .collect(Collectors.groupingBy(WrongQuestion::getSubjectId, LinkedHashMap::new, Collectors.counting()))
                .entrySet().stream()
                .map(x -> new SubjectSummary(x.getKey(), WrongBookService.subjectName(subjects, x.getKey()), x.getValue().intValue()))
                .sorted(Comparator.comparing(SubjectSummary::wrongQuestionCount).reversed())
                .toList();

        boolean hasData = !wrongs.isEmpty() || !answers.isEmpty();
        String message = !hasData ? "暂无数据，先去做几道题吧"
                : unclassified > 0 ? "有 " + unclassified + " 道错题未标注知识点，已归入\"未分类\"，补标后分析更准确" : null;
        LocalDate from = range.from() == null ? null : range.from().toLocalDate();
        LocalDate to = (range.to() == null ? now : range.to().minusSeconds(1)).toLocalDate();
        return new WeaknessReport(range.label(), from, to, hasData, message, wrongs.size(), answers.size(),
                answers.isEmpty() ? null : ratio(correctTotal, answers.size()).movePointRight(2).setScale(2, RoundingMode.HALF_UP),
                unclassified, bySubject, weak, stats, overallSuggestion(weak, hasData), errorTotal);
    }

    /** 2^(−天数/半衰期)，天数按小时折算，未来时间按 0 天处理 */
    private double decay(LocalDateTime at, LocalDateTime asOf) {
        double days = Math.max(0, Duration.between(at, asOf).toSeconds() / 86400.0);
        return Math.pow(2, -days / cfg.getHalfLifeDays());
    }

    private static boolean inRange(LocalDateTime at, Range range) {
        return at != null && (range.from() == null || !at.isBefore(range.from()))
                && (range.to() == null || at.isBefore(range.to()));
    }

    private static boolean isError(AnswerRecord a) {
        return Objects.equals(a.getIsCorrect(), 0) && a.getAnswer() != null && !a.getAnswer().isBlank();
    }

    private BigDecimal mastery(BigDecimal accuracy, double decayed) {
        double k = cfg.getWeakThreshold();
        double a = accuracy == null ? 0 : accuracy.doubleValue();
        return scale(0.5 * a + 0.5 * k / (k + decayed));
    }

    private static String suggestionFor(String kpName, int errors, BigDecimal accuracy) {
        String acc = accuracy == null ? "还没有重做记录" : "近期作答正确率 " + accuracy.movePointRight(2).setScale(0, RoundingMode.HALF_UP) + "%";
        return "「" + kpName + "」累计答错 " + errors + " 次，" + acc + "：建议先复习知识点，再练 5 道同类题";
    }

    private static String overallSuggestion(List<KnowledgePointStat> weak, boolean hasData) {
        if (!hasData) {
            return null;
        }
        if (weak.isEmpty()) {
            return "目前没有达到弱项阈值的知识点，继续保持；可以重做错题本中未掌握的题巩固一下。";
        }
        String names = weak.stream().map(KnowledgePointStat::kpName).limit(3).collect(Collectors.joining("、"));
        return "当前最薄弱的是：" + names + "。可以一键生成本周学习方案，按天逐个攻克。";
    }

    private static BigDecimal ratio(int num, int den) {
        return BigDecimal.valueOf(num).divide(BigDecimal.valueOf(den), 3, RoundingMode.HALF_UP);
    }

    private static BigDecimal scale(double v) {
        return BigDecimal.valueOf(v).setScale(3, RoundingMode.HALF_UP);
    }
}
