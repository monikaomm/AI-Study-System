package com.studyplan.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.studyplan.common.BizException;
import com.studyplan.common.Texts;
import com.studyplan.config.AppProperties;
import com.studyplan.dto.PaperDtos;
import com.studyplan.dto.PaperDtos.GenerateRequest;
import com.studyplan.dto.PaperDtos.PaperDetail;
import com.studyplan.dto.PaperDtos.PaperQuestionView;
import com.studyplan.dto.PaperDtos.PaperSummary;
import com.studyplan.entity.Clazz;
import com.studyplan.entity.KnowledgePoint;
import com.studyplan.entity.Paper;
import com.studyplan.entity.PaperQuestion;
import com.studyplan.entity.Question;
import com.studyplan.entity.QuestionKp;
import com.studyplan.mapper.ClazzMapper;
import com.studyplan.mapper.PaperMapper;
import com.studyplan.mapper.PaperQuestionMapper;
import com.studyplan.mapper.QuestionKpMapper;
import com.studyplan.mapper.QuestionMapper;

/**
 * 智能组卷（UC-T-06）：按知识点 / 难度分布 / 题量抽题生成草稿卷，可逐题换题、增删后保存。
 * <ul>
 *   <li>题量 1~50；难度 1~5 级，各级百分比之和必须正好 100%（E2、E3）</li>
 *   <li>题源：本班专属题库（source=CLASS 且属于该班）优先，不足时用公共题源（PUBLIC）</li>
 *   <li>各难度按百分比分配题数（最大余数法，保证总数等于题量）</li>
 *   <li>题目不足（E1）：返回 409 INSUFFICIENT_QUESTIONS 与缺口数；教师可选
 *       allowLowerDifficulty 降低难度 / allowFewer 减少题量 / allowCrossKp 跨知识点补充 后重试</li>
 *   <li>知识点覆盖率 = 至少有 1 题落在其下（含子知识点）的所选知识点数 / 所选知识点数，需 ≥ 80%（可配置）</li>
 *   <li>抽题超过 3 秒（E4）：返回已抽到的部分（partial=true），可重试</li>
 *   <li>同一试卷内题目不重复；只有草稿可以编辑；编辑需带版本号，版本不一致返回 409 VERSION_CONFLICT（E5）</li>
 *   <li>已发布 / 已撤回的试卷内容不可改（"撤回重发"）；要改内容请复制为新草稿</li>
 * </ul>
 */
@Service
public class PaperService {

    public static final int DRAFT = 0;
    public static final int PUBLISHED = 1;
    public static final int WITHDRAWN = 2;
    public static final int MAX_QUESTIONS = 50;
    private static final DateTimeFormatter VERSION_FORMAT = DateTimeFormatter.ISO_LOCAL_DATE_TIME;

    private final PaperMapper paperMapper;
    private final PaperQuestionMapper pqMapper;
    private final QuestionMapper questionMapper;
    private final QuestionKpMapper questionKpMapper;
    private final ClazzMapper clazzMapper;
    private final ClassService classService;
    private final CatalogService catalog;
    private final WrongBookService wrongBook;
    private final AppProperties.Paper cfg;
    private final Clock clock;

    public PaperService(PaperMapper paperMapper, PaperQuestionMapper pqMapper, QuestionMapper questionMapper,
                        QuestionKpMapper questionKpMapper, ClazzMapper clazzMapper, ClassService classService,
                        CatalogService catalog, WrongBookService wrongBook, AppProperties props, Clock clock) {
        this.paperMapper = paperMapper;
        this.pqMapper = pqMapper;
        this.questionMapper = questionMapper;
        this.questionKpMapper = questionKpMapper;
        this.clazzMapper = clazzMapper;
        this.classService = classService;
        this.catalog = catalog;
        this.wrongBook = wrongBook;
        this.cfg = props.getPaper();
        this.clock = clock;
    }

    /** 可用题目池中的一题，附带其关联的全部知识点 */
    private record Candidate(Question q, Set<Long> kps, boolean classBank) {
    }

    // ------------------------------------------------------------------ 生成

    @Transactional
    public PaperDetail generate(Long teacherId, GenerateRequest req) {
        long startedAt = System.nanoTime();
        long timeoutNanos = cfg.getGenerateTimeout().toNanos();
        Clazz clazz = classService.requireOwned(teacherId, req.clazzId());
        Map<Integer, Integer> quota = quotas(req.difficulty(), req.count());

        List<Long> selectedIds = req.kpIds().stream().distinct().toList();
        Map<Long, KnowledgePoint> selected = catalog.kpMap(selectedIds);
        if (selected.size() != selectedIds.size()) {
            throw BizException.badRequest("知识点不存在");
        }
        Set<Long> subjects = selected.values().stream().map(KnowledgePoint::getSubjectId).collect(Collectors.toSet());
        if (subjects.size() != 1) {
            throw BizException.badRequest("所选知识点需属于同一科目");
        }
        Long subjectId = subjects.iterator().next();
        Map<Long, Set<Long>> subtreeOf = new LinkedHashMap<>();
        for (Long id : selectedIds) {
            subtreeOf.put(id, new HashSet<>(catalog.subtreeIds(selected.get(id))));
        }
        Set<Long> allKps = subtreeOf.values().stream().flatMap(Set::stream).collect(Collectors.toSet());

        List<Candidate> pool = pool(subjectId, clazz.getId());
        Set<Long> used = new LinkedHashSet<>();
        List<Candidate> picked = new ArrayList<>();
        boolean partial = false;
        int missing = 0;
        Map<Integer, Integer> shortByLevel = new TreeMap<>();
        for (Map.Entry<Integer, Integer> e : quota.entrySet()) {
            int got = fill(pool, picked, used, e.getValue(), c -> c.q().getDifficulty().equals(e.getKey())
                    && intersects(c.kps(), allKps), subtreeOf, startedAt, timeoutNanos);
            if (got < 0) {
                partial = true;
                break;
            }
            if (got < e.getValue()) {
                shortByLevel.put(e.getKey(), e.getValue() - got);
                missing += e.getValue() - got;
            }
        }

        List<String> notices = new ArrayList<>();
        if (!partial && missing > 0 && req.allowLowerDifficulty()) {
            int filled = 0;
            for (Map.Entry<Integer, Integer> e : shortByLevel.entrySet()) {
                int need = e.getValue();
                for (int lower = e.getKey() - 1; lower >= 1 && need > 0; lower--) {
                    final int level = lower;
                    int got = fill(pool, picked, used, need, c -> c.q().getDifficulty() == level && intersects(c.kps(), allKps),
                            subtreeOf, startedAt, timeoutNanos);
                    if (got < 0) {
                        partial = true;
                        break;
                    }
                    need -= got;
                    filled += got;
                }
                if (partial) break;
            }
            missing -= filled;
            if (filled > 0) notices.add("已降低难度补充 " + filled + " 题");
        }
        if (!partial && missing > 0 && req.allowCrossKp()) {
            int got = fill(pool, picked, used, missing, c -> true, subtreeOf, startedAt, timeoutNanos);
            if (got < 0) {
                partial = true;
            } else {
                missing -= got;
                if (got > 0) notices.add("已从同科目其他知识点补充 " + got + " 题");
            }
        }
        if (partial) {
            if (picked.isEmpty()) {
                throw BizException.conflict("GENERATE_TIMEOUT", "抽题超时，请重试", null);
            }
            notices.add("抽题超时，已返回已抽到的 " + picked.size() + " 题，可重试");
        } else if (missing > 0) {
            if (!req.allowFewer()) {
                List<String> options = new ArrayList<>();
                if (!req.allowLowerDifficulty()) options.add("LOWER_DIFFICULTY");
                options.add("FEWER");
                if (!req.allowCrossKp()) options.add("CROSS_KP");
                throw BizException.conflict("INSUFFICIENT_QUESTIONS", "符合条件的题目不足，缺少 " + missing + " 题",
                        Map.of("missing", missing, "available", picked.size(), "options", options));
            }
            if (picked.isEmpty()) {
                throw BizException.conflict("NO_QUESTIONS", "没有符合条件的题目", null);
            }
            notices.add("题目不足，已减少为 " + picked.size() + " 题");
        }

        BigDecimal coverage = coverage(picked, subtreeOf);
        if (!partial && coverage.compareTo(BigDecimal.valueOf(cfg.getMinKpCoverage())) < 0) {
            List<String> uncovered = subtreeOf.entrySet().stream()
                    .filter(e -> picked.stream().noneMatch(c -> intersects(c.kps(), e.getValue())))
                    .map(e -> selected.get(e.getKey()).getName()).toList();
            throw BizException.conflict("KP_COVERAGE_LOW", "知识点覆盖率 " + percent(coverage) + "% 低于要求的 "
                            + percent(BigDecimal.valueOf(cfg.getMinKpCoverage())) + "%，没有题目的知识点：" + String.join("、", uncovered),
                    Map.of("coverage", coverage, "uncovered", uncovered));
        }

        // 按难度从低到高排题号
        picked.sort(Comparator.comparing((Candidate c) -> c.q().getDifficulty()).thenComparing(c -> c.q().getId()));
        LocalDateTime now = LocalDateTime.now(clock);
        Paper paper = new Paper();
        paper.setType("HOMEWORK");
        String defaultTitle = selectedIds.stream().limit(3).map(id -> selected.get(id).getName()).collect(Collectors.joining("、")) + " · 作业";
        paper.setTitle(Texts.truncate(Texts.trimToNull(req.title()) != null ? req.title().trim() : defaultTitle, 64));
        paper.setCreatorId(teacherId);
        paper.setClazzId(clazz.getId());
        paper.setTotalScore(cfg.getTotalScore());
        paper.setStatus(DRAFT);
        paper.setSubmitCount(0);
        paper.setStudentTotal(0);
        paper.setCreateTime(now);
        paper.setUpdateTime(now.withNano(0));
        paperMapper.insert(paper);
        int[] scores = distribute(cfg.getTotalScore(), picked.size());
        for (int i = 0; i < picked.size(); i++) {
            PaperQuestion pq = new PaperQuestion();
            pq.setPaperId(paper.getId());
            pq.setQuestionId(picked.get(i).q().getId());
            pq.setSeq(i + 1);
            pq.setScore(scores[i]);
            pqMapper.insert(pq);
        }
        return detail(paperMapper.selectById(paper.getId()), coverage, partial, notices.isEmpty() ? null : String.join("；", notices));
    }

    /**
     * 从池中按条件取 need 题，优先：能覆盖尚未覆盖的所选知识点 → 本班专属题库 → 随机。
     * @return 实际取到的题数；超时返回 -1
     */
    private int fill(List<Candidate> pool, List<Candidate> picked, Set<Long> used, int need,
                     Predicate<Candidate> match, Map<Long, Set<Long>> subtreeOf,
                     long startedAt, long timeoutNanos) {
        List<Candidate> candidates = new ArrayList<>(pool.stream().filter(c -> !used.contains(c.q().getId()) && match.test(c)).toList());
        Collections.shuffle(candidates, ThreadLocalRandom.current());
        int got = 0;
        while (got < need && !candidates.isEmpty()) {
            if (System.nanoTime() - startedAt > timeoutNanos) {
                return -1;
            }
            Set<Long> uncovered = subtreeOf.entrySet().stream()
                    .filter(e -> picked.stream().noneMatch(c -> intersects(c.kps(), e.getValue())))
                    .map(Map.Entry::getKey).collect(Collectors.toSet());
            Candidate best = candidates.stream().min(Comparator
                    .comparing((Candidate c) -> coversAny(c, uncovered, subtreeOf) ? 0 : 1)
                    .thenComparing(c -> c.classBank() ? 0 : 1)).orElseThrow();
            candidates.remove(best);
            used.add(best.q().getId());
            picked.add(best);
            got++;
        }
        return got;
    }

    /** 各难度题数：按百分比分配，余数按小数部分从大到小补齐（最大余数法） */
    static Map<Integer, Integer> quotas(Map<Integer, Integer> distribution, int count) {
        int sum = 0;
        for (Map.Entry<Integer, Integer> e : distribution.entrySet()) {
            if (e.getKey() == null || e.getKey() < 1 || e.getKey() > 5) {
                throw BizException.badRequest("难度只能是 1~5 级");
            }
            if (e.getValue() == null || e.getValue() < 0 || e.getValue() > 100) {
                throw BizException.badRequest("难度占比需在 0~100 之间");
            }
            sum += e.getValue();
        }
        if (sum != 100) {
            throw BizException.badRequest("难度分布总和需为 100%（当前 " + sum + "%），请重新分配");
        }
        Map<Integer, Integer> quota = new TreeMap<>();
        Map<Integer, Integer> remainder = new HashMap<>();
        int assigned = 0;
        for (Map.Entry<Integer, Integer> e : new TreeMap<>(distribution).entrySet()) {
            if (e.getValue() == 0) continue;
            int exact = count * e.getValue();
            quota.put(e.getKey(), exact / 100);
            remainder.put(e.getKey(), exact % 100);
            assigned += exact / 100;
        }
        List<Integer> byRemainder = remainder.keySet().stream()
                .sorted(Comparator.comparing((Integer k) -> remainder.get(k)).reversed().thenComparing(k -> k)).toList();
        for (int i = 0; assigned < count; i++, assigned++) {
            Integer k = byRemainder.get(i % byRemainder.size());
            quota.merge(k, 1, Integer::sum);
        }
        quota.values().removeIf(v -> v == 0);
        return quota;
    }

    // ------------------------------------------------------------------ 查看与编辑

    public PaperDetail detail(Long teacherId, Long paperId) {
        return detail(requireOwn(teacherId, paperId), null, false, null);
    }

    public List<PaperSummary> list(Long teacherId, Long clazzId) {
        List<Paper> papers = paperMapper.selectList(new LambdaQueryWrapper<Paper>()
                .eq(Paper::getCreatorId, teacherId)
                .eq(Paper::getType, "HOMEWORK")
                .eq(clazzId != null, Paper::getClazzId, clazzId)
                .orderByDesc(Paper::getId));
        Map<Long, String> classNames = classNames(papers.stream().map(Paper::getClazzId).filter(Objects::nonNull).toList());
        return papers.stream().map(p -> new PaperSummary(p.getId(), p.getTitle(), p.getClazzId(), classNames.get(p.getClazzId()),
                p.getStatus(), statusText(p.getStatus()), Math.toIntExact(pqMapper.selectCount(
                        new LambdaQueryWrapper<PaperQuestion>().eq(PaperQuestion::getPaperId, p.getId()))),
                p.getDeadline(), nz(p.getStudentTotal()), nz(p.getSubmitCount()), p.getUpdateTime())).toList();
    }

    /** 换一题：同试卷不重复，优先同知识点同难度，其次同知识点任意难度 */
    @Transactional
    public PaperDetail replace(Long teacherId, Long paperId, Long questionId, String version) {
        Paper paper = lockDraft(teacherId, paperId, version);
        PaperQuestion pq = requireInPaper(paperId, questionId);
        Question old = questionMapper.selectById(questionId);
        Set<Long> oldKps = kpsOf(List.of(questionId)).getOrDefault(questionId, Set.of());
        Set<Long> inPaper = questionIdsOf(paperId);
        Clazz clazz = clazzMapper.selectById(paper.getClazzId());
        List<Candidate> pool = pool(old.getSubjectId(), clazz.getId()).stream()
                .filter(c -> !inPaper.contains(c.q().getId()) && intersects(c.kps(), oldKps))
                .collect(Collectors.toCollection(ArrayList::new));
        Collections.shuffle(pool, ThreadLocalRandom.current());
        Candidate next = pool.stream().min(Comparator
                .comparing((Candidate c) -> Objects.equals(c.q().getDifficulty(), old.getDifficulty()) ? 0 : 1)
                .thenComparing(c -> c.classBank() ? 0 : 1)).orElse(null);
        if (next == null) {
            throw BizException.conflict("NO_REPLACEMENT", "没有可替换的同知识点题目", null);
        }
        pqMapper.update(null, new LambdaUpdateWrapper<PaperQuestion>()
                .eq(PaperQuestion::getId, pq.getId())
                .set(PaperQuestion::getQuestionId, next.q().getId()));
        return detail(paperMapper.selectById(paperId), null, false, null);
    }

    @Transactional
    public PaperDetail addQuestion(Long teacherId, Long paperId, Long questionId, String version) {
        Paper paper = lockDraft(teacherId, paperId, version);
        Clazz clazz = clazzMapper.selectById(paper.getClazzId());
        Question q = questionMapper.selectById(questionId);
        boolean usable = q != null && q.getDeletedAt() == null && q.getAuditStatus() != null && q.getAuditStatus() != 0
                && ("PUBLIC".equals(q.getSource()) || ("CLASS".equals(q.getSource()) && clazz.getId().equals(q.getClazzId())));
        if (!usable) {
            throw BizException.badRequest("题目不存在或不可用");
        }
        Set<Long> inPaper = questionIdsOf(paperId);
        if (inPaper.contains(questionId)) {
            throw BizException.conflict("DUPLICATE_QUESTION", "同一份试卷内不能出现重复题目", null);
        }
        if (inPaper.size() >= MAX_QUESTIONS) {
            throw BizException.badRequest(PaperDtos.COUNT_MSG);
        }
        PaperQuestion pq = new PaperQuestion();
        pq.setPaperId(paperId);
        pq.setQuestionId(questionId);
        pq.setSeq(inPaper.size() + 1);
        pq.setScore(0);
        pqMapper.insert(pq);
        rebalance(paperId);
        return detail(paperMapper.selectById(paperId), null, false, null);
    }

    @Transactional
    public PaperDetail removeQuestion(Long teacherId, Long paperId, Long questionId, String version) {
        lockDraft(teacherId, paperId, version);
        PaperQuestion pq = requireInPaper(paperId, questionId);
        if (questionIdsOf(paperId).size() <= 1) {
            throw BizException.badRequest("试卷至少保留 1 题");
        }
        pqMapper.deleteById(pq.getId());
        rebalance(paperId);
        return detail(paperMapper.selectById(paperId), null, false, null);
    }

    @Transactional
    public PaperDetail rename(Long teacherId, Long paperId, String title, String version) {
        lockDraft(teacherId, paperId, version);
        paperMapper.update(null, new LambdaUpdateWrapper<Paper>().eq(Paper::getId, paperId).set(Paper::getTitle, title.trim()));
        return detail(paperMapper.selectById(paperId), null, false, null);
    }

    /** 复制为新草稿：已发布 / 已撤回的试卷内容不可改，要改内容就复制一份再编辑后重新发布 */
    @Transactional
    public PaperDetail copy(Long teacherId, Long paperId) {
        Paper src = requireOwn(teacherId, paperId);
        LocalDateTime now = LocalDateTime.now(clock);
        Paper p = new Paper();
        p.setType("HOMEWORK");
        p.setTitle(Texts.truncate(src.getTitle() + "（副本）", 64));
        p.setCreatorId(teacherId);
        p.setClazzId(src.getClazzId());
        p.setTotalScore(src.getTotalScore());
        p.setStatus(DRAFT);
        p.setSubmitCount(0);
        p.setStudentTotal(0);
        p.setCreateTime(now);
        p.setUpdateTime(now.withNano(0));
        paperMapper.insert(p);
        for (PaperQuestion pq : paperQuestions(paperId)) {
            PaperQuestion c = new PaperQuestion();
            c.setPaperId(p.getId());
            c.setQuestionId(pq.getQuestionId());
            c.setSeq(pq.getSeq());
            c.setScore(pq.getScore());
            pqMapper.insert(c);
        }
        return detail(paperMapper.selectById(p.getId()), null, false, null);
    }

    // ------------------------------------------------------------------ 内部

    /** 本人创建的作业卷；否则（含不存在）403 */
    public Paper requireOwn(Long teacherId, Long paperId) {
        Paper p = paperId == null ? null : paperMapper.selectById(paperId);
        if (p == null || !"HOMEWORK".equals(p.getType()) || !teacherId.equals(p.getCreatorId())) {
            throw BizException.forbidden();
        }
        return p;
    }

    /** 校验是草稿且版本一致，并把版本号向前推进（同一事务内持有行锁，防止并发编辑） */
    private Paper lockDraft(Long teacherId, Long paperId, String version) {
        Paper p = requireOwn(teacherId, paperId);
        if (p.getStatus() != DRAFT) {
            throw BizException.conflict("PAPER_LOCKED", "试卷已发布，内容不能修改；如需修改请复制为新草稿", p.getStatus());
        }
        LocalDateTime v;
        try {
            v = LocalDateTime.parse(version, VERSION_FORMAT);
        } catch (DateTimeParseException e) {
            throw BizException.badRequest("试卷版本号格式不正确，请刷新后重试");
        }
        if (paperMapper.bumpDraftVersion(paperId, v, LocalDateTime.now(clock).withNano(0)) == 0) {
            throw BizException.conflict("VERSION_CONFLICT", "试卷已被修改，请刷新后再编辑", null);
        }
        return paperMapper.selectById(paperId);
    }

    private PaperQuestion requireInPaper(Long paperId, Long questionId) {
        PaperQuestion pq = pqMapper.selectOne(new LambdaQueryWrapper<PaperQuestion>()
                .eq(PaperQuestion::getPaperId, paperId)
                .eq(PaperQuestion::getQuestionId, questionId));
        if (pq == null) {
            throw BizException.badRequest("该题不在试卷中");
        }
        return pq;
    }

    /** 增删题后重排题号并重新分配分值，总分保持不变 */
    private void rebalance(Long paperId) {
        List<PaperQuestion> pqs = paperQuestions(paperId);
        Paper paper = paperMapper.selectById(paperId);
        int[] scores = distribute(paper.getTotalScore(), pqs.size());
        for (int i = 0; i < pqs.size(); i++) {
            pqMapper.update(null, new LambdaUpdateWrapper<PaperQuestion>()
                    .eq(PaperQuestion::getId, pqs.get(i).getId())
                    .set(PaperQuestion::getSeq, i + 1)
                    .set(PaperQuestion::getScore, scores[i]));
        }
    }

    /** 总分平均分给每题，余数给前面的题，保证合计等于总分 */
    static int[] distribute(int total, int n) {
        int[] s = new int[n];
        for (int i = 0; i < n; i++) {
            s[i] = total / n + (i < total % n ? 1 : 0);
        }
        return s;
    }

    /** 题源：本班专属题库 + 公共题源；排除已下架与审核拒绝的题 */
    private List<Candidate> pool(Long subjectId, Long clazzId) {
        List<Question> qs = questionMapper.selectList(new LambdaQueryWrapper<Question>()
                .eq(Question::getSubjectId, subjectId)
                .isNull(Question::getDeletedAt)
                .in(Question::getAuditStatus, 1, 2)
                .and(w -> w.eq(Question::getSource, "PUBLIC")
                        .or(x -> x.eq(Question::getSource, "CLASS").eq(Question::getClazzId, clazzId))));
        Map<Long, Set<Long>> kps = kpsOf(qs.stream().map(Question::getId).toList());
        return qs.stream().map(q -> {
            Set<Long> k = new HashSet<>(kps.getOrDefault(q.getId(), Set.of()));
            if (q.getKpId() != null) k.add(q.getKpId());
            return new Candidate(q, k, "CLASS".equals(q.getSource()));
        }).toList();
    }

    private Map<Long, Set<Long>> kpsOf(List<Long> questionIds) {
        if (questionIds.isEmpty()) {
            return Map.of();
        }
        return questionKpMapper.selectList(new LambdaQueryWrapper<QuestionKp>().in(QuestionKp::getQuestionId, questionIds))
                .stream().collect(Collectors.groupingBy(QuestionKp::getQuestionId,
                        Collectors.mapping(QuestionKp::getKpId, Collectors.toSet())));
    }

    private static BigDecimal coverage(List<Candidate> picked, Map<Long, Set<Long>> subtreeOf) {
        long covered = subtreeOf.values().stream()
                .filter(sub -> picked.stream().anyMatch(c -> intersects(c.kps(), sub))).count();
        return BigDecimal.valueOf(covered).divide(BigDecimal.valueOf(subtreeOf.size()), 3, RoundingMode.HALF_UP);
    }

    private static boolean coversAny(Candidate c, Set<Long> uncoveredSelected, Map<Long, Set<Long>> subtreeOf) {
        return uncoveredSelected.stream().anyMatch(id -> intersects(c.kps(), subtreeOf.get(id)));
    }

    private static boolean intersects(Set<Long> a, Set<Long> b) {
        for (Long x : a) {
            if (b.contains(x)) return true;
        }
        return false;
    }

    private static String percent(BigDecimal ratio) {
        return ratio.movePointRight(2).setScale(0, RoundingMode.HALF_UP).toPlainString();
    }

    List<PaperQuestion> paperQuestions(Long paperId) {
        return pqMapper.selectList(new LambdaQueryWrapper<PaperQuestion>()
                .eq(PaperQuestion::getPaperId, paperId)
                .orderByAsc(PaperQuestion::getSeq, PaperQuestion::getId));
    }

    private Set<Long> questionIdsOf(Long paperId) {
        return paperQuestions(paperId).stream().map(PaperQuestion::getQuestionId).collect(Collectors.toSet());
    }

    private Map<Long, String> classNames(List<Long> ids) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        return clazzMapper.selectBatchIds(ids.stream().distinct().toList()).stream()
                .collect(Collectors.toMap(Clazz::getId, Clazz::getName));
    }

    PaperDetail detail(Paper p, BigDecimal coverage, boolean partial, String notice) {
        List<PaperQuestion> pqs = paperQuestions(p.getId());
        Map<Long, Question> questions = pqs.isEmpty() ? Map.of() : questionMapper.selectBatchIds(
                        pqs.stream().map(PaperQuestion::getQuestionId).toList()).stream()
                .collect(Collectors.toMap(Question::getId, Function.identity()));
        Map<Long, KnowledgePoint> kps = catalog.kpMap(questions.values().stream().map(Question::getKpId)
                .filter(Objects::nonNull).distinct().toList());
        List<PaperQuestionView> views = pqs.stream().map(pq -> {
            Question q = questions.get(pq.getQuestionId());
            KnowledgePoint kp = q == null || q.getKpId() == null ? null : kps.get(q.getKpId());
            return new PaperQuestionView(pq.getQuestionId(), pq.getSeq(), q == null ? null : q.getType(),
                    q == null ? null : q.getStem(), q == null ? null : wrongBook.parseOptions(q.getOptions()),
                    QuestionImageService.imageUrl(q),
                    q == null ? null : q.getAnswer(), q == null ? null : q.getAnalysis(), q == null ? null : q.getDifficulty(),
                    kp == null ? null : kp.getId(), kp == null ? null : kp.getName(), pq.getScore(),
                    q == null ? null : q.getSource());
        }).toList();
        String className = p.getClazzId() == null ? null : classNames(List.of(p.getClazzId())).get(p.getClazzId());
        return new PaperDetail(p.getId(), p.getTitle(), p.getClazzId(), className, p.getStatus(), statusText(p.getStatus()),
                p.getTotalScore(), pqs.size(), p.getUpdateTime() == null ? null : p.getUpdateTime().format(VERSION_FORMAT),
                coverage, partial, notice, p.getDeadline(), p.getPublishAt(), p.getWithdrawAt(), nz(p.getStudentTotal()),
                nz(p.getSubmitCount()), views);
    }

    static String statusText(Integer status) {
        if (status == null) return null;
        return switch (status) {
            case DRAFT -> "草稿";
            case PUBLISHED -> "已发布";
            default -> "已撤回";
        };
    }

    private static int nz(Integer v) {
        return v == null ? 0 : v;
    }

}
