package com.studyplan.service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.studyplan.ai.AiTutorService;
import com.studyplan.ai.AiTutorService.Prompt;
import com.studyplan.common.BizException;
import com.studyplan.common.PageResult;
import com.studyplan.config.AppProperties;
import com.studyplan.dto.QaDtos;
import com.studyplan.dto.QaDtos.AskRequest;
import com.studyplan.dto.QaDtos.QaView;
import com.studyplan.entity.ClassMember;
import com.studyplan.entity.KnowledgePoint;
import com.studyplan.entity.QaRecord;
import com.studyplan.entity.Question;
import com.studyplan.entity.WrongQuestion;
import com.studyplan.mapper.ClassMemberMapper;
import com.studyplan.mapper.QaRecordMapper;
import com.studyplan.mapper.QuestionMapper;

/**
 * AI 讲解答疑（UC-S-13）与家长查看（UC-P-07）。
 * <ol>
 *   <li>E1 提问去掉首尾空白后 1~500 字；</li>
 *   <li>E4 每个学生 1 分钟内最多提问 app.ai.questions-per-minute 次（默认 10），超过 429；</li>
 *   <li>E3 命中敏感词：记录一条已拦截（audit_status=0）的答疑，不调用大模型，提示修改；</li>
 *   <li>拼上下文（错题 / 题目 / 知识点）调用大模型，超过 app.ai.timeout 或出错视为超时：
 *       记录保留为"待回答"，返回 503 AI_TIMEOUT 并带上记录 id，学生可以重发（E2）；</li>
 *   <li>回答一律以"（AI 生成，仅供参考）"开头。</li>
 * </ol>
 * 家长只读：只能看已绑定孩子、孩子开放了"答疑记录"、已回答且未被拦截的记录；家长没有任何答疑写接口（决策 D2）。
 */
@Service
public class QaService {

    private static final Logger log = LoggerFactory.getLogger(QaService.class);
    static final String PREFIX = "（" + QaDtos.AI_NOTICE + "）";

    /** 敏感词（简化版：辱骂、违法、作弊代考等）；正式上线换成审核服务（P2） */
    static final List<String> SENSITIVE = List.of(
            "傻逼", "去死", "滚蛋", "智障", "赌博", "色情", "毒品", "枪支", "自杀", "代考", "代写作业", "考试作弊", "fuck", "shit");

    private final QaRecordMapper qaMapper;
    private final QuestionMapper questionMapper;
    private final ClassMemberMapper memberMapper;
    private final WrongBookService wrongBook;
    private final CatalogService catalog;
    private final AiTutorService tutor;
    private final ParentAccessService access;
    private final AppProperties.Ai cfg;
    private final Clock clock;
    private final ExecutorService aiExecutor = new ThreadPoolExecutor(4, 4, 0, TimeUnit.MILLISECONDS,
            new ArrayBlockingQueue<>(32), r -> {
        Thread t = new Thread(r, "ai-tutor-call");
        t.setDaemon(true);
        return t;
    }, new ThreadPoolExecutor.AbortPolicy());

    @jakarta.annotation.PreDestroy
    void shutdown() {
        aiExecutor.shutdownNow();
    }

    public QaService(QaRecordMapper qaMapper, QuestionMapper questionMapper, ClassMemberMapper memberMapper,
                     WrongBookService wrongBook, CatalogService catalog, AiTutorService tutor, ParentAccessService access,
                     AppProperties props, Clock clock) {
        this.qaMapper = qaMapper;
        this.questionMapper = questionMapper;
        this.memberMapper = memberMapper;
        this.wrongBook = wrongBook;
        this.catalog = catalog;
        this.tutor = tutor;
        this.access = access;
        this.cfg = props.getAi();
        this.clock = clock;
    }

    /** 题目 / 错题 / 知识点解析出来的上下文 */
    private record Context(Long questionId, Question question, WrongQuestion wrong, KnowledgePoint kp) {
    }

    // ------------------------------------------------------------------ 学生

    public QaView ask(Long studentId, AskRequest req) {
        String text = req.askText() == null ? "" : req.askText().trim();
        if (text.isEmpty()) {
            throw BizException.badRequest("请输入你的问题");
        }
        if (text.length() > 500) {
            throw BizException.badRequest("提问不能超过 500 字");
        }
        Context ctx = context(studentId, req);
        LocalDateTime now = LocalDateTime.now(clock);
        long recent = qaMapper.selectCount(new LambdaQueryWrapper<QaRecord>()
                .eq(QaRecord::getStudentId, studentId)
                .ge(QaRecord::getCreateTime, now.minusMinutes(1)));
        if (recent >= cfg.getQuestionsPerMinute()) {
            throw new BizException(HttpStatus.TOO_MANY_REQUESTS, "TOO_FREQUENT", "提问太频繁了，休息一下，1 分钟后再问");
        }

        QaRecord r = new QaRecord();
        r.setStudentId(studentId);
        r.setQuestionId(ctx.questionId());
        r.setKpId(ctx.kp() == null ? null : ctx.kp().getId());
        r.setAskText(text);
        r.setCreateTime(now);
        if (sensitive(text)) {
            r.setAuditStatus(0);
            qaMapper.insert(r);
            throw new BizException(HttpStatus.BAD_REQUEST, "SENSITIVE_CONTENT", "提问里有不适宜的内容，已拦截，请修改后再问");
        }
        r.setAuditStatus(1);
        qaMapper.insert(r);
        return answer(r, ctx);
    }

    /**
     * 拍题提问：不建题目，直接把图片交给视觉模型讲思路。
     * 频率限制与文字提问共用一套（1 分钟 N 次）。
     */
    public QaView askPhoto(Long studentId, byte[] image, String askText) {
        LocalDateTime now = LocalDateTime.now(clock);
        long recent = qaMapper.selectCount(new LambdaQueryWrapper<QaRecord>()
                .eq(QaRecord::getStudentId, studentId)
                .ge(QaRecord::getCreateTime, now.minusMinutes(1)));
        if (recent >= cfg.getQuestionsPerMinute()) {
            throw new BizException(HttpStatus.TOO_MANY_REQUESTS, "TOO_FREQUENT", "提问太频繁了，休息一下，1 分钟后再问");
        }
        String text = askText == null ? "" : askText.trim();
        if (text.length() > 500) {
            throw BizException.badRequest("补充说明不能超过 500 字");
        }
        QaRecord r = new QaRecord();
        r.setStudentId(studentId);
        r.setAskText(text.isEmpty() ? "（拍题提问）" : "（拍题）" + text);
        r.setCreateTime(now);
        r.setAuditStatus(1);
        qaMapper.insert(r);

        Future<String> call;
        try {
            call = aiExecutor.submit(() -> tutor.explainPhoto(image, text));
        } catch (RejectedExecutionException e) {
            throw new BizException(HttpStatus.SERVICE_UNAVAILABLE, "AI_BUSY", "答疑请求较多，请稍后重试",
                    java.util.Map.of("qaId", r.getId()));
        }
        String answer;
        try {
            answer = call.get(cfg.getScanTimeout().toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            call.cancel(true);
            log.warn("拍题讲解超时（答疑 {}）", r.getId());
            throw timeout(r);
        } catch (ExecutionException e) {
            log.warn("拍题讲解出错（答疑 {}）：{}", r.getId(),
                    e.getCause() == null ? e.getMessage() : e.getCause().getMessage());
            throw timeout(r);
        } catch (InterruptedException e) {
            call.cancel(true);
            Thread.currentThread().interrupt();
            throw timeout(r);
        }
        LocalDateTime doneAt = LocalDateTime.now(clock);
        String full = PREFIX + (answer == null ? "" : answer.trim());
        qaMapper.update(null, new LambdaUpdateWrapper<QaRecord>()
                .eq(QaRecord::getId, r.getId())
                .set(QaRecord::getAiAnswer, full)
                .set(QaRecord::getAnsweredAt, doneAt));
        r.setAiAnswer(full);
        r.setAnsweredAt(doneAt);
        return view(r, null);
    }

    /** 重发：只针对自己的、还没回答的记录（E2） */
    public QaView retry(Long studentId, Long qaId) {
        QaRecord r = qaId == null ? null : qaMapper.selectById(qaId);
        if (r == null || !r.getStudentId().equals(studentId) || r.getAuditStatus() == null || r.getAuditStatus() != 1) {
            throw BizException.forbidden();
        }
        if (r.getAnsweredAt() != null) {
            return view(r, null);
        }
        // 提问时已校验过题目和知识点，这里按记录原样重建上下文
        Question q = r.getQuestionId() == null ? null : questionMapper.selectById(r.getQuestionId());
        return answer(r, new Context(r.getQuestionId(), q, null, kp(r.getKpId())));
    }

    /** 学生自己的答疑记录（不含被拦截的），新到旧 */
    public PageResult<QaView> mine(Long studentId, Long kpId, long page, long size) {
        return list(studentId, kpId, false, page, size);
    }

    // ------------------------------------------------------------------ 家长（UC-P-07，只读）

    public PageResult<QaView> childRecords(Long parentId, Long studentId, Long kpId, long page, long size) {
        access.requireChild(parentId, studentId, ParentAccessService.Scope.qa);
        return list(studentId, kpId, true, page, size);
    }

    // ------------------------------------------------------------------ 内部

    private QaView answer(QaRecord r, Context ctx) {
        Prompt prompt = prompt(r.getAskText(), ctx);
        Future<String> call;
        try {
            call = aiExecutor.submit(() -> tutor.explain(prompt));
        } catch (RejectedExecutionException e) {
            throw new BizException(HttpStatus.SERVICE_UNAVAILABLE, "AI_BUSY", "答疑请求较多，请稍后重试", Map.of("qaId", r.getId()));
        }
        String text;
        try {
            text = call.get(cfg.getTimeout().toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            call.cancel(true);
            log.warn("AI 讲解超过 {} 未返回（答疑 {}）", cfg.getTimeout(), r.getId());
            throw timeout(r);
        } catch (ExecutionException e) {
            log.warn("AI 讲解出错（答疑 {}）：{}", r.getId(), e.getCause() == null ? e.getMessage() : e.getCause().getMessage());
            throw timeout(r);
        } catch (InterruptedException e) {
            call.cancel(true);
            Thread.currentThread().interrupt();
            throw timeout(r);
        }
        LocalDateTime now = LocalDateTime.now(clock);
        String full = PREFIX + (text == null ? "" : text.trim());
        qaMapper.update(null, new LambdaUpdateWrapper<QaRecord>()
                .eq(QaRecord::getId, r.getId())
                .set(QaRecord::getAiAnswer, full)
                .set(QaRecord::getAnsweredAt, now));
        r.setAiAnswer(full);
        r.setAnsweredAt(now);
        return view(r, ctx.question() != null ? ctx.question().getStem() : ctx.wrong() != null ? ctx.wrong().getStemSnapshot() : null);
    }

    private static BizException timeout(QaRecord r) {
        return new BizException(HttpStatus.SERVICE_UNAVAILABLE, "AI_TIMEOUT", "AI 讲解暂时没有响应，请稍后再试", Map.of("qaId", r.getId()));
    }

    /** 解析提问对象：错题（须是自己的）> 题目（须是能练到的题）> 知识点；至少一个 */
    private Context context(Long studentId, AskRequest req) {
        if (req.wrongQuestionId() != null) {
            WrongQuestion w = wrongBook.requireActive(studentId, req.wrongQuestionId());
            Question q = w.getQuestionId() == null ? null : questionMapper.selectById(w.getQuestionId());
            KnowledgePoint kp = kp(w.getKpId() != null ? w.getKpId() : q == null ? null : q.getKpId());
            return new Context(q == null ? null : q.getId(), q, w, kp);
        }
        if (req.questionId() != null) {
            Question q = questionMapper.selectById(req.questionId());
            if (!accessible(studentId, q)) {
                throw BizException.forbidden();
            }
            return new Context(q.getId(), q, null, kp(req.kpId() != null ? req.kpId() : q.getKpId()));
        }
        if (req.kpId() != null) {
            KnowledgePoint kp = kp(req.kpId());
            if (kp == null) {
                throw BizException.badRequest("知识点不存在");
            }
            return new Context(null, null, null, kp);
        }
        throw BizException.badRequest("请选择要问的题目或知识点");
    }

    /** 题目可问：未下架、未被审核拒绝，公共题或自己已加入班级的班级题（与练习题池同一规则） */
    private boolean accessible(Long studentId, Question q) {
        if (q == null || q.getDeletedAt() != null || q.getAuditStatus() == null || q.getAuditStatus() == 0) {
            return false;
        }
        if ("PUBLIC".equals(q.getSource())) {
            return true;
        }
        return "CLASS".equals(q.getSource()) && q.getClazzId() != null && memberMapper.selectCount(new LambdaQueryWrapper<ClassMember>()
                .eq(ClassMember::getClazzId, q.getClazzId())
                .eq(ClassMember::getStudentId, studentId)
                .eq(ClassMember::getJoinStatus, 1)) > 0;
    }

    private Prompt prompt(String ask, Context ctx) {
        Question q = ctx.question();
        WrongQuestion w = ctx.wrong();
        String stem = q != null ? q.getStem() : w != null ? w.getStemSnapshot() : null;
        String answer = q != null ? q.getAnswer() : w != null ? w.getCorrectAnswer() : null;
        KnowledgePoint kp = ctx.kp();
        return new Prompt(ask, stem, q == null ? null : wrongBook.parseOptions(q.getOptions()), answer,
                q == null ? null : q.getAnalysis(), kp == null ? null : kp.getName(), kp == null ? null : catalog.chapterOf(kp));
    }

    static boolean sensitive(String text) {
        String t = text.toLowerCase(Locale.ROOT).replaceAll("\\s+", "");
        return SENSITIVE.stream().anyMatch(t::contains);
    }

    private KnowledgePoint kp(Long id) {
        return id == null ? null : catalog.kpMap(List.of(id)).get(id);
    }

    private PageResult<QaView> list(Long studentId, Long kpId, boolean answeredOnly, long page, long size) {
        LambdaQueryWrapper<QaRecord> q = new LambdaQueryWrapper<QaRecord>()
                .eq(QaRecord::getStudentId, studentId)
                .eq(QaRecord::getAuditStatus, 1)
                .isNotNull(answeredOnly, QaRecord::getAnsweredAt);
        if (kpId != null) {
            KnowledgePoint kp = kp(kpId);
            if (kp == null) {
                throw BizException.badRequest("知识点不存在");
            }
            q.in(QaRecord::getKpId, catalog.subtreeIds(kp));
        }
        q.orderByDesc(QaRecord::getCreateTime).orderByDesc(QaRecord::getId);
        Page<QaRecord> p = qaMapper.selectPage(new Page<>(page, size), q);
        List<Long> qids = p.getRecords().stream().map(QaRecord::getQuestionId).filter(Objects::nonNull).distinct().toList();
        Map<Long, Question> questions = qids.isEmpty() ? Map.of() : questionMapper.selectBatchIds(qids).stream()
                .collect(Collectors.toMap(Question::getId, Function.identity()));
        List<QaView> views = p.getRecords().stream().map(r -> {
            Question qq = r.getQuestionId() == null ? null : questions.get(r.getQuestionId());
            return view(r, qq == null ? null : qq.getStem());
        }).toList();
        return new PageResult<>(views, p.getTotal(), page, size);
    }

    private QaView view(QaRecord r, String stem) {
        KnowledgePoint kp = kp(r.getKpId());
        return new QaView(r.getId(), r.getQuestionId(), stem, r.getKpId(), kp == null ? null : kp.getName(), r.getAskText(),
                r.getAiAnswer(), QaDtos.AI_NOTICE, r.getAnsweredAt() == null ? "PENDING" : "ANSWERED", r.getCreateTime(),
                r.getAnsweredAt());
    }
}
