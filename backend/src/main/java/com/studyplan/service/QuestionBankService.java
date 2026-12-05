package com.studyplan.service;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.studyplan.common.BizException;
import com.studyplan.common.PageResult;
import com.studyplan.common.Texts;
import com.studyplan.dto.QuestionBankDtos.BankQuestion;
import com.studyplan.dto.QuestionBankDtos.DuplicateHint;
import com.studyplan.dto.QuestionBankDtos.ImportResult;
import com.studyplan.dto.QuestionBankDtos.QuestionInput;
import com.studyplan.dto.QuestionBankDtos.RowError;
import com.studyplan.entity.Clazz;
import com.studyplan.entity.KnowledgePoint;
import com.studyplan.entity.PaperQuestion;
import com.studyplan.entity.Question;
import com.studyplan.entity.QuestionAudit;
import com.studyplan.entity.QuestionKp;
import com.studyplan.entity.Subject;
import com.studyplan.mapper.PaperQuestionMapper;
import com.studyplan.mapper.QuestionAuditMapper;
import com.studyplan.mapper.QuestionKpMapper;
import com.studyplan.mapper.QuestionMapper;

/**
 * 班级专属题库（UC-T-09）与上传题目（UC-T-10）。
 * <ul>
 *   <li>只有班主任（班级创建者）能看和改本班题库，其他人 403（与班级管理一致）；</li>
 *   <li>新题 source=CLASS、clazz_id=本班，审核状态"未审核可用"并记一条待审核记录（管理员审核为 P2，决策 D4）；
 *       组卷（本班题优先）和本班学生的自主练习会直接用到；</li>
 *   <li>题干与本班可用题（公共题 + 本班题）相同视为疑似重复，先 409 提示，确认后仍可新增（E3）；</li>
 *   <li>已被试卷用过的题不能再改题型 / 题干 / 选项 / 答案，避免已交的作答与批改结果对不上。</li>
 * </ul>
 */
@Service
public class QuestionBankService {

    static final int IMPORT_MAX_ROWS = 1000;
    static final long IMPORT_MAX_BYTES = 2L * 1024 * 1024;
    private static final int MAX_OPTIONS = 6;
    private static final int OPTIONS_JSON_MAX = 512;
    private static final List<String> OPTION_COLUMNS = List.of("选项A", "选项B", "选项C", "选项D", "选项E", "选项F");
    private static final List<String> REQUIRED_COLUMNS = List.of("题型", "知识点", "难度", "题干", "答案");
    private static final Map<String, String> TYPE_BY_LABEL = Map.ofEntries(
            Map.entry("单选", "CHOICE"), Map.entry("单选题", "CHOICE"), Map.entry("CHOICE", "CHOICE"),
            Map.entry("多选", "MULTI"), Map.entry("多选题", "MULTI"), Map.entry("MULTI", "MULTI"),
            Map.entry("填空", "FILL"), Map.entry("填空题", "FILL"), Map.entry("FILL", "FILL"),
            Map.entry("主观", "SUBJECTIVE"), Map.entry("主观题", "SUBJECTIVE"), Map.entry("解答", "SUBJECTIVE"),
            Map.entry("解答题", "SUBJECTIVE"), Map.entry("SUBJECTIVE", "SUBJECTIVE"));

    private final QuestionMapper questionMapper;
    private final QuestionKpMapper qkpMapper;
    private final QuestionAuditMapper auditMapper;
    private final PaperQuestionMapper pqMapper;
    private final ClassService classService;
    private final CatalogService catalog;
    private final WrongBookService wrongBook;
    private final QuestionImageService questionImages;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public QuestionBankService(QuestionMapper questionMapper, QuestionKpMapper qkpMapper, QuestionAuditMapper auditMapper,
                               PaperQuestionMapper pqMapper, ClassService classService, CatalogService catalog,
                               WrongBookService wrongBook, QuestionImageService questionImages, ObjectMapper objectMapper,
                               Clock clock) {
        this.questionMapper = questionMapper;
        this.qkpMapper = qkpMapper;
        this.auditMapper = auditMapper;
        this.pqMapper = pqMapper;
        this.classService = classService;
        this.catalog = catalog;
        this.wrongBook = wrongBook;
        this.questionImages = questionImages;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    /** 校验通过、可以落库的一道题 */
    private record Prepared(KnowledgePoint kp, String type, int difficulty, String stem, String optionsJson,
                            String answer, String analysis) {
    }

    // ------------------------------------------------------------------ 查看

    /** scope=CLASS 只看本班自建；ALL 看本班可用的全部题（公共题 + 本班题） */
    public PageResult<BankQuestion> list(Long teacherId, Long clazzId, String scope, Long subjectId, Long kpId,
                                         String type, String keyword, long page, long size) {
        Clazz c = classService.requireOwned(teacherId, clazzId);
        LambdaQueryWrapper<Question> q = new LambdaQueryWrapper<Question>().isNull(Question::getDeletedAt);
        if ("CLASS".equals(scope)) {
            q.eq(Question::getSource, "CLASS").eq(Question::getClazzId, c.getId());
        } else {
            usableIn(q, c.getId());
        }
        q.eq(subjectId != null, Question::getSubjectId, subjectId)
                .eq(type != null, Question::getType, type);
        if (kpId != null) {
            KnowledgePoint kp = catalog.kpMap(List.of(kpId)).get(kpId);
            if (kp == null) {
                throw BizException.badRequest("知识点不存在");
            }
            q.in(Question::getKpId, catalog.subtreeIds(kp));
        }
        String kw = Texts.trimToNull(keyword);
        if (kw != null) {
            q.like(Question::getStem, kw);
        }
        // 本班自建的排在前面，再按新到旧
        q.last("ORDER BY (source = 'CLASS') DESC, id DESC");
        Page<Question> p = questionMapper.selectPage(new Page<>(page, size), q);
        return new PageResult<>(views(c, p.getRecords()), p.getTotal(), page, size);
    }

    // ------------------------------------------------------------------ 录入 / 修改 / 删除

    /** 管理员录入已核验的公共题源，复用教师录题的全部题型/答案校验。 */
    @Transactional
    public BankQuestion createPublic(Long adminId, QuestionInput in) {
        Clazz scope = new Clazz();
        Prepared prepared = prepare(scope, in);
        if (!in.confirmDuplicate()) {
            boolean duplicate = questionMapper.selectList(new LambdaQueryWrapper<Question>()
                    .eq(Question::getSource, "PUBLIC").eq(Question::getSubjectId, prepared.kp().getSubjectId())
                    .isNull(Question::getDeletedAt)).stream()
                    .anyMatch(q -> Texts.normalizeStem(q.getStem()).equals(Texts.normalizeStem(prepared.stem())));
            if (duplicate) throw BizException.conflict("DUPLICATE_STEM", "公共题库中已有相同题干", null);
        }
        Question question = insert(adminId, scope, prepared, LocalDateTime.now(clock), true, null);
        return views(scope, List.of(question)).get(0);
    }

    /** 只校验班级归属，供整卷识别等"不入库"的操作复用 */
    public void assertOwnedClass(Long teacherId, Long clazzId) {
        classService.requireOwned(teacherId, clazzId);
    }

    /** 整卷识别勾选后的批量入库：一道失败整批回滚，避免只进去一半 */
    @Transactional
    public List<BankQuestion> createBatch(Long teacherId, Long clazzId, List<QuestionInput> items) {
        return createBatch(teacherId, clazzId, items, Map.of());
    }

    @Transactional
    public List<BankQuestion> createBatch(Long teacherId, Long clazzId, List<QuestionInput> items,
                                          Map<String, List<MultipartFile>> files) {
        Clazz c = classService.requireOwned(teacherId, clazzId);
        Set<String> matched = new HashSet<>();
        for (QuestionInput in : items) {
            String part = in.imagePart();
            if (part != null && (!matched.add(part) || files.getOrDefault(part, List.of()).size() != 1)) {
                throw BizException.badRequest("每道题只能关联一张单独上传的配图");
            }
        }
        if (!files.keySet().equals(matched)) {
            throw BizException.badRequest("存在未关联题目的配图");
        }

        List<Question> created = new ArrayList<>(items.size());
        for (QuestionInput in : items) {
            MultipartFile image = in.imagePart() == null ? null : files.get(in.imagePart()).get(0);
            created.add(createClassQuestion(teacherId, c, in, image));
        }
        return views(c, created);
    }

    @Transactional
    public BankQuestion create(Long teacherId, Long clazzId, QuestionInput in) {
        Clazz c = classService.requireOwned(teacherId, clazzId);
        return views(c, List.of(createClassQuestion(teacherId, c, in, null))).get(0);
    }

    private Question createClassQuestion(Long teacherId, Clazz c, QuestionInput in, MultipartFile image) {
        Prepared p = prepare(c, in);
        if (!in.confirmDuplicate()) {
            Question dup = existingStems(c, p.kp().getSubjectId(), null).get(Texts.normalizeStem(p.stem()));
            if (dup != null) {
                throw BizException.conflict("DUPLICATE_STEM", "疑似重复题目：题库里已有一道题干相同的题，仍要新增？",
                        new DuplicateHint(dup.getId(), dup.getStem()));
            }
        }
        String imageKey = image == null ? null : questionImages.save(c.getId(), image);
        return insert(teacherId, c, p, LocalDateTime.now(clock), false, imageKey);
    }

    @Transactional
    public BankQuestion update(Long teacherId, Long clazzId, Long id, QuestionInput in) {
        Clazz c = classService.requireOwned(teacherId, clazzId);
        Question old = requireMine(c, id);
        Prepared p = prepare(c, in);
        boolean contentChanged = !Objects.equals(old.getType(), p.type())
                || !Objects.equals(old.getStem(), p.stem())
                || !Objects.equals(old.getOptions(), p.optionsJson())
                || !Objects.equals(old.getAnswer(), p.answer());
        if (contentChanged && inUse(List.of(id)).contains(id)) {
            throw BizException.conflict("QUESTION_IN_USE",
                    "这道题已被试卷使用，不能再改题型、题干、选项和答案；可以改知识点、难度和解析，或删除后重新录入", null);
        }
        if (!in.confirmDuplicate() && !Texts.normalizeStem(old.getStem()).equals(Texts.normalizeStem(p.stem()))) {
            Question dup = existingStems(c, p.kp().getSubjectId(), id).get(Texts.normalizeStem(p.stem()));
            if (dup != null) {
                throw BizException.conflict("DUPLICATE_STEM", "疑似重复题目：题库里已有一道题干相同的题，仍要保存？",
                        new DuplicateHint(dup.getId(), dup.getStem()));
            }
        }
        questionMapper.update(null, new LambdaUpdateWrapper<Question>()
                .eq(Question::getId, id)
                .set(Question::getSubjectId, p.kp().getSubjectId())
                .set(Question::getKpId, p.kp().getId())
                .set(Question::getChapter, catalog.chapterOf(p.kp()))
                .set(Question::getType, p.type())
                .set(Question::getDifficulty, p.difficulty())
                .set(Question::getStem, p.stem())
                .set(Question::getOptions, p.optionsJson())
                .set(Question::getAnswer, p.answer())
                .set(Question::getAnalysis, p.analysis())
                .set(Question::getUpdateTime, LocalDateTime.now(clock)));
        if (!Objects.equals(old.getKpId(), p.kp().getId())) {
            qkpMapper.delete(new LambdaQueryWrapper<QuestionKp>().eq(QuestionKp::getQuestionId, id));
            insertKp(id, p.kp().getId());
        }
        return views(c, List.of(questionMapper.selectById(id))).get(0);
    }

    /** 逻辑删除：已组进试卷的题仍能在原试卷里看到，但不会再被组卷和练习抽到 */
    @Transactional
    public void delete(Long teacherId, Long clazzId, Long id) {
        Clazz c = classService.requireOwned(teacherId, clazzId);
        requireMine(c, id);
        questionMapper.update(null, new LambdaUpdateWrapper<Question>()
                .eq(Question::getId, id)
                .set(Question::getDeletedAt, LocalDateTime.now(clock)));
    }

    // ------------------------------------------------------------------ 批量导入（CSV）

    /**
     * 导入 CSV（第 1 行表头：题型,知识点,难度,题干,选项A~选项F,答案,解析；选项与解析列可省略）。
     * 有任何一行不合格就整批不导入，返回 400 IMPORT_INVALID 与问题行清单（E2）；
     * 有疑似重复的行先返回 409 IMPORT_DUPLICATES（data 为行号），确认后带 confirm=true 全部导入（E3）。
     */
    @Transactional
    public ImportResult importCsv(Long teacherId, Long clazzId, Long subjectId, MultipartFile file, boolean confirm) {
        Clazz c = classService.requireOwned(teacherId, clazzId);
        Long sid = subjectId != null ? subjectId : c.getSubjectId();
        if (sid == null) {
            throw BizException.badRequest("请选择科目");
        }
        Subject subject = catalog.requireSubject(sid);
        if (c.getSubjectId() != null && !c.getSubjectId().equals(sid)) {
            throw BizException.badRequest("只能导入本班科目的题目");
        }
        List<List<String>> rows = parseCsv(readText(file));
        if (rows.isEmpty()) {
            throw invalid(List.of(new RowError(1, "缺少表头")));
        }
        Map<String, Integer> col = header(rows.get(0));

        Map<String, KnowledgePoint> kpByName = new HashMap<>();
        for (KnowledgePoint kp : catalog.knowledgePoints(subject.getId())) {
            kpByName.putIfAbsent(kp.getName().trim(), kp);
        }
        List<Integer> lineNos = new ArrayList<>();
        List<Prepared> prepared = new ArrayList<>();
        List<RowError> errors = new ArrayList<>();
        for (int i = 1; i < rows.size(); i++) {
            List<String> r = rows.get(i);
            if (r.stream().allMatch(v -> v == null || v.isBlank())) {
                continue; // 空行（Excel 常在末尾多留几行）
            }
            if (lineNos.size() >= IMPORT_MAX_ROWS) {
                throw BizException.badRequest("一次最多导入 " + IMPORT_MAX_ROWS + " 道题，请拆成几个文件");
            }
            int lineNo = i + 1;
            lineNos.add(lineNo);
            try {
                prepared.add(prepare(c, rowInput(r, col, kpByName, subject)));
            } catch (BizException e) {
                errors.add(new RowError(lineNo, e.getMessage()));
                prepared.add(null);
            }
        }
        if (lineNos.isEmpty()) {
            throw BizException.badRequest("文件里没有题目");
        }
        if (!errors.isEmpty()) {
            throw invalid(errors);
        }

        Map<String, Question> existing = existingStems(c, subject.getId(), null);
        Set<String> seen = new HashSet<>();
        List<Integer> dupRows = new ArrayList<>();
        for (int i = 0; i < prepared.size(); i++) {
            String key = Texts.normalizeStem(prepared.get(i).stem());
            if (existing.containsKey(key) || !seen.add(key)) {
                dupRows.add(lineNos.get(i));
            }
        }
        if (!dupRows.isEmpty() && !confirm) {
            String list = dupRows.stream().limit(10).map(String::valueOf).collect(Collectors.joining("、"));
            throw BizException.conflict("IMPORT_DUPLICATES",
                    "第 " + list + (dupRows.size() > 10 ? " 等 " + dupRows.size() : "") + " 行与已有题目题干相同，仍要导入？", dupRows);
        }
        LocalDateTime now = LocalDateTime.now(clock);
        prepared.forEach(p -> insert(teacherId, c, p, now));
        return new ImportResult(prepared.size(), dupRows);
    }

    // ------------------------------------------------------------------ 内部

    /** 本班可用的题：未下架的公共题 + 本班自建题（与组卷、练习口径一致） */
    private static void usableIn(LambdaQueryWrapper<Question> q, Long clazzId) {
        q.and(w -> w.and(x -> x.eq(Question::getSource, "PUBLIC").in(Question::getAuditStatus, 1, 2))
                .or(x -> x.eq(Question::getSource, "CLASS").eq(Question::getClazzId, clazzId)));
    }

    private Question requireMine(Clazz c, Long id) {
        Question q = id == null ? null : questionMapper.selectById(id);
        if (q == null || q.getDeletedAt() != null || !"CLASS".equals(q.getSource()) || !c.getId().equals(q.getClazzId())) {
            throw BizException.forbidden();
        }
        return q;
    }

    /** 题干规范化后 → 题目（同科目、本班可用的题；exceptId 为修改时的自己） */
    private Map<String, Question> existingStems(Clazz c, Long subjectId, Long exceptId) {
        LambdaQueryWrapper<Question> q = new LambdaQueryWrapper<Question>()
                .select(Question::getId, Question::getStem)
                .isNull(Question::getDeletedAt)
                .eq(Question::getSubjectId, subjectId)
                .ne(exceptId != null, Question::getId, exceptId);
        usableIn(q, c.getId());
        Map<String, Question> map = new HashMap<>();
        questionMapper.selectList(q).forEach(x -> map.putIfAbsent(Texts.normalizeStem(x.getStem()), x));
        return map;
    }

    private Set<Long> inUse(List<Long> ids) {
        if (ids.isEmpty()) {
            return Set.of();
        }
        return pqMapper.selectList(new LambdaQueryWrapper<PaperQuestion>()
                        .select(PaperQuestion::getQuestionId)
                        .in(PaperQuestion::getQuestionId, ids)).stream()
                .map(PaperQuestion::getQuestionId).collect(Collectors.toSet());
    }

    /** 统一校验录入与导入的一道题（必填项由 DTO 注解或导入解析先查过） */
    private Prepared prepare(Clazz c, QuestionInput in) {
        KnowledgePoint kp = in.kpId() == null ? null : catalog.kpMap(List.of(in.kpId())).get(in.kpId());
        if (kp == null) {
            throw BizException.badRequest("知识点不存在");
        }
        if (c.getSubjectId() != null && !c.getSubjectId().equals(kp.getSubjectId())) {
            throw BizException.badRequest("知识点不属于本班科目");
        }
        String stem = Texts.trimToNull(in.stem());
        String answer = Texts.trimToNull(in.answer());
        if (stem == null) {
            throw BizException.badRequest("请填写题干");
        }
        if (answer == null) {
            throw BizException.badRequest("请填写答案");
        }
        String type = in.type();
        String optionsJson = null;
        if ("CHOICE".equals(type) || "MULTI".equals(type)) {
            List<String> opts = in.options() == null ? List.of()
                    : in.options().stream().map(Texts::trimToNull).filter(Objects::nonNull).toList();
            if (opts.size() < 2 || opts.size() > MAX_OPTIONS) {
                throw BizException.badRequest("选择题需要 2~" + MAX_OPTIONS + " 个选项");
            }
            List<String> labelled = new ArrayList<>();
            for (int i = 0; i < opts.size(); i++) {
                labelled.add((char) ('A' + i) + ". " + opts.get(i));
            }
            optionsJson = toJson(labelled);
            if (optionsJson.length() > OPTIONS_JSON_MAX) {
                throw BizException.badRequest("选项内容太长，请精简");
            }
            answer = choiceAnswer(type, answer, opts.size());
        }
        return new Prepared(kp, type, in.difficulty(), stem, optionsJson, answer, Texts.trimToNull(in.analysis()));
    }

    /** "a, c" → "AC"：只认选项范围内的字母，其他字符（空格、逗号、顿号）忽略 */
    private static String choiceAnswer(String type, String raw, int optionCount) {
        Set<Character> letters = new TreeSet<>();
        for (char ch : raw.toUpperCase(Locale.ROOT).toCharArray()) {
            char c = ch >= 'Ａ' && ch <= 'Ｚ' ? (char) (ch - 'Ａ' + 'A') : ch;
            if (c >= 'A' && c <= 'Z') {
                if (c - 'A' >= optionCount) {
                    throw BizException.badRequest("答案只能是 A~" + (char) ('A' + optionCount - 1) + " 中的字母");
                }
                letters.add(c);
            } else if (Character.isLetterOrDigit(c)) {
                throw BizException.badRequest("选择题答案请填选项字母，如 A 或 AC");
            }
        }
        if ("CHOICE".equals(type) && letters.size() != 1) {
            throw BizException.badRequest("单选题答案只能是一个字母");
        }
        if ("MULTI".equals(type) && letters.size() < 2) {
            throw BizException.badRequest("多选题答案至少两个字母");
        }
        return letters.stream().map(String::valueOf).collect(Collectors.joining());
    }

    private Question insert(Long teacherId, Clazz c, Prepared p, LocalDateTime now) {
        return insert(teacherId, c, p, now, false, null);
    }

    private Question insert(Long teacherId, Clazz c, Prepared p, LocalDateTime now, boolean publicQuestion,
                            String imageKey) {
        Question q = new Question();
        q.setSubjectId(p.kp().getSubjectId());
        q.setKpId(p.kp().getId());
        q.setChapter(catalog.chapterOf(p.kp()));
        q.setType(p.type());
        q.setDifficulty(p.difficulty());
        q.setStem(p.stem());
        q.setImageUrl(imageKey);
        q.setOptions(p.optionsJson());
        q.setAnswer(p.answer());
        q.setAnalysis(p.analysis());
        q.setSource(publicQuestion ? "PUBLIC" : "CLASS");
        q.setAuditStatus(publicQuestion ? 2 : 1);
        q.setCreatorId(teacherId);
        q.setClazzId(c.getId());
        q.setCreateTime(now);
        q.setUpdateTime(now);
        questionMapper.insert(q);
        insertKp(q.getId(), p.kp().getId());
        // 提交审核：管理员审核为 P2，先记一条待审核，题目照常可用（D4）
        QuestionAudit a = new QuestionAudit();
        a.setQuestionId(q.getId());
        a.setSubmitterId(teacherId);
        a.setStatus(publicQuestion ? "APPROVED" : "PENDING");
        if (publicQuestion) { a.setAuditorId(teacherId); a.setAuditAt(now); a.setOpinion("管理员录入并核验公共题源"); }
        a.setSubmitAt(now);
        auditMapper.insert(a);
        return q;
    }

    private void insertKp(Long questionId, Long kpId) {
        QuestionKp k = new QuestionKp();
        k.setQuestionId(questionId);
        k.setKpId(kpId);
        k.setIsPrimary(1);
        qkpMapper.insert(k);
    }

    private List<BankQuestion> views(Clazz c, List<Question> qs) {
        if (qs.isEmpty()) {
            return List.of();
        }
        Map<Long, Subject> subjects = catalog.subjectMap();
        Map<Long, KnowledgePoint> kps = catalog.kpMap(qs.stream().map(Question::getKpId).filter(Objects::nonNull).distinct().toList());
        Set<Long> used = inUse(qs.stream().map(Question::getId).toList());
        return qs.stream().map(q -> {
            Subject s = subjects.get(q.getSubjectId());
            KnowledgePoint kp = q.getKpId() == null ? null : kps.get(q.getKpId());
            boolean mine = "CLASS".equals(q.getSource()) && c.getId().equals(q.getClazzId());
            return new BankQuestion(q.getId(), q.getSubjectId(), s == null ? null : s.getName(), q.getKpId(),
                    kp == null ? null : kp.getName(), q.getChapter(), q.getType(),
                    q.getDifficulty() == null ? 3 : q.getDifficulty(), q.getStem(), QuestionImageService.imageUrl(q),
                    wrongBook.parseOptions(q.getOptions()),
                    q.getAnswer(), q.getAnalysis(), q.getSource(), mine,
                    q.getAuditStatus() == null ? 1 : q.getAuditStatus(), used.contains(q.getId()), q.getCreateTime());
        }).toList();
    }

    private String toJson(List<String> list) {
        try {
            return objectMapper.writeValueAsString(list);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private static BizException invalid(List<RowError> errors) {
        return new BizException(HttpStatus.BAD_REQUEST, "IMPORT_INVALID",
                "有 " + errors.size() + " 行需要修改，本次没有导入任何题目", errors);
    }

    /** 表头列名 → 列号；必需列缺失或出现不认识的列都按格式错误处理（E2） */
    private static Map<String, Integer> header(List<String> head) {
        Map<String, Integer> col = new LinkedHashMap<>();
        for (int i = 0; i < head.size(); i++) {
            String name = head.get(i) == null ? "" : head.get(i).trim();
            if (name.isEmpty()) {
                continue;
            }
            if (!REQUIRED_COLUMNS.contains(name) && !OPTION_COLUMNS.contains(name) && !"解析".equals(name)) {
                throw invalid(List.of(new RowError(1, "表头里有不认识的列「" + name + "」，请使用导入模板")));
            }
            col.put(name, i);
        }
        List<String> missing = REQUIRED_COLUMNS.stream().filter(n -> !col.containsKey(n)).toList();
        if (!missing.isEmpty()) {
            throw invalid(List.of(new RowError(1, "表头缺少：" + String.join("、", missing) + "，请使用导入模板")));
        }
        return col;
    }

    private static String cell(List<String> r, Map<String, Integer> col, String name) {
        Integer i = col.get(name);
        return i == null || i >= r.size() ? null : Texts.trimToNull(r.get(i));
    }

    /** 一行 → 录入参数；必填项与格式在这里先查，知识点按名称在本科目里找 */
    private static QuestionInput rowInput(List<String> r, Map<String, Integer> col, Map<String, KnowledgePoint> kpByName,
                                          Subject subject) {
        String typeLabel = cell(r, col, "题型");
        String type = typeLabel == null ? null : TYPE_BY_LABEL.get(typeLabel.toUpperCase(Locale.ROOT));
        if (type == null) {
            throw BizException.badRequest(typeLabel == null ? "题型不能为空" : "题型「" + typeLabel + "」不认识，应为单选 / 多选 / 填空 / 主观");
        }
        String kpName = cell(r, col, "知识点");
        if (kpName == null) {
            throw BizException.badRequest("知识点不能为空");
        }
        KnowledgePoint kp = kpByName.get(kpName);
        if (kp == null) {
            throw BizException.badRequest(subject.getName() + "里没有知识点「" + kpName + "」");
        }
        String diff = cell(r, col, "难度");
        int difficulty;
        try {
            difficulty = diff == null ? -1 : Integer.parseInt(diff);
        } catch (NumberFormatException e) {
            difficulty = -1;
        }
        if (difficulty < 1 || difficulty > 5) {
            throw BizException.badRequest("难度应为 1~5 的整数");
        }
        String stem = cell(r, col, "题干");
        if (stem == null) {
            throw BizException.badRequest("题干不能为空");
        }
        if (stem.length() > 2000) {
            throw BizException.badRequest("题干不能超过 2000 字");
        }
        String answer = cell(r, col, "答案");
        if (answer == null) {
            throw BizException.badRequest("答案不能为空");
        }
        if (answer.length() > 500) {
            throw BizException.badRequest("答案不能超过 500 字");
        }
        List<String> options = new ArrayList<>();
        for (String oc : OPTION_COLUMNS) {
            String v = cell(r, col, oc);
            if (v != null) {
                if (v.length() > 100) {
                    throw BizException.badRequest(oc + "不能超过 100 字");
                }
                options.add(v);
            }
        }
        String analysis = cell(r, col, "解析");
        if (analysis != null && analysis.length() > 2000) {
            throw BizException.badRequest("解析不能超过 2000 字");
        }
        return new QuestionInput(kp.getId(), type, difficulty, stem, options, answer, analysis, false);
    }

    /** 读文件：先按 UTF-8 严格解码，失败再按 GB18030（Excel 中文版"另存为 CSV"的默认编码）；去掉 BOM */
    private static String readText(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw BizException.badRequest("请选择要导入的文件");
        }
        String name = file.getOriginalFilename() == null ? "" : file.getOriginalFilename().toLowerCase(Locale.ROOT);
        if (!name.endsWith(".csv")) {
            throw new BizException(HttpStatus.BAD_REQUEST, "IMPORT_FORMAT", "只支持 CSV 文件：在 Excel 里“另存为 CSV”后再导入");
        }
        if (file.getSize() > IMPORT_MAX_BYTES) {
            throw BizException.badRequest("文件不能超过 2MB");
        }
        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException e) {
            throw BizException.badRequest("文件读取失败，请重试");
        }
        String text;
        try {
            text = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException e) {
            text = new String(bytes, Charset.forName("GB18030"));
        }
        return text.startsWith("﻿") ? text.substring(1) : text;
    }

    /** 最小的 RFC 4180 解析：逗号分隔，双引号包裹的单元格里可以有逗号、换行，"" 表示一个引号 */
    static List<List<String>> parseCsv(String text) {
        List<List<String>> rows = new ArrayList<>();
        List<String> row = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        boolean quoted = false;
        boolean any = false;
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            any = true;
            if (quoted) {
                if (ch == '"') {
                    if (i + 1 < text.length() && text.charAt(i + 1) == '"') {
                        cur.append('"');
                        i++;
                    } else {
                        quoted = false;
                    }
                } else {
                    cur.append(ch);
                }
            } else if (ch == '"') {
                quoted = true;
            } else if (ch == ',') {
                row.add(cur.toString());
                cur.setLength(0);
            } else if (ch == '\r' || ch == '\n') {
                if (ch == '\r' && i + 1 < text.length() && text.charAt(i + 1) == '\n') {
                    i++;
                }
                row.add(cur.toString());
                cur.setLength(0);
                rows.add(row);
                row = new ArrayList<>();
                any = false;
            } else {
                cur.append(ch);
            }
        }
        if (any) {
            row.add(cur.toString());
            rows.add(row);
        }
        return rows;
    }
}
