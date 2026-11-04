package com.studyplan.service;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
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
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.studyplan.ai.AiAnalysisService;
import com.studyplan.ai.OcrService;
import com.studyplan.common.BizException;
import com.studyplan.common.Texts;
import com.studyplan.config.AppProperties;
import com.studyplan.dto.PhotoDtos.ConfirmRequest;
import com.studyplan.dto.PhotoDtos.DraftView;
import com.studyplan.dto.PhotoDtos.UploadResult;
import com.studyplan.dto.WrongBookDtos.WrongDetail;
import com.studyplan.entity.FileRecord;
import com.studyplan.entity.KnowledgePoint;
import com.studyplan.entity.Question;
import com.studyplan.entity.Subject;
import com.studyplan.entity.WrongQuestion;
import com.studyplan.mapper.FileRecordMapper;
import com.studyplan.mapper.QuestionMapper;
import com.studyplan.mapper.WrongQuestionMapper;
import com.studyplan.service.FileStorageService.ImageType;

import jakarta.annotation.PreDestroy;

/**
 * 拍照录题（UC-S-05）：上传图片 → OCR 识别 → 推荐知识点 → 生成"待确认草稿" → 学生核对后确认入错题本。
 * 草稿就是 recognize_status=0 的 wrong_question 行：未经学生确认不进错题本、不计入统计。
 */
@Service
public class PhotoEntryService {

    private static final Logger log = LoggerFactory.getLogger(PhotoEntryService.class);
    private static final String BIZ_TYPE = "WRONG_PHOTO";

    private enum Recognition { RECOGNIZED, NO_TEXT, UNAVAILABLE }

    private record OcrOutcome(Recognition kind, String text) {
    }

    private final FileRecordMapper fileMapper;
    private final WrongQuestionMapper wrongMapper;
    private final QuestionMapper questionMapper;
    private final FileStorageService storage;
    private final OcrService ocr;
    private final AiAnalysisService ai;
    private final CatalogService catalog;
    private final WrongBookService wrongBook;
    private final AppProperties.Upload uploadCfg;
    private final AppProperties.Ocr ocrCfg;
    private final Clock clock;
    @org.springframework.beans.factory.annotation.Autowired
    private org.springframework.transaction.support.TransactionTemplate transactions;
    /** OCR 调用放到独立线程，超过 app.ocr.timeout 视为不可用 */
    private final ExecutorService ocrExecutor = new ThreadPoolExecutor(2, 2, 0, TimeUnit.MILLISECONDS,
            new ArrayBlockingQueue<>(18), r -> {
        Thread t = new Thread(r, "ocr-call");
        t.setDaemon(true);
        return t;
    }, new ThreadPoolExecutor.AbortPolicy());

    public PhotoEntryService(FileRecordMapper fileMapper, WrongQuestionMapper wrongMapper, QuestionMapper questionMapper,
                             FileStorageService storage, OcrService ocr, AiAnalysisService ai, CatalogService catalog,
                             WrongBookService wrongBook, AppProperties props, Clock clock) {
        this.fileMapper = fileMapper;
        this.wrongMapper = wrongMapper;
        this.questionMapper = questionMapper;
        this.storage = storage;
        this.ocr = ocr;
        this.ai = ai;
        this.catalog = catalog;
        this.wrongBook = wrongBook;
        this.uploadCfg = props.getUpload();
        this.ocrCfg = props.getOcr();
        this.clock = clock;
    }

    @PreDestroy
    void shutdown() {
        ocrExecutor.shutdownNow();
    }

    /** 单次 1~9 张，每张 ≤10MB，只收 jpg/png/webp（按文件头判断）。任何一张不合格则整批不保存。 */
    public UploadResult upload(Long studentId, List<MultipartFile> files) {
        if (files == null || files.isEmpty()) {
            throw BizException.badRequest("请至少选择 1 张图片");
        }
        if (files.size() > uploadCfg.getMaxFiles()) {
            throw BizException.badRequest("单次最多上传 " + uploadCfg.getMaxFiles() + " 张");
        }
        List<byte[]> contents = new ArrayList<>();
        List<ImageType> types = new ArrayList<>();
        for (MultipartFile f : files) {
            if (f.isEmpty()) {
                throw BizException.badRequest("图片内容为空：" + safeName(f));
            }
            if (f.getSize() > uploadCfg.getMaxFileBytes()) {
                throw BizException.badRequest("单张图片不能超过 10MB：" + safeName(f));
            }
            byte[] bytes;
            try {
                bytes = f.getBytes();
            } catch (IOException e) {
                throw BizException.badRequest("图片上传中断，请重试");
            }
            ImageType type = FileStorageService.detect(bytes);
            if (type == null) {
                throw BizException.badRequest("只支持 jpg / png / webp 图片：" + safeName(f));
            }
            contents.add(bytes);
            types.add(type);
        }

        // 外部识别和分类可能耗时；先完成调用，再进入短事务保存文件记录和草稿。
        List<OcrOutcome> outcomes = new ArrayList<>();
        List<WrongQuestion> recognized = new ArrayList<>();
        for (int i = 0; i < files.size(); i++) {
            OcrOutcome outcome = recognize(contents.get(i), safeName(files.get(i)));
            outcomes.add(outcome);
            WrongQuestion result = new WrongQuestion();
            if (outcome.kind() == Recognition.RECOGNIZED) applyRecognition(result, outcome.text());
            recognized.add(result);
        }
        return transactions.execute(status -> {
            List<String> savedKeys = new ArrayList<>();
            deleteFilesIfRolledBack(savedKeys);
            String batchId = "p" + UUID.randomUUID().toString().replace("-", "");
            LocalDateTime now = LocalDateTime.now(clock).withNano(0);
            List<DraftView> drafts = new ArrayList<>();
            for (int i = 0; i < files.size(); i++) {
                String name = safeName(files.get(i));
                String key = storage.save(studentId, contents.get(i), types.get(i).ext);
                savedKeys.add(key);

                FileRecord fr = new FileRecord();
                fr.setOwnerId(studentId);
                fr.setBizType(BIZ_TYPE);
                fr.setUrl(key);
                fr.setOrigName(Texts.truncate(name, 128));
                fr.setMimeType(types.get(i).mime);
                fr.setSizeBytes((long) contents.get(i).length);
                fr.setBatchId(batchId);
                fr.setRetryCount(0);
                fr.setCreateTime(now);

                OcrOutcome outcome = outcomes.get(i);
                if (outcome.kind() == Recognition.UNAVAILABLE) {
                    fr.setNextRetryAt(now.plus(ocrCfg.getRetryDelay()));
                }
                fileMapper.insert(fr);

                WrongQuestion draft = newDraft(studentId, fr, now);
                if (outcome.kind() == Recognition.RECOGNIZED) {
                    WrongQuestion result = recognized.get(i);
                    draft.setStemSnapshot(result.getStemSnapshot());
                    draft.setSubjectId(result.getSubjectId());
                    draft.setKpId(result.getKpId());
                    draft.setQuestionType(result.getQuestionType());
                    draft.setQuestionId(result.getQuestionId());
                    draft.setCorrectAnswer(result.getCorrectAnswer());
                    draft.setChapter(result.getChapter());
                }
                wrongMapper.insert(draft);
                drafts.add(toView(studentId, draft, fr));
            }
            return new UploadResult(batchId, drafts);
        });
    }

    public List<DraftView> drafts(Long studentId) {
        List<WrongQuestion> rows = wrongMapper.selectList(pendingDrafts(studentId).orderByDesc(WrongQuestion::getId));
        List<Long> fileIds = rows.stream().map(WrongQuestion::getFileId).filter(Objects::nonNull).toList();
        Map<Long, FileRecord> files = fileIds.isEmpty() ? Map.of() : fileMapper.selectBatchIds(fileIds).stream()
                .collect(Collectors.toMap(FileRecord::getId, Function.identity()));
        return rows.stream().map(w -> toView(studentId, w, files.get(w.getFileId()))).toList();
    }

    /** 学生核对（可修改题干、科目、知识点、答案）后确认：草稿转为错题本中的正式错题，或并入已有错题 */
    @Transactional
    public WrongDetail confirm(Long studentId, Long draftId, ConfirmRequest req) {
        WrongQuestion draft = requireDraft(studentId, draftId);
        catalog.requireSubject(req.subjectId());
        KnowledgePoint kp = req.kpId() == null ? null : catalog.requireKp(req.kpId(), req.subjectId());
        String stem = req.stem().trim();
        LocalDateTime now = LocalDateTime.now(clock);

        // 学生改过题干、与题库题不再一致时，解除与题库题的关联，避免带出错误的解析
        Long questionId = draft.getQuestionId();
        if (questionId != null) {
            Question q = questionMapper.selectById(questionId);
            if (q == null || !Texts.normalizeStem(q.getStem()).equals(Texts.normalizeStem(stem))) {
                questionId = null;
            }
        }
        LambdaUpdateWrapper<WrongQuestion> update = new LambdaUpdateWrapper<WrongQuestion>()
                .eq(WrongQuestion::getId, draft.getId())
                .set(WrongQuestion::getStemSnapshot, stem)
                .set(WrongQuestion::getQuestionId, questionId)
                .set(WrongQuestion::getSubjectId, req.subjectId())
                .set(WrongQuestion::getKpId, kp == null ? null : kp.getId())
                .set(WrongQuestion::getChapter, kp == null ? null : catalog.chapterOf(kp))
                .set(WrongQuestion::getQuestionType, req.questionType())
                .set(WrongQuestion::getMyAnswer, Texts.trimToNull(req.myAnswer()))
                .set(WrongQuestion::getCorrectAnswer, Texts.trimToNull(req.correctAnswer()))
                .set(WrongQuestion::getWrongReason, req.wrongReason())
                .set(WrongQuestion::getRecognizeStatus, 1);
        cancelRetry(draft.getFileId());

        if (req.mergeIntoId() != null) {
            WrongQuestion target = wrongBook.requireActive(studentId, req.mergeIntoId());
            wrongBook.mergeInto(target, draft.getId(), 1, target.getFirstAt());
            wrongMapper.update(null, update.set(WrongQuestion::getDeletedAt, now));
            wrongBook.recount(studentId);
            return wrongBook.detail(studentId, target.getId());
        }
        wrongMapper.update(null, update.set(WrongQuestion::getFirstAt, now));
        wrongBook.recount(studentId);
        return wrongBook.detail(studentId, draft.getId());
    }

    /** 放弃草稿（不进错题本），原图保留在文件表 */
    @Transactional
    public void discard(Long studentId, Long draftId) {
        WrongQuestion draft = requireDraft(studentId, draftId);
        wrongMapper.update(null, new LambdaUpdateWrapper<WrongQuestion>()
                .eq(WrongQuestion::getId, draft.getId())
                .set(WrongQuestion::getDeletedAt, LocalDateTime.now(clock)));
        cancelRetry(draft.getFileId());
    }

    /**
     * 处理 OCR 重试队列（由 OcrRetryJob 定时调用）：到点的、未超过最大次数的图片重新识别，
     * 成功则补全草稿；仍失败则按次数递增延后，达到上限后停止，学生只能手动录入（E2）。
     * @return 本次处理的图片数
     */
    public int processRetryQueue() {
        LocalDateTime now = LocalDateTime.now(clock);
        List<FileRecord> due = fileMapper.selectList(new LambdaQueryWrapper<FileRecord>()
                .eq(FileRecord::getBizType, BIZ_TYPE)
                .le(FileRecord::getNextRetryAt, now)
                .lt(FileRecord::getRetryCount, ocrCfg.getMaxRetries())
                .orderByAsc(FileRecord::getNextRetryAt)
                .last("LIMIT 20"));
        for (FileRecord fr : due) {
            WrongQuestion draft = wrongMapper.selectOne(new LambdaQueryWrapper<WrongQuestion>()
                    .eq(WrongQuestion::getFileId, fr.getId())
                    .eq(WrongQuestion::getRecognizeStatus, 0)
                    .isNull(WrongQuestion::getDeletedAt)
                    .last("LIMIT 1"));
            if (draft == null || draft.getStemSnapshot() != null || !storage.exists(fr.getUrl())) {
                cancelRetry(fr.getId());
                continue;
            }
            byte[] bytes;
            try {
                bytes = storage.read(fr.getUrl());
            } catch (IOException e) {
                cancelRetry(fr.getId());
                continue;
            }
            int attempt = fr.getRetryCount() + 1;
            OcrOutcome outcome = recognize(bytes, fr.getOrigName());
            LocalDateTime next = outcome.kind() == Recognition.UNAVAILABLE && attempt < ocrCfg.getMaxRetries()
                    ? now.plus(ocrCfg.getRetryDelay().multipliedBy(attempt + 1L)) : null;
            if (outcome.kind() == Recognition.RECOGNIZED) applyRecognition(draft, outcome.text());
            transactions.executeWithoutResult(status -> {
                // 防止确认、删除草稿与后台识别并发时被旧记录覆盖。
                WrongQuestion current = wrongMapper.selectOne(new LambdaQueryWrapper<WrongQuestion>()
                        .eq(WrongQuestion::getId, draft.getId()).last("FOR UPDATE"));
                if (current == null || current.getRecognizeStatus() != 0 || current.getDeletedAt() != null
                        || current.getStemSnapshot() != null) return;
                fileMapper.update(null, new LambdaUpdateWrapper<FileRecord>()
                        .eq(FileRecord::getId, fr.getId())
                        .set(FileRecord::getRetryCount, attempt)
                        .set(FileRecord::getNextRetryAt, next));
                draft.setRetryCount(attempt);
                wrongMapper.updateById(draft);
            });
        }
        return due.size();
    }

    // ------------------------------------------------------------------ 内部

    private OcrOutcome recognize(byte[] bytes, String name) {
        Future<Optional<String>> call;
        try {
            call = ocrExecutor.submit(() -> ocr.recognize(bytes, name));
        } catch (RejectedExecutionException e) {
            return new OcrOutcome(Recognition.UNAVAILABLE, null);
        }
        try {
            Optional<String> text = call.get(ocrCfg.getTimeout().toMillis(), TimeUnit.MILLISECONDS);
            return text.map(String::trim).filter(t -> !t.isEmpty())
                    .map(t -> new OcrOutcome(Recognition.RECOGNIZED, Texts.truncate(t, 2000)))
                    .orElse(new OcrOutcome(Recognition.NO_TEXT, null));
        } catch (TimeoutException e) {
            call.cancel(true);
            log.warn("OCR 超过 {} 未返回，降级为手动录入", ocrCfg.getTimeout());
            return new OcrOutcome(Recognition.UNAVAILABLE, null);
        } catch (ExecutionException e) {
            log.warn("OCR 调用失败：{}", e.getCause() == null ? e.getMessage() : e.getCause().getMessage());
            return new OcrOutcome(Recognition.UNAVAILABLE, null);
        } catch (InterruptedException e) {
            call.cancel(true);
            Thread.currentThread().interrupt();
            return new OcrOutcome(Recognition.UNAVAILABLE, null);
        }
    }

    /** 填入识别文字与推荐的科目 / 知识点 / 题型（推荐不出的保持为空，由学生确认时选择） */
    private void applyRecognition(WrongQuestion draft, String text) {
        draft.setStemSnapshot(text);
        AiAnalysisService.Suggestion s = ai.analyze(text);
        draft.setSubjectId(s.subjectId());
        draft.setKpId(s.kpId());
        draft.setQuestionType(s.questionType());
        draft.setQuestionId(s.matchedQuestionId());
        draft.setCorrectAnswer(s.correctAnswer());
        if (s.kpId() != null) {
            KnowledgePoint kp = catalog.kpMap(List.of(s.kpId())).get(s.kpId());
            draft.setChapter(kp == null ? null : catalog.chapterOf(kp));
        }
    }

    private static WrongQuestion newDraft(Long studentId, FileRecord fr, LocalDateTime now) {
        WrongQuestion w = new WrongQuestion();
        w.setStudentId(studentId);
        w.setSource("PHOTO");
        w.setFileId(fr.getId());
        w.setImageUrl("/api/files/" + fr.getId());
        w.setRecognizeStatus(0);
        w.setRetryCount(0);
        w.setMastery(BigDecimal.ZERO.setScale(3));
        w.setMasteryStatus(0);
        w.setRepeatCount(1);
        w.setFirstAt(now);
        return w;
    }

    private DraftView toView(Long studentId, WrongQuestion w, FileRecord fr) {
        String status;
        String message;
        if (w.getStemSnapshot() != null) {
            status = "RECOGNIZED";
            message = "识别完成，请核对题干与知识点后确认";
        } else if (fr != null && fr.getNextRetryAt() != null && fr.getRetryCount() < ocrCfg.getMaxRetries()) {
            status = "RETRY_QUEUED";
            message = "识别服务繁忙，已加入重试队列；也可以直接手动录入";
        } else if (fr != null && fr.getRetryCount() != null && fr.getRetryCount() > 0) {
            status = "FAILED";
            message = "多次识别失败，请手动录入";
        } else {
            status = "NO_TEXT";
            message = "未识别到题目，请重拍或手动录入";
        }
        Long duplicateOf = findDuplicate(studentId, w);
        if (duplicateOf != null) {
            message = "疑似重复错题：错题本中已有相同题目，可选择合并或新增";
        }
        Map<Long, Subject> subjects = catalog.subjectMap();
        Map<Long, KnowledgePoint> kps = catalog.kpMap(w.getKpId() == null ? List.of() : List.of(w.getKpId()));
        // 图片一律经鉴权接口访问，不暴露存储路径（seed 里的旧数据 image_url 存的是存储路径）
        String imageUrl = w.getFileId() == null ? null : "/api/files/" + w.getFileId();
        return new DraftView(w.getId(), w.getFileId(), imageUrl, fr == null ? null : fr.getOrigName(), status,
                message, w.getStemSnapshot(), w.getSubjectId(), WrongBookService.subjectName(subjects, w.getSubjectId()),
                w.getKpId(), WrongBookService.kpName(kps, w.getKpId()), w.getQuestionType(), w.getCorrectAnswer(),
                w.getQuestionId(), duplicateOf, fr == null ? null : fr.getCreateTime());
    }

    /** 同一题库题，或题干（忽略空格 / 全角半角）相同，视为疑似重复（E5） */
    private Long findDuplicate(Long studentId, WrongQuestion draft) {
        if (draft.getQuestionId() != null) {
            WrongQuestion same = wrongBook.activeByQuestion(studentId, draft.getQuestionId());
            if (same != null) {
                return same.getId();
            }
        }
        if (draft.getStemSnapshot() == null) {
            return null;
        }
        String key = Texts.normalizeStem(draft.getStemSnapshot());
        return wrongMapper.selectList(new LambdaQueryWrapper<WrongQuestion>()
                        .select(WrongQuestion::getId, WrongQuestion::getStemSnapshot)
                        .eq(WrongQuestion::getStudentId, studentId)
                        .eq(WrongQuestion::getRecognizeStatus, 1)
                        .isNull(WrongQuestion::getDeletedAt))
                .stream()
                .filter(w -> Texts.normalizeStem(w.getStemSnapshot()).equals(key))
                .map(WrongQuestion::getId)
                .findFirst().orElse(null);
    }

    private WrongQuestion requireDraft(Long studentId, Long draftId) {
        WrongQuestion draft = draftId == null ? null : wrongMapper.selectOne(pendingDrafts(studentId)
                .eq(WrongQuestion::getId, draftId));
        if (draft == null) {
            throw BizException.forbidden();
        }
        return draft;
    }

    private static LambdaQueryWrapper<WrongQuestion> pendingDrafts(Long studentId) {
        return new LambdaQueryWrapper<WrongQuestion>()
                .eq(WrongQuestion::getStudentId, studentId)
                .eq(WrongQuestion::getRecognizeStatus, 0)
                .eq(WrongQuestion::getSource, "PHOTO")
                .isNull(WrongQuestion::getDeletedAt);
    }

    private void cancelRetry(Long fileId) {
        if (fileId != null) {
            fileMapper.update(null, new LambdaUpdateWrapper<FileRecord>()
                    .eq(FileRecord::getId, fileId)
                    .set(FileRecord::getNextRetryAt, null));
        }
    }

    /** 事务回滚时删除本次已写到磁盘的图片，不留下半成品（E6 / E8） */
    private void deleteFilesIfRolledBack(List<String> keys) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status != STATUS_COMMITTED) {
                    keys.forEach(storage::deleteQuietly);
                }
            }
        });
    }

    private static String safeName(MultipartFile f) {
        String name = f.getOriginalFilename();
        if (name == null || name.isBlank()) {
            return "image";
        }
        return name.replaceAll("[\\\\/]", "_");
    }
}
