package com.studyplan.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.studyplan.common.BizException;
import com.studyplan.dto.ExamDtos.BandStat;
import com.studyplan.dto.ExamDtos.CreateExamRequest;
import com.studyplan.dto.ExamDtos.ExamStats;
import com.studyplan.dto.ExamDtos.ExamView;
import com.studyplan.dto.ExamDtos.RankRow;
import com.studyplan.dto.ExamDtos.SaveScoresRequest;
import com.studyplan.dto.ExamDtos.ScoreEntry;
import com.studyplan.dto.ExamDtos.ScoreRow;
import com.studyplan.dto.ExamDtos.ScoreSheet;
import com.studyplan.entity.Exam;
import com.studyplan.entity.ExamScore;
import com.studyplan.entity.Subject;
import com.studyplan.mapper.ExamMapper;
import com.studyplan.mapper.ExamScoreMapper;

import lombok.extern.slf4j.Slf4j;

/**
 * 考试成绩：老师手工录入分数，系统给统计、排名和预警。
 *
 * 与做题数据（answer_record）互补：做题看过程，考试看结果。
 * 预警规则：百分制不及格，或比同科目上一场考试掉 10 分以上。
 */
@Slf4j
@Service
public class ExamService {

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
    private static final BigDecimal PASS_PERCENT = BigDecimal.valueOf(60);
    private static final BigDecimal EXCELLENT_PERCENT = BigDecimal.valueOf(85);
    private static final BigDecimal DROP_ALERT = BigDecimal.TEN;

    private final ExamMapper examMapper;
    private final ExamScoreMapper scoreMapper;
    private final ClassService classService;
    private final CatalogService catalog;

    public ExamService(ExamMapper examMapper, ExamScoreMapper scoreMapper, ClassService classService,
                       CatalogService catalog) {
        this.examMapper = examMapper;
        this.scoreMapper = scoreMapper;
        this.classService = classService;
        this.catalog = catalog;
    }

    // ------------------------------------------------------------------ 考试

    public List<ExamView> list(Long teacherId, Long clazzId, Long subjectId) {
        classService.requireOwned(teacherId, clazzId);
        LambdaQueryWrapper<Exam> q = new LambdaQueryWrapper<Exam>()
                .eq(Exam::getClazzId, clazzId)
                .isNull(Exam::getDeletedAt)
                .eq(subjectId != null, Exam::getSubjectId, subjectId)
                .orderByDesc(Exam::getExamDate)
                .orderByDesc(Exam::getId);
        List<Exam> exams = examMapper.selectList(q);
        int studentCount = classService.members(teacherId, clazzId).size();
        Map<Long, String> subjectNames = catalog.subjects().stream()
                .collect(Collectors.toMap(Subject::getId, Subject::getName, (a, b) -> a));
        List<ExamView> out = new ArrayList<>(exams.size());
        for (Exam e : exams) {
            List<ExamScore> scores = scoresOf(e.getId());
            out.add(toView(e, subjectNames.get(e.getSubjectId()), scores, studentCount));
        }
        return out;
    }

    @Transactional
    public ExamView create(Long teacherId, Long clazzId, CreateExamRequest req) {
        classService.requireOwned(teacherId, clazzId);
        Subject subject = catalog.subjects().stream()
                .filter((s) -> Objects.equals(s.getId(), req.subjectId()))
                .findFirst()
                .orElseThrow(() -> BizException.badRequest("科目不存在"));
        boolean duplicated = examMapper.selectCount(new LambdaQueryWrapper<Exam>()
                .eq(Exam::getClazzId, clazzId)
                .eq(Exam::getSubjectId, subject.getId())
                .eq(Exam::getName, req.name().trim())
                .isNull(Exam::getDeletedAt)) > 0;
        if (duplicated) {
            throw BizException.conflict("EXAM_DUPLICATED", "这个班已经有一场同名考试了", null);
        }
        Exam e = new Exam();
        e.setClazzId(clazzId);
        e.setSubjectId(subject.getId());
        e.setName(req.name().trim());
        e.setExamDate(req.examDate());
        e.setFullScore(req.fullScore());
        e.setCreatedBy(teacherId);
        e.setCreateTime(LocalDateTime.now());
        examMapper.insert(e);
        return toView(e, subject.getName(), List.of(), classService.members(teacherId, clazzId).size());
    }

    @Transactional
    public void delete(Long teacherId, Long examId) {
        Exam e = require(teacherId, examId);
        examMapper.update(null, new LambdaUpdateWrapper<Exam>()
                .eq(Exam::getId, e.getId())
                .set(Exam::getDeletedAt, LocalDateTime.now()));
    }

    // ------------------------------------------------------------------ 录入

    /** 录入表：全班学生都在，没录的 score 为 null */
    public ScoreSheet sheet(Long teacherId, Long examId) {
        Exam e = require(teacherId, examId);
        Map<Long, BigDecimal> existing = scoresOf(e.getId()).stream()
                .collect(Collectors.toMap(ExamScore::getStudentId, ExamScore::getScore, (a, b) -> a));
        List<ScoreRow> rows = classService.members(teacherId, e.getClazzId()).stream()
                .map((m) -> new ScoreRow(m.studentId(), displayName(m.realName(), m.nickname()), m.studentNo(),
                        existing.get(m.studentId())))
                .sorted(Comparator.comparing(ScoreRow::studentNo, Comparator.nullsLast(String::compareTo)))
                .toList();
        return new ScoreSheet(toView(e, subjectName(e.getSubjectId()), scoresOf(e.getId()), rows.size()), rows);
    }

    @Transactional
    public ScoreSheet saveScores(Long teacherId, Long examId, SaveScoresRequest req) {
        Exam e = require(teacherId, examId);
        List<Long> classStudentIds = classService.members(teacherId, e.getClazzId()).stream()
                .map((m) -> m.studentId())
                .toList();
        for (ScoreEntry entry : req.scores()) {
            if (!classStudentIds.contains(entry.studentId())) {
                throw BizException.badRequest("有学生不在这个班里，请刷新后重试");
            }
            if (entry.score() != null) {
                BigDecimal max = BigDecimal.valueOf(e.getFullScore());
                if (entry.score().compareTo(BigDecimal.ZERO) < 0 || entry.score().compareTo(max) > 0) {
                    throw BizException.badRequest("分数需在 0~" + e.getFullScore() + " 之间");
                }
            }
        }
        for (ScoreEntry entry : req.scores()) {
            if (entry.score() == null) {
                scoreMapper.delete(new LambdaQueryWrapper<ExamScore>()
                        .eq(ExamScore::getExamId, e.getId())
                        .eq(ExamScore::getStudentId, entry.studentId()));
                continue;
            }
            ExamScore existing = scoreMapper.selectOne(new LambdaQueryWrapper<ExamScore>()
                    .eq(ExamScore::getExamId, e.getId())
                    .eq(ExamScore::getStudentId, entry.studentId()));
            if (existing == null) {
                ExamScore s = new ExamScore();
                s.setExamId(e.getId());
                s.setStudentId(entry.studentId());
                s.setScore(entry.score());
                s.setCreateTime(LocalDateTime.now());
                scoreMapper.insert(s);
            } else {
                scoreMapper.update(null, new LambdaUpdateWrapper<ExamScore>()
                        .eq(ExamScore::getId, existing.getId())
                        .set(ExamScore::getScore, entry.score()));
            }
        }
        return sheet(teacherId, examId);
    }

    // ------------------------------------------------------------------ 统计

    public ExamStats stats(Long teacherId, Long examId) {
        Exam e = require(teacherId, examId);
        List<com.studyplan.dto.ClassDtos.MemberView> members = classService.members(teacherId, e.getClazzId());
        Map<Long, String> names = members.stream()
                .collect(Collectors.toMap((m) -> m.studentId(),
                        (m) -> displayName(m.realName(), m.nickname()), (a, b) -> a));
        List<ExamScore> scores = scoresOf(e.getId());
        Map<Long, BigDecimal> previous = previousScores(e);

        List<RankRow> ranking = new ArrayList<>();
        List<BigDecimal> percents = new ArrayList<>();
        int warn = 0;
        for (ExamScore s : scores) {
            BigDecimal percent = percent(e, s.getScore());
            percents.add(percent);
            String warning = null;
            if (percent.compareTo(PASS_PERCENT) < 0) {
                warning = "不及格";
            }
            BigDecimal before = previous.get(s.getStudentId());
            if (before != null) {
                BigDecimal drop = before.subtract(s.getScore());
                if (drop.compareTo(DROP_ALERT) >= 0) {
                    String dropText = "较上次下滑 " + drop.stripTrailingZeros().toPlainString() + " 分";
                    warning = warning == null ? dropText : warning + "；" + dropText;
                }
            }
            if (warning != null) {
                warn++;
            }
            ranking.add(new RankRow(0, s.getStudentId(), names.getOrDefault(s.getStudentId(), "学生"), s.getScore(),
                    percent, warning));
        }
        ranking.sort(Comparator.comparing(RankRow::score).reversed());
        // 同分同名次
        int rank = 0;
        BigDecimal lastScore = null;
        for (int i = 0; i < ranking.size(); i++) {
            RankRow row = ranking.get(i);
            if (lastScore == null || row.score().compareTo(lastScore) != 0) {
                rank = i + 1;
                lastScore = row.score();
            }
            ranking.set(i, new RankRow(rank, row.studentId(), row.name(), row.score(), row.percent(), row.warning()));
        }

        List<BigDecimal> sorted = percents.stream().sorted().toList();
        return new ExamStats(
                toView(e, subjectName(e.getSubjectId()), scores, members.size()),
                scores.size(), members.size(),
                average(scores), max(scores), min(scores), median(sorted),
                rate(sorted, PASS_PERCENT), rate(sorted, EXCELLENT_PERCENT),
                bands(sorted), ranking, warn);
    }

    // ------------------------------------------------------------------ 内部

    private Exam require(Long teacherId, Long examId) {
        Exam e = examId == null ? null : examMapper.selectById(examId);
        if (e == null || e.getDeletedAt() != null) {
            throw BizException.badRequest("考试不存在或已删除");
        }
        classService.requireOwned(teacherId, e.getClazzId());
        return e;
    }

    private List<ExamScore> scoresOf(Long examId) {
        return scoreMapper.selectList(new LambdaQueryWrapper<ExamScore>().eq(ExamScore::getExamId, examId));
    }

    /** 同班同科目上一场考试的分数，用来判断下滑 */
    private Map<Long, BigDecimal> previousScores(Exam current) {
        List<Exam> earlier = examMapper.selectList(new LambdaQueryWrapper<Exam>()
                .eq(Exam::getClazzId, current.getClazzId())
                .eq(Exam::getSubjectId, current.getSubjectId())
                .isNull(Exam::getDeletedAt)
                .and((w) -> w.lt(Exam::getExamDate, current.getExamDate())
                        .or((w2) -> w2.eq(Exam::getExamDate, current.getExamDate())
                                .lt(Exam::getId, current.getId())))
                .orderByDesc(Exam::getExamDate)
                .orderByDesc(Exam::getId)
                .last("LIMIT 1"));
        if (earlier.isEmpty()) {
            return Map.of();
        }
        return scoresOf(earlier.get(0).getId()).stream()
                .collect(Collectors.toMap(ExamScore::getStudentId, ExamScore::getScore, (a, b) -> a));
    }

    private String subjectName(Long subjectId) {
        return catalog.subjects().stream()
                .filter((s) -> Objects.equals(s.getId(), subjectId))
                .map(Subject::getName)
                .findFirst()
                .orElse("—");
    }

    private ExamView toView(Exam e, String subjectName, List<ExamScore> scores, int studentCount) {
        return new ExamView(e.getId(), e.getClazzId(), e.getSubjectId(), subjectName, e.getName(), e.getExamDate(),
                e.getFullScore(), scores.size(), studentCount,
                average(scores), max(scores), min(scores));
    }

    private static BigDecimal percent(Exam e, BigDecimal score) {
        return e.percent(score);
    }

    private static String displayName(String realName, String nickname) {
        if (realName != null && !realName.isBlank()) {
            return realName;
        }
        return nickname == null || nickname.isBlank() ? "学生" : nickname;
    }

    private static BigDecimal avgOf(List<BigDecimal> values) {
        if (values.isEmpty()) {
            return null;
        }
        BigDecimal sum = values.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        return sum.divide(BigDecimal.valueOf(values.size()), 1, RoundingMode.HALF_UP);
    }

    private static BigDecimal average(List<ExamScore> scores) {
        return avgOf(scores.stream().map(ExamScore::getScore).toList());
    }

    private static BigDecimal max(List<ExamScore> scores) {
        return scores.stream().map(ExamScore::getScore).max(Comparator.naturalOrder()).orElse(null);
    }

    private static BigDecimal min(List<ExamScore> scores) {
        return scores.stream().map(ExamScore::getScore).min(Comparator.naturalOrder()).orElse(null);
    }

    private static BigDecimal median(List<BigDecimal> sorted) {
        if (sorted.isEmpty()) {
            return null;
        }
        int n = sorted.size();
        if (n % 2 == 1) {
            return sorted.get(n / 2);
        }
        return sorted.get(n / 2 - 1).add(sorted.get(n / 2)).divide(BigDecimal.valueOf(2), 1, RoundingMode.HALF_UP);
    }

    private static BigDecimal rate(List<BigDecimal> sorted, BigDecimal line) {
        if (sorted.isEmpty()) {
            return null;
        }
        long hit = sorted.stream().filter((p) -> p.compareTo(line) >= 0).count();
        return BigDecimal.valueOf(hit * 100L)
                .divide(BigDecimal.valueOf(sorted.size()), 1, RoundingMode.HALF_UP);
    }

    /** 百分制分段：0-59 / 60-69 / 70-79 / 80-89 / 90-100 */
    private static List<BandStat> bands(List<BigDecimal> sorted) {
        Map<String, Integer> buckets = new LinkedHashMap<>();
        buckets.put("不及格(<60)", 0);
        buckets.put("60-69", 0);
        buckets.put("70-79", 0);
        buckets.put("80-89", 0);
        buckets.put("优秀(≥90)", 0);
        for (BigDecimal p : sorted) {
            String key;
            if (p.compareTo(BigDecimal.valueOf(60)) < 0) {
                key = "不及格(<60)";
            } else if (p.compareTo(BigDecimal.valueOf(70)) < 0) {
                key = "60-69";
            } else if (p.compareTo(BigDecimal.valueOf(80)) < 0) {
                key = "70-79";
            } else if (p.compareTo(BigDecimal.valueOf(90)) < 0) {
                key = "80-89";
            } else {
                key = "优秀(≥90)";
            }
            buckets.merge(key, 1, Integer::sum);
        }
        return buckets.entrySet().stream().map((e) -> new BandStat(e.getKey(), e.getValue())).toList();
    }
}
