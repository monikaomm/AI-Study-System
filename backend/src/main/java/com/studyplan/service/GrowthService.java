package com.studyplan.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

import org.springframework.stereotype.Service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.studyplan.common.BizException;
import com.studyplan.dto.GrowthDtos.DayMark;
import com.studyplan.dto.GrowthDtos.Growth;
import com.studyplan.dto.GrowthDtos.PeriodStat;
import com.studyplan.dto.GrowthDtos.ScoreItem;
import com.studyplan.dto.GrowthDtos.ScorePage;
import com.studyplan.dto.GrowthDtos.ScoreSummary;
import com.studyplan.dto.GrowthDtos.Totals;
import com.studyplan.entity.AnswerRecord;
import com.studyplan.entity.PlanCheckin;
import com.studyplan.entity.QaRecord;
import com.studyplan.entity.WrongQuestion;
import com.studyplan.mapper.AnswerRecordMapper;
import com.studyplan.mapper.GrowthMapper;
import com.studyplan.mapper.PlanCheckinMapper;
import com.studyplan.mapper.QaRecordMapper;
import com.studyplan.mapper.WrongQuestionMapper;

/**
 * 成绩查询（UC-S-03）与学习数据成长档案（UC-S-14）。都是对已有数据的统计，不新增表。
 * <ul>
 *   <li>成绩：每份交过的练习 / 作业一行，得分 = 已判分题的分数合计；还有待批阅主观题时等级为"待批阅"，不计入平均；
 *       分级按百分制：≥90 优秀、≥75 良好、≥60 及格、其余待提高；评语按等级 + 与上一份同类卷子比较的进退给出；</li>
 *   <li>连续学习天数：当天有交卷、打卡、拍照 / 手动录错题或向 AI 提问之一即算学习过；今天还没学时从昨天往前数，
 *       给学生留到当天结束的机会；</li>
 *   <li>周 / 月统计按北京时间的自然周（周一起）和自然月；"周 / 月报告"的完整内容沿用学情报告（UC-S-08）生成。</li>
 * </ul>
 */
@Service
public class GrowthService {

    static final int CALENDAR_DAYS = 30;
    static final int WEEKS = 8;
    static final int MONTHS = 6;

    private final GrowthMapper growthMapper;
    private final AnswerRecordMapper answerMapper;
    private final WrongQuestionMapper wrongMapper;
    private final PlanCheckinMapper checkinMapper;
    private final QaRecordMapper qaMapper;
    private final Clock clock;

    public GrowthService(GrowthMapper growthMapper, AnswerRecordMapper answerMapper, WrongQuestionMapper wrongMapper,
                         PlanCheckinMapper checkinMapper, QaRecordMapper qaMapper, Clock clock) {
        this.growthMapper = growthMapper;
        this.answerMapper = answerMapper;
        this.wrongMapper = wrongMapper;
        this.checkinMapper = checkinMapper;
        this.qaMapper = qaMapper;
        this.clock = clock;
    }

    // ------------------------------------------------------------------ UC-S-03 成绩

    public ScorePage scores(Long studentId, String type, long page, long size) {
        if (type != null && !type.equals("PRACTICE") && !type.equals("HOMEWORK")) {
            throw BizException.badRequest("类型只能是 PRACTICE / HOMEWORK");
        }
        // 评语要和"上一份同类卷子"比较，所以按全部记录算一遍再分页（单个学生的卷子数量有限）
        List<Map<String, Object>> all = growthMapper.paperScores(studentId, type, null, null);
        List<ScoreItem> items = new ArrayList<>();
        for (int i = 0; i < all.size(); i++) {
            Map<String, Object> row = all.get(i);
            BigDecimal previous = null;
            for (int j = i + 1; j < all.size(); j++) {
                Map<String, Object> older = all.get(j);
                if (older.get("type").equals(row.get("type")) && num(older.get("pending")) == 0) {
                    previous = percent(num(older.get("score")), num(older.get("totalScore")));
                    break;
                }
            }
            items.add(item(row, previous));
        }
        List<ScoreItem> graded = items.stream().filter(s -> !"PENDING".equals(s.level()) && s.percent() != null).toList();
        BigDecimal avg = graded.isEmpty() ? null : graded.stream().map(ScoreItem::percent).reduce(BigDecimal.ZERO, BigDecimal::add)
                .divide(BigDecimal.valueOf(graded.size()), 1, RoundingMode.HALF_UP);
        BigDecimal best = graded.stream().map(ScoreItem::percent).max(BigDecimal::compareTo).orElse(null);
        List<BigDecimal> trend = new ArrayList<>(graded.stream().limit(10).map(ScoreItem::percent).toList());
        java.util.Collections.reverse(trend);
        int from = (int) Math.min((page - 1) * size, items.size());
        int to = (int) Math.min(from + size, items.size());
        return new ScorePage(new ScoreSummary(graded.size(), avg, best, trend), items.subList(from, to), items.size(), page, size);
    }

    private static ScoreItem item(Map<String, Object> r, BigDecimal previous) {
        int score = num(r.get("score"));
        int total = num(r.get("totalScore"));
        int pending = num(r.get("pending"));
        BigDecimal pct = percent(score, total);
        String level;
        String levelText;
        if (pending > 0) {
            level = "PENDING";
            levelText = "待批阅";
        } else if (pct == null || pct.compareTo(BigDecimal.valueOf(60)) < 0) {
            level = "IMPROVE";
            levelText = "待提高";
        } else if (pct.compareTo(BigDecimal.valueOf(75)) < 0) {
            level = "PASS";
            levelText = "及格";
        } else if (pct.compareTo(BigDecimal.valueOf(90)) < 0) {
            level = "GOOD";
            levelText = "良好";
        } else {
            level = "EXCELLENT";
            levelText = "优秀";
        }
        LocalDateTime at = r.get("submitAt") instanceof LocalDateTime t ? t
                : r.get("submitAt") instanceof java.sql.Timestamp ts ? ts.toLocalDateTime() : null;
        return new ScoreItem(((Number) r.get("paperId")).longValue(), (String) r.get("type"), (String) r.get("title"), at,
                score, total, pct, level, levelText, num(r.get("answered")), num(r.get("correct")), pending,
                comment(level, pct, previous));
    }

    /** 鼓励评语：先按等级说一句，再和上一份同类卷子比较（百分制差 ≥ 5 才算进步 / 退步） */
    static String comment(String level, BigDecimal pct, BigDecimal previous) {
        String base = switch (level) {
            case "PENDING" -> "客观题已经判完，主观题等老师批阅后出总分。";
            case "EXCELLENT" -> "非常棒！这次几乎全对，保持这个节奏。";
            case "GOOD" -> "做得不错，把错的几道弄懂就能更上一层。";
            case "PASS" -> "基础掌握了，错题本里的题再重做一遍会更稳。";
            default -> "别灰心，先把错题弄懂，再练几道同类题，下次一定更好。";
        };
        if ("PENDING".equals(level) || pct == null || previous == null) {
            return base;
        }
        BigDecimal diff = pct.subtract(previous);
        if (diff.compareTo(BigDecimal.valueOf(5)) >= 0) {
            return base + "比上一次提高了 " + diff.setScale(0, RoundingMode.HALF_UP) + " 分（百分制）。";
        }
        if (diff.compareTo(BigDecimal.valueOf(-5)) <= 0) {
            return base + "比上一次低了 " + diff.negate().setScale(0, RoundingMode.HALF_UP) + " 分，看看是哪几道没掌握。";
        }
        return base;
    }

    // ------------------------------------------------------------------ UC-S-14 成长档案

    public Growth growth(Long studentId) {
        LocalDate today = LocalDate.now(clock);
        List<LocalDate> days = growthMapper.activeDays(studentId);
        Set<LocalDate> active = new HashSet<>(days);

        boolean activeToday = active.contains(today);
        int current = 0;
        for (LocalDate d = activeToday ? today : today.minusDays(1); active.contains(d); d = d.minusDays(1)) {
            current++;
        }
        int longest = 0;
        int run = 0;
        LocalDate prev = null;
        for (LocalDate d : days) {
            run = prev != null && prev.plusDays(1).equals(d) ? run + 1 : 1;
            longest = Math.max(longest, run);
            prev = d;
        }
        List<DayMark> calendar = new ArrayList<>();
        for (int i = CALENDAR_DAYS - 1; i >= 0; i--) {
            LocalDate d = today.minusDays(i);
            calendar.add(new DayMark(d, active.contains(d)));
        }

        LocalDate weekStart = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).minusWeeks(WEEKS - 1);
        LocalDate monthStart = today.withDayOfMonth(1).minusMonths(MONTHS - 1);
        LocalDate since = weekStart.isBefore(monthStart) ? weekStart : monthStart;
        List<AnswerRecord> answers = answerMapper.selectList(new LambdaQueryWrapper<AnswerRecord>()
                .select(AnswerRecord::getSubmitAt, AnswerRecord::getIsCorrect, AnswerRecord::getGradeStatus)
                .eq(AnswerRecord::getStudentId, studentId)
                .ge(AnswerRecord::getSubmitAt, since.atStartOfDay()));
        List<WrongQuestion> wrongs = wrongMapper.selectList(new LambdaQueryWrapper<WrongQuestion>()
                .select(WrongQuestion::getFirstAt, WrongQuestion::getMasteryStatus, WrongQuestion::getLastReviewAt)
                .eq(WrongQuestion::getStudentId, studentId)
                .eq(WrongQuestion::getRecognizeStatus, 1)
                .isNull(WrongQuestion::getDeletedAt));
        List<PlanCheckin> checkins = checkinMapper.selectList(new LambdaQueryWrapper<PlanCheckin>()
                .select(PlanCheckin::getCheckinDate)
                .eq(PlanCheckin::getStudentId, studentId)
                .ge(PlanCheckin::getCheckinDate, since));

        List<PeriodStat> weekly = new ArrayList<>();
        for (int i = 0; i < WEEKS; i++) {
            LocalDate from = weekStart.plusWeeks(i);
            weekly.add(period(from.getMonthValue() + "/" + from.getDayOfMonth() + " 周", from, from.plusDays(6), answers, wrongs, checkins));
        }
        List<PeriodStat> monthly = new ArrayList<>();
        for (int i = 0; i < MONTHS; i++) {
            LocalDate from = monthStart.plusMonths(i);
            monthly.add(period(from.getYear() + "-" + String.format("%02d", from.getMonthValue()), from,
                    from.plusMonths(1).minusDays(1), answers, wrongs, checkins));
        }

        // 题数与周 / 月统计口径一致：含待批阅；正确率只算已判分的
        long answeredAll = answerMapper.selectCount(new LambdaQueryWrapper<AnswerRecord>().eq(AnswerRecord::getStudentId, studentId));
        long judgedAll = answerMapper.selectCount(graded(studentId));
        long correctAll = answerMapper.selectCount(graded(studentId).eq(AnswerRecord::getIsCorrect, 1));
        Totals totals = new Totals((int) answeredAll, rate(correctAll, judgedAll), wrongs.size(),
                (int) wrongs.stream().filter(w -> w.getMasteryStatus() != null && w.getMasteryStatus() == 2).count(),
                (int) growthMapper.countPapers(studentId, null),
                Math.toIntExact(checkinMapper.selectCount(new LambdaQueryWrapper<PlanCheckin>().eq(PlanCheckin::getStudentId, studentId))),
                Math.toIntExact(qaMapper.selectCount(new LambdaQueryWrapper<QaRecord>()
                        .eq(QaRecord::getStudentId, studentId).eq(QaRecord::getAuditStatus, 1))));
        return new Growth(today, activeToday, current, longest, active.size(), calendar, weekly, monthly, totals);
    }

    /** 已判分（不含待批阅主观题与未作答）的作答 */
    private static LambdaQueryWrapper<AnswerRecord> graded(Long studentId) {
        return new LambdaQueryWrapper<AnswerRecord>()
                .eq(AnswerRecord::getStudentId, studentId)
                .ne(AnswerRecord::getGradeStatus, 1)
                .isNotNull(AnswerRecord::getIsCorrect);
    }

    private static PeriodStat period(String label, LocalDate from, LocalDate to, List<AnswerRecord> answers,
                                     List<WrongQuestion> wrongs, List<PlanCheckin> checkins) {
        Predicate<LocalDateTime> in = t -> t != null && !t.toLocalDate().isBefore(from) && !t.toLocalDate().isAfter(to);
        List<AnswerRecord> a = answers.stream().filter(x -> in.test(x.getSubmitAt())).toList();
        long judged = a.stream().filter(x -> x.getIsCorrect() != null && (x.getGradeStatus() == null || x.getGradeStatus() != 1)).count();
        long correct = a.stream().filter(x -> x.getIsCorrect() != null && x.getIsCorrect() == 1).count();
        int newWrong = (int) wrongs.stream().filter(w -> in.test(w.getFirstAt())).count();
        int mastered = (int) wrongs.stream().filter(w -> w.getMasteryStatus() != null && w.getMasteryStatus() == 2
                && in.test(w.getLastReviewAt())).count();
        int c = (int) checkins.stream().filter(x -> !x.getCheckinDate().isBefore(from) && !x.getCheckinDate().isAfter(to)).count();
        return new PeriodStat(label, from, to, a.size(), rate(correct, judged), newWrong, mastered, c);
    }

    private static BigDecimal rate(long num, long den) {
        return den == 0 ? null : BigDecimal.valueOf(num * 100.0 / den).setScale(1, RoundingMode.HALF_UP);
    }

    private static BigDecimal percent(int score, int total) {
        return total <= 0 ? null : BigDecimal.valueOf(score * 100.0 / total).setScale(1, RoundingMode.HALF_UP);
    }

    private static int num(Object o) {
        return o == null ? 0 : ((Number) o).intValue();
    }
}
