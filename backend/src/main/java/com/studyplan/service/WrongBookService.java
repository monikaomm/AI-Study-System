package com.studyplan.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.studyplan.common.BizException;
import com.studyplan.common.PageResult;
import com.studyplan.common.Texts;
import com.studyplan.dto.WrongBookDtos.CategoryCount;
import com.studyplan.dto.WrongBookDtos.MergeRequest;
import com.studyplan.dto.WrongBookDtos.Stats;
import com.studyplan.dto.WrongBookDtos.SubjectCount;
import com.studyplan.dto.WrongBookDtos.TrashItem;
import com.studyplan.dto.WrongBookDtos.WrongDetail;
import com.studyplan.dto.WrongBookDtos.WrongItem;
import com.studyplan.entity.KnowledgePoint;
import com.studyplan.entity.Question;
import com.studyplan.entity.Subject;
import com.studyplan.entity.WrongCategory;
import com.studyplan.entity.WrongQuestion;
import com.studyplan.mapper.ClassMemberMapper;
import com.studyplan.mapper.QuestionMapper;
import com.studyplan.mapper.WrongCategoryMapper;
import com.studyplan.mapper.WrongQuestionMapper;

/**
 * 错题本（UC-S-04）以及做题、拍照录题对错题本的写入。
 * 口径：错题本只展示"已确认（recognize_status=1）且未删除"的错题，分类统计口径相同。
 * 所有按 id 的操作都校验归属：别人的错题与不存在的错题一律 403，不泄露存在性（S7）。
 */
@Service
public class WrongBookService {

    /** 逻辑删除后可恢复的天数 */
    public static final int RESTORE_DAYS = 30;
    public static final int EXPORT_MAX = 200;

    private static final BigDecimal ONE = BigDecimal.ONE.setScale(3);
    private static final BigDecimal CORRECT_GAIN = new BigDecimal("0.300");
    private static final BigDecimal MASTERED = new BigDecimal("0.800");

    private final WrongQuestionMapper wrongMapper;
    private final WrongCategoryMapper categoryMapper;
    private final QuestionMapper questionMapper;
    private final CatalogService catalog;
    private final ObjectMapper objectMapper;
    private final ClassMemberMapper classMemberMapper;
    private final Clock clock;

    public WrongBookService(WrongQuestionMapper wrongMapper, WrongCategoryMapper categoryMapper,
                            QuestionMapper questionMapper, CatalogService catalog, ObjectMapper objectMapper,
                            ClassMemberMapper classMemberMapper, Clock clock) {
        this.wrongMapper = wrongMapper;
        this.categoryMapper = categoryMapper;
        this.questionMapper = questionMapper;
        this.catalog = catalog;
        this.objectMapper = objectMapper;
        this.classMemberMapper = classMemberMapper;
        this.clock = clock;
    }

    // ------------------------------------------------------------------ 做题时写入

    /**
     * 做题答错：已有同题错题则累计次数、掌握度减半；否则新建一条（来源 EXAM，直接为已确认）。
     * 掌握度为简化规则：答错减半，重做答对 +0.3，≥0.8 视为已掌握。
     */
    public Long recordWrongAnswer(Long studentId, Question q, String myAnswer, LocalDateTime now) {
        WrongQuestion existing = activeByQuestion(studentId, q.getId());
        if (existing != null) {
            BigDecimal mastery = existing.getMastery().multiply(new BigDecimal("0.5")).setScale(3, RoundingMode.HALF_UP);
            wrongMapper.update(null, new LambdaUpdateWrapper<WrongQuestion>()
                    .eq(WrongQuestion::getId, existing.getId())
                    .setSql("repeat_count = repeat_count + 1")
                    .set(WrongQuestion::getMyAnswer, myAnswer)
                    .set(WrongQuestion::getMastery, mastery)
                    .set(WrongQuestion::getMasteryStatus, 0)
                    .set(WrongQuestion::getLastReviewAt, now));
            return existing.getId();
        }
        WrongQuestion wq = new WrongQuestion();
        wq.setStudentId(studentId);
        wq.setQuestionId(q.getId());
        wq.setSubjectId(q.getSubjectId());
        wq.setKpId(q.getKpId());
        wq.setQuestionType(q.getType());
        wq.setChapter(q.getChapter());
        wq.setSource("EXAM");
        wq.setStemSnapshot(q.getStem());
        wq.setMyAnswer(myAnswer);
        wq.setCorrectAnswer(q.getAnswer());
        wq.setRecognizeStatus(1);
        wq.setRetryCount(0);
        wq.setMastery(BigDecimal.ZERO.setScale(3));
        wq.setMasteryStatus(0);
        wq.setRepeatCount(1);
        wq.setFirstAt(now);
        wrongMapper.insert(wq);
        return wq.getId();
    }

    /** 重做答对：若该题在错题本中，掌握度提升；返回是否有错题被更新 */
    public boolean recordCorrectAnswer(Long studentId, Long questionId, LocalDateTime now) {
        WrongQuestion existing = activeByQuestion(studentId, questionId);
        if (existing == null) {
            return false;
        }
        BigDecimal mastery = existing.getMastery().add(CORRECT_GAIN).min(ONE);
        wrongMapper.update(null, new LambdaUpdateWrapper<WrongQuestion>()
                .eq(WrongQuestion::getId, existing.getId())
                .set(WrongQuestion::getMastery, mastery)
                .set(WrongQuestion::getMasteryStatus, mastery.compareTo(MASTERED) >= 0 ? 2 : 1)
                .set(WrongQuestion::getLastReviewAt, now));
        return true;
    }

    /** 按该学生全量重算 wrong_category（见 WrongCategoryMapper 说明），并刷新教师名单上的错题数缓存 */
    public void recount(Long studentId) {
        categoryMapper.deleteByStudent(studentId);
        categoryMapper.rebuildForStudent(studentId);
        classMemberMapper.refreshWrongCount(studentId);
    }

    /** questionId → 错题本中对应的错题 id（只含已确认且未删除的） */
    public Map<Long, Long> activeIdsByQuestion(Long studentId, List<Long> questionIds) {
        if (questionIds.isEmpty()) {
            return Map.of();
        }
        Map<Long, Long> map = new HashMap<>();
        for (WrongQuestion wq : wrongMapper.selectList(active(studentId).in(WrongQuestion::getQuestionId, questionIds)
                .orderByAsc(WrongQuestion::getId))) {
            map.put(wq.getQuestionId(), wq.getId());
        }
        return map;
    }

    public WrongQuestion activeByQuestion(Long studentId, Long questionId) {
        return wrongMapper.selectOne(active(studentId)
                .eq(WrongQuestion::getQuestionId, questionId)
                .orderByDesc(WrongQuestion::getId)
                .last("LIMIT 1"));
    }

    // ------------------------------------------------------------------ 错题本查询

    public PageResult<WrongItem> list(Long studentId, Long subjectId, String questionType, String chapter,
                                      Integer masteryStatus, String source, boolean oldestFirst, long page, long size) {
        return list(studentId, subjectId, questionType, chapter, masteryStatus, source, null, null, oldestFirst, page, size);
    }

    /** 同上，另可按首次录入日期筛选（含首尾两天，UC-S-07 / UC-P-05 按时间筛选） */
    public PageResult<WrongItem> list(Long studentId, Long subjectId, String questionType, String chapter,
                                      Integer masteryStatus, String source, LocalDate from, LocalDate to,
                                      boolean oldestFirst, long page, long size) {
        checkRange(from, to);
        LambdaQueryWrapper<WrongQuestion> q = active(studentId)
                .ge(from != null, WrongQuestion::getFirstAt, from == null ? null : from.atStartOfDay())
                .lt(to != null, WrongQuestion::getFirstAt, to == null ? null : to.plusDays(1).atStartOfDay())
                .eq(subjectId != null, WrongQuestion::getSubjectId, subjectId)
                .eq(questionType != null, WrongQuestion::getQuestionType, questionType)
                .eq(masteryStatus != null, WrongQuestion::getMasteryStatus, masteryStatus)
                .eq(source != null, WrongQuestion::getSource, source);
        if (chapter != null) {
            if (CatalogService.UNCLASSIFIED.equals(chapter)) {
                q.and(w -> w.isNull(WrongQuestion::getChapter).or().eq(WrongQuestion::getChapter, ""));
            } else {
                q.eq(WrongQuestion::getChapter, chapter);
            }
        }
        if (oldestFirst) {
            q.orderByAsc(WrongQuestion::getFirstAt, WrongQuestion::getId);
        } else {
            q.orderByDesc(WrongQuestion::getFirstAt, WrongQuestion::getId);
        }
        Page<WrongQuestion> p = wrongMapper.selectPage(new Page<>(page, size), q);
        Map<Long, Subject> subjects = catalog.subjectMap();
        Map<Long, KnowledgePoint> kps = catalog.kpMap(p.getRecords().stream()
                .map(WrongQuestion::getKpId).filter(Objects::nonNull).distinct().toList());
        List<WrongItem> items = p.getRecords().stream().map(w -> new WrongItem(
                w.getId(), w.getStemSnapshot(), w.getSubjectId(), subjectName(subjects, w.getSubjectId()),
                w.getQuestionType(), chapterOrDefault(w.getChapter()), w.getKpId(), kpName(kps, w.getKpId()),
                w.getSource(), w.getMasteryStatus(), w.getMastery(), w.getRepeatCount(), w.getWrongReason(),
                w.getFirstAt(), w.getFileId() != null)).toList();
        return new PageResult<>(items, p.getTotal(), p.getCurrent(), p.getSize());
    }

    /**
     * 导出 / 打印用（UC-S-07 / UC-P-05）：按筛选条件取完整的错题（题干、选项、我的答案、正确答案、解析），
     * 按录入时间正序；一次最多 {@value #EXPORT_MAX} 道，超过返回 400 提示缩小范围。
     */
    public List<WrongDetail> export(Long studentId, Long subjectId, String questionType, Integer masteryStatus,
                                    LocalDate from, LocalDate to) {
        checkRange(from, to);
        LambdaQueryWrapper<WrongQuestion> q = active(studentId)
                .eq(subjectId != null, WrongQuestion::getSubjectId, subjectId)
                .eq(questionType != null, WrongQuestion::getQuestionType, questionType)
                .eq(masteryStatus != null, WrongQuestion::getMasteryStatus, masteryStatus)
                .ge(from != null, WrongQuestion::getFirstAt, from == null ? null : from.atStartOfDay())
                .lt(to != null, WrongQuestion::getFirstAt, to == null ? null : to.plusDays(1).atStartOfDay());
        long count = wrongMapper.selectCount(q);
        if (count > EXPORT_MAX) {
            throw new BizException(HttpStatus.BAD_REQUEST, "EXPORT_TOO_MANY",
                    "符合条件的错题有 " + count + " 道，一次最多导出 " + EXPORT_MAX + " 道，请缩小科目或时间范围", count);
        }
        q.orderByAsc(WrongQuestion::getFirstAt, WrongQuestion::getId);
        return wrongMapper.selectList(q).stream().map(this::toDetail).toList();
    }

    private static void checkRange(LocalDate from, LocalDate to) {
        if (from != null && to != null && from.isAfter(to)) {
            throw BizException.badRequest("开始日期不能晚于结束日期");
        }
    }

    public WrongDetail detail(Long studentId, Long id) {
        return toDetail(requireActive(studentId, id));
    }

    public Stats stats(Long studentId) {
        List<WrongCategory> rows = categoryMapper.selectList(new LambdaQueryWrapper<WrongCategory>()
                .eq(WrongCategory::getStudentId, studentId)
                .gt(WrongCategory::getCnt, 0)
                .orderByAsc(WrongCategory::getSubjectId, WrongCategory::getType, WrongCategory::getChapter));
        Map<Long, Subject> subjects = catalog.subjectMap();
        Map<Long, Integer> bySubject = new LinkedHashMap<>();
        rows.forEach(r -> bySubject.merge(r.getSubjectId(), r.getCnt(), Integer::sum));
        int total = bySubject.values().stream().mapToInt(Integer::intValue).sum();
        return new Stats(total,
                bySubject.entrySet().stream()
                        .map(e -> new SubjectCount(e.getKey(), subjectName(subjects, e.getKey()), e.getValue())).toList(),
                rows.stream().map(r -> new CategoryCount(r.getSubjectId(), subjectName(subjects, r.getSubjectId()),
                        r.getType(), r.getChapter(), r.getCnt())).toList());
    }

    public List<TrashItem> trash(Long studentId) {
        LocalDateTime since = LocalDateTime.now(clock).minusDays(RESTORE_DAYS);
        Map<Long, Subject> subjects = catalog.subjectMap();
        return wrongMapper.selectList(new LambdaQueryWrapper<WrongQuestion>()
                        .eq(WrongQuestion::getStudentId, studentId)
                        .eq(WrongQuestion::getRecognizeStatus, 1)
                        .ge(WrongQuestion::getDeletedAt, since)
                        .orderByDesc(WrongQuestion::getDeletedAt))
                .stream()
                .filter(w -> !isMergedAway(w.getId()))
                .map(w -> new TrashItem(w.getId(), w.getStemSnapshot(), subjectName(subjects, w.getSubjectId()),
                        w.getQuestionType(), w.getDeletedAt(), w.getDeletedAt().plusDays(RESTORE_DAYS)))
                .toList();
    }

    // ------------------------------------------------------------------ 错题本操作

    @Transactional
    public WrongDetail setReason(Long studentId, Long id, String reason) {
        WrongQuestion wq = requireActive(studentId, id);
        wrongMapper.update(null, new LambdaUpdateWrapper<WrongQuestion>()
                .eq(WrongQuestion::getId, wq.getId())
                .set(WrongQuestion::getWrongReason, reason));
        return detail(studentId, id);
    }

    /** 修改知识点：同步章节（取顶层知识点名），分类统计随之重算 */
    @Transactional
    public WrongDetail setKnowledgePoint(Long studentId, Long id, Long kpId) {
        WrongQuestion wq = requireActive(studentId, id);
        Long subjectId = wq.getSubjectId();
        KnowledgePoint kp = subjectId != null ? catalog.requireKp(kpId, subjectId) : requireAnyKp(kpId);
        wrongMapper.update(null, new LambdaUpdateWrapper<WrongQuestion>()
                .eq(WrongQuestion::getId, wq.getId())
                .set(WrongQuestion::getKpId, kp.getId())
                .set(WrongQuestion::getSubjectId, kp.getSubjectId())
                .set(WrongQuestion::getChapter, catalog.chapterOf(kp)));
        recount(studentId);
        return detail(studentId, id);
    }

    /** 批量逻辑删除，单次 1~50 条；任一条不属于本人则整批拒绝 */
    @Transactional
    public int batchDelete(Long studentId, List<Long> ids) {
        List<Long> distinct = ids.stream().distinct().toList();
        long owned = wrongMapper.selectCount(active(studentId).in(WrongQuestion::getId, distinct));
        if (owned != distinct.size()) {
            throw BizException.forbidden();
        }
        wrongMapper.update(null, new LambdaUpdateWrapper<WrongQuestion>()
                .in(WrongQuestion::getId, distinct)
                .set(WrongQuestion::getDeletedAt, LocalDateTime.now(clock)));
        recount(studentId);
        return distinct.size();
    }

    @Transactional
    public WrongDetail restore(Long studentId, Long id) {
        WrongQuestion wq = wrongMapper.selectOne(new LambdaQueryWrapper<WrongQuestion>()
                .eq(WrongQuestion::getId, id)
                .eq(WrongQuestion::getStudentId, studentId)
                .eq(WrongQuestion::getRecognizeStatus, 1)
                .isNotNull(WrongQuestion::getDeletedAt));
        if (wq == null) {
            throw BizException.forbidden();
        }
        if (wq.getDeletedAt().isBefore(LocalDateTime.now(clock).minusDays(RESTORE_DAYS))) {
            throw new BizException(HttpStatus.GONE, "RESTORE_EXPIRED", "删除已超过 " + RESTORE_DAYS + " 天，无法恢复");
        }
        if (isMergedAway(id)) {
            throw BizException.conflict("ALREADY_MERGED", "该错题已合并到其他错题，无法单独恢复", null);
        }
        wrongMapper.update(null, new LambdaUpdateWrapper<WrongQuestion>()
                .eq(WrongQuestion::getId, id)
                .set(WrongQuestion::getDeletedAt, null));
        recount(studentId);
        return detail(studentId, id);
    }

    /**
     * 合并重复错题：source 并入 target，累计答错次数，source 逻辑删除。
     * 题干不同（且不是同一道题）时先返回 409 MERGE_NEEDS_CONFIRM，前端二次确认后带 confirm=true 重试（E4）。
     */
    @Transactional
    public WrongDetail merge(Long studentId, MergeRequest req) {
        if (req.targetId().equals(req.sourceId())) {
            throw BizException.badRequest("不能与自己合并");
        }
        WrongQuestion target = requireActive(studentId, req.targetId());
        WrongQuestion source = requireActive(studentId, req.sourceId());
        boolean sameQuestion = target.getQuestionId() != null && target.getQuestionId().equals(source.getQuestionId());
        boolean sameStem = Texts.normalizeStem(target.getStemSnapshot()).equals(Texts.normalizeStem(source.getStemSnapshot()));
        if (!sameQuestion && !sameStem && !req.confirm()) {
            throw BizException.conflict("MERGE_NEEDS_CONFIRM", "题干差异较大，确认合并？",
                    Map.of("targetStem", nullToEmpty(target.getStemSnapshot()), "sourceStem", nullToEmpty(source.getStemSnapshot())));
        }
        mergeInto(target, source.getId(), source.getRepeatCount(), earlier(target.getFirstAt(), source.getFirstAt()));
        wrongMapper.update(null, new LambdaUpdateWrapper<WrongQuestion>()
                .eq(WrongQuestion::getId, source.getId())
                .set(WrongQuestion::getDeletedAt, LocalDateTime.now(clock)));
        recount(studentId);
        return detail(studentId, target.getId());
    }

    /** 供拍照录题"合并到已有错题"复用 */
    void mergeInto(WrongQuestion target, Long sourceId, int repeatCount, LocalDateTime firstAt) {
        wrongMapper.update(null, new LambdaUpdateWrapper<WrongQuestion>()
                .eq(WrongQuestion::getId, target.getId())
                .setSql("repeat_count = repeat_count + " + Math.max(1, repeatCount))
                .set(WrongQuestion::getMergedFromId, sourceId)
                .set(WrongQuestion::getFirstAt, firstAt));
    }

    public WrongQuestion requireActive(Long studentId, Long id) {
        WrongQuestion wq = id == null ? null : wrongMapper.selectOne(active(studentId).eq(WrongQuestion::getId, id));
        if (wq == null) {
            throw BizException.forbidden();
        }
        return wq;
    }

    WrongDetail toDetail(WrongQuestion w) {
        Question q = w.getQuestionId() == null ? null : questionMapper.selectById(w.getQuestionId());
        boolean removed = w.getQuestionId() != null && (q == null || q.getDeletedAt() != null);
        Question live = removed ? null : q;
        Map<Long, Subject> subjects = catalog.subjectMap();
        Map<Long, KnowledgePoint> kps = catalog.kpMap(w.getKpId() == null ? List.of() : List.of(w.getKpId()));
        return new WrongDetail(w.getId(), w.getStemSnapshot(), live == null ? null : parseOptions(live.getOptions()),
                w.getMyAnswer(), w.getCorrectAnswer(), live == null ? null : live.getAnalysis(), removed,
                w.getQuestionId(), w.getSubjectId(), subjectName(subjects, w.getSubjectId()), w.getQuestionType(),
                chapterOrDefault(w.getChapter()), w.getKpId(), kpName(kps, w.getKpId()), w.getSource(),
                w.getFileId() == null ? null : "/api/files/" + w.getFileId(), w.getWrongReason(), w.getMastery(),
                w.getMasteryStatus(), w.getRepeatCount(), w.getFirstAt(), w.getLastReviewAt(), w.getMergedFromId());
    }

    public List<String> parseOptions(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readValue(json, new TypeReference<List<String>>() { });
        } catch (Exception e) {
            return null;
        }
    }

    private boolean isMergedAway(Long id) {
        return wrongMapper.selectCount(new LambdaQueryWrapper<WrongQuestion>().eq(WrongQuestion::getMergedFromId, id)) > 0;
    }

    private KnowledgePoint requireAnyKp(Long kpId) {
        Map<Long, KnowledgePoint> m = catalog.kpMap(List.of(kpId));
        KnowledgePoint kp = m.get(kpId);
        if (kp == null) {
            throw BizException.badRequest("知识点不存在或不属于该科目");
        }
        return kp;
    }

    private static LambdaQueryWrapper<WrongQuestion> active(Long studentId) {
        return new LambdaQueryWrapper<WrongQuestion>()
                .eq(WrongQuestion::getStudentId, studentId)
                .eq(WrongQuestion::getRecognizeStatus, 1)
                .isNull(WrongQuestion::getDeletedAt);
    }

    static String subjectName(Map<Long, Subject> subjects, Long id) {
        Subject s = id == null ? null : subjects.get(id);
        return s == null ? null : s.getName();
    }

    static String kpName(Map<Long, KnowledgePoint> kps, Long id) {
        KnowledgePoint k = id == null ? null : kps.get(id);
        return k == null ? null : k.getName();
    }

    static String chapterOrDefault(String chapter) {
        return chapter == null || chapter.isBlank() ? CatalogService.UNCLASSIFIED : chapter;
    }

    private static LocalDateTime earlier(LocalDateTime a, LocalDateTime b) {
        if (a == null) return b;
        if (b == null) return a;
        return a.isBefore(b) ? a : b;
    }

    private static String nullToEmpty(String s) {
        return s == null ? "" : s;
    }
}
