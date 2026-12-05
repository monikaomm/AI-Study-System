package com.studyplan.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.studyplan.common.BizException;
import com.studyplan.dto.AssignmentDtos.AnswerCount;
import com.studyplan.dto.AssignmentDtos.AssignmentItem;
import com.studyplan.dto.AssignmentDtos.AssignmentView;
import com.studyplan.dto.AssignmentDtos.GradingItem;
import com.studyplan.dto.AssignmentDtos.LayerStudent;
import com.studyplan.dto.AssignmentDtos.LayerSuggestion;
import com.studyplan.dto.AssignmentDtos.PublishRequest;
import com.studyplan.dto.AssignmentDtos.PublishResult;
import com.studyplan.dto.AssignmentDtos.ReviewItem;
import com.studyplan.dto.AssignmentDtos.ReviewView;
import com.studyplan.dto.AssignmentDtos.SubmissionItem;
import com.studyplan.dto.AssignmentDtos.SubmissionSummary;
import com.studyplan.dto.PracticeDtos.ResultView;
import com.studyplan.dto.PracticeDtos.SubmitRequest;
import com.studyplan.entity.AnswerRecord;
import com.studyplan.entity.ClassMember;
import com.studyplan.entity.Clazz;
import com.studyplan.entity.FamilyBinding;
import com.studyplan.entity.Notification;
import com.studyplan.entity.Paper;
import com.studyplan.entity.PaperQuestion;
import com.studyplan.entity.PaperStudent;
import com.studyplan.entity.Question;
import com.studyplan.mapper.AnswerRecordMapper;
import com.studyplan.mapper.ClazzMapper;
import com.studyplan.mapper.FamilyBindingMapper;
import com.studyplan.mapper.NotificationMapper;
import com.studyplan.mapper.PaperMapper;
import com.studyplan.mapper.PaperStudentMapper;
import com.studyplan.service.AnswerSheetService.Sheet;
import com.studyplan.service.ClassService.StudentInfo;

/**
 * 分层布置作业（UC-T-07）、学生"我的作业"（UC-S-12）、作业批改与讲评（UC-T-08）。
 * <ul>
 *   <li>发布：截止时间精确到分钟且晚于当前时间（E3）；班级无学生阻止发布（E1）；
 *       有层未选学生需确认后跳过（E2）；同一学生同一份作业只布置一次，重复发布幂等（E4）</li>
 *   <li>撤回：需二次确认；已提交的作答全部保留，学生端标注"作业已撤回"（E5）；撤回后可再次发布（撤回重发）</li>
 *   <li>学生提交：只能提交一次（重复提交返回首次结果）；判分规则与自主练习相同；过截止时间或已撤回不能提交</li>
 *   <li>主观题：只记录作答并显示参考答案，grade_status=1 待批阅，is_correct / score 为空；
 *       教师批阅只写 score、grade_status=2、graded_at、grader_id，不自动判分（docs/03 §六 主观题判分规则待定）</li>
 * </ul>
 */
@Service
public class AssignmentService {

    public static final List<String> LAYERS = List.of("BASIC", "PLUS", "CHALLENGE");
    private static final Map<String, String> LAYER_NAMES = Map.of("BASIC", "基础", "PLUS", "提升", "CHALLENGE", "挑战");
    private static final DateTimeFormatter DEADLINE_TEXT = DateTimeFormatter.ofPattern("MM月dd日 HH:mm");
    /** 自动分层阈值（作答正确率 %） */
    private static final int CHALLENGE_RATE = 80;
    private static final int PLUS_RATE = 60;

    private final PaperMapper paperMapper;
    private final PaperStudentMapper psMapper;
    private final AnswerRecordMapper answerMapper;
    private final ClazzMapper clazzMapper;
    private final FamilyBindingMapper bindingMapper;
    private final NotificationMapper notificationMapper;
    private final PaperService paperService;
    private final ClassService classService;
    private final AnswerSheetService sheets;
    private final Clock clock;

    public AssignmentService(PaperMapper paperMapper, PaperStudentMapper psMapper, AnswerRecordMapper answerMapper,
                             ClazzMapper clazzMapper, FamilyBindingMapper bindingMapper, NotificationMapper notificationMapper,
                             PaperService paperService, ClassService classService, AnswerSheetService sheets, Clock clock) {
        this.paperMapper = paperMapper;
        this.psMapper = psMapper;
        this.answerMapper = answerMapper;
        this.clazzMapper = clazzMapper;
        this.bindingMapper = bindingMapper;
        this.notificationMapper = notificationMapper;
        this.paperService = paperService;
        this.classService = classService;
        this.sheets = sheets;
        this.clock = clock;
    }

    // ------------------------------------------------------------------ 教师：分层与发布（UC-T-07）

    /**
     * 按学情自动分层的建议：该生全部作答的正确率 ≥80% 挑战、≥60% 提升、其余（含没有作答记录）基础。
     * 只是建议，教师可调整后再发布。
     */
    public LayerSuggestion suggestLayers(Long teacherId, Long paperId) {
        Paper paper = paperService.requireOwn(teacherId, paperId);
        List<ClassMember> members = classService.approvedMembers(paper.getClazzId());
        Map<Long, StudentInfo> info = classService.students(members.stream().map(ClassMember::getStudentId).toList());
        Map<String, List<LayerStudent>> layers = new LinkedHashMap<>();
        LAYERS.forEach(l -> layers.put(l, new ArrayList<>()));
        for (ClassMember m : members) {
            List<AnswerRecord> answered = answerMapper.selectList(new LambdaQueryWrapper<AnswerRecord>()
                    .eq(AnswerRecord::getStudentId, m.getStudentId())
                    .ne(AnswerRecord::getGradeStatus, 1)
                    .isNotNull(AnswerRecord::getIsCorrect));
            BigDecimal rate = answered.isEmpty() ? null : BigDecimal.valueOf(
                            answered.stream().filter(a -> a.getIsCorrect() == 1).count() * 100L)
                    .divide(BigDecimal.valueOf(answered.size()), 2, RoundingMode.HALF_UP);
            String layer = rate == null ? "BASIC"
                    : rate.compareTo(BigDecimal.valueOf(CHALLENGE_RATE)) >= 0 ? "CHALLENGE"
                    : rate.compareTo(BigDecimal.valueOf(PLUS_RATE)) >= 0 ? "PLUS" : "BASIC";
            StudentInfo s = info.get(m.getStudentId());
            layers.get(layer).add(new LayerStudent(m.getStudentId(), s == null ? null : s.displayName(), rate, answered.size()));
        }
        return new LayerSuggestion(layers, "按全部作答正确率：≥" + CHALLENGE_RATE + "% 挑战，≥" + PLUS_RATE + "% 提升，其余（含无作答记录）基础");
    }

    @Transactional
    public PublishResult publish(Long teacherId, Long paperId, PublishRequest req) {
        paperService.requireOwn(teacherId, paperId);
        Paper paper = paperMapper.selectByIdForUpdate(paperId);
        if (paperService.paperQuestions(paperId).isEmpty()) {
            throw BizException.badRequest("试卷没有题目，不能发布");
        }
        List<ClassMember> members = classService.approvedMembers(paper.getClazzId());
        if (members.isEmpty()) {
            throw BizException.conflict("CLASS_EMPTY", "班级还没有学生，不能发布作业", null);
        }
        LocalDateTime now = LocalDateTime.now(clock);
        if (req.deadline().getSecond() != 0 || req.deadline().getNano() != 0) {
            throw BizException.badRequest("截止时间精确到分钟，请不要带秒");
        }
        if (!req.deadline().isAfter(now)) {
            throw BizException.badRequest("截止时间不能早于当前时间");
        }

        // 分层校验：层名合法、学生都在本班、同一学生只在一个层
        Set<Long> memberIds = members.stream().map(ClassMember::getStudentId).collect(Collectors.toSet());
        Map<Long, String> layerOf = new LinkedHashMap<>();
        for (Map.Entry<String, List<Long>> e : req.layers().entrySet()) {
            if (!LAYERS.contains(e.getKey())) {
                throw BizException.badRequest("分层只能是 BASIC / PLUS / CHALLENGE");
            }
            for (Long sid : e.getValue() == null ? List.<Long>of() : e.getValue()) {
                if (!memberIds.contains(sid)) {
                    throw BizException.badRequest("所选学生不在本班");
                }
                if (layerOf.put(sid, e.getKey()) != null) {
                    throw BizException.badRequest("同一学生只能分在一个层");
                }
            }
        }
        if (layerOf.isEmpty()) {
            throw BizException.badRequest("请至少选择 1 名学生");
        }
        List<String> empty = LAYERS.stream()
                .filter(l -> req.layers().get(l) == null || req.layers().get(l).isEmpty()).toList();
        if (!empty.isEmpty() && !req.confirmEmptyLayers()) {
            String names = empty.stream().map(l -> "「" + LAYER_NAMES.get(l) + "」").collect(Collectors.joining(""));
            throw BizException.conflict("EMPTY_LAYER_CONFIRM", names + "层未选中任何学生，将被跳过，确认发布？", empty);
        }

        // 一个学生同一份作业只出现一次：已布置过的跳过（E4）
        Set<Long> existing = psMapper.selectList(new LambdaQueryWrapper<PaperStudent>().eq(PaperStudent::getPaperId, paperId))
                .stream().map(PaperStudent::getStudentId).collect(Collectors.toSet());
        List<Long> fresh = layerOf.keySet().stream().filter(id -> !existing.contains(id)).toList();
        boolean firstPublish = paper.getStatus() != PaperService.PUBLISHED;
        LocalDateTime deadline = firstPublish ? req.deadline() : paper.getDeadline();
        for (Long sid : fresh) {
            PaperStudent ps = new PaperStudent();
            ps.setPaperId(paperId);
            ps.setStudentId(sid);
            ps.setLayer(layerOf.get(sid));
            ps.setAssignType(req.autoLayered() ? "AUTO" : "MANUAL");
            ps.setSubmitStatus(0);
            ps.setCreateTime(now);
            psMapper.insert(ps);
        }
        int total = Math.toIntExact(psMapper.selectCount(new LambdaQueryWrapper<PaperStudent>().eq(PaperStudent::getPaperId, paperId)));
        Set<String> usedLayers = psMapper.selectList(new LambdaQueryWrapper<PaperStudent>().eq(PaperStudent::getPaperId, paperId))
                .stream().map(PaperStudent::getLayer).filter(Objects::nonNull).collect(Collectors.toSet());
        LambdaUpdateWrapper<Paper> update = new LambdaUpdateWrapper<Paper>()
                .eq(Paper::getId, paperId)
                .set(Paper::getStatus, PaperService.PUBLISHED)
                .set(Paper::getStudentTotal, total)
                .set(Paper::getLayer, usedLayers.size() == 1 ? usedLayers.iterator().next() : null);
        if (firstPublish) {
            update.set(Paper::getPublishAt, now).set(Paper::getDeadline, deadline).set(Paper::getWithdrawAt, null);
        }
        paperMapper.update(null, update);
        notifyAssigned(paper, fresh, deadline, now);

        String message;
        if (fresh.isEmpty()) {
            message = "所选学生都已布置过这份作业，不会重复发送";
        } else if (!existing.isEmpty() && fresh.size() < layerOf.size()) {
            message = "已布置给 " + fresh.size() + " 名学生；另有 " + (layerOf.size() - fresh.size()) + " 名之前已布置过，不重复发送";
        } else {
            message = "已布置给 " + fresh.size() + " 名学生";
        }
        if (!firstPublish && !deadline.equals(req.deadline())) {
            message += "（作业已发布，沿用原截止时间）";
        }
        return new PublishResult(paperId, fresh.size(), layerOf.size() - fresh.size(), total, empty, deadline, message);
    }

    /** 撤回：需二次确认；已提交的作答保留（E5） */
    @Transactional
    public void withdraw(Long teacherId, Long paperId, boolean confirm) {
        Paper paper = paperService.requireOwn(teacherId, paperId);
        if (paper.getStatus() != PaperService.PUBLISHED) {
            throw BizException.conflict("NOT_PUBLISHED", "作业未发布，无需撤回", paper.getStatus());
        }
        if (!confirm) {
            throw BizException.conflict("CONFIRM_REQUIRED", "撤回后学生将不能再提交，已提交的作答会保留，确认撤回？", null);
        }
        paperMapper.update(null, new LambdaUpdateWrapper<Paper>()
                .eq(Paper::getId, paperId)
                .set(Paper::getStatus, PaperService.WITHDRAWN)
                .set(Paper::getWithdrawAt, LocalDateTime.now(clock)));
    }

    /** 新作业通知：学生本人 + 已绑定的家长（UC-T-07 主流程"推送通知给学生与家长"） */
    private void notifyAssigned(Paper paper, List<Long> students, LocalDateTime deadline, LocalDateTime now) {
        if (students.isEmpty()) {
            return;
        }
        int count = paperService.paperQuestions(paper.getId()).size();
        String content = "请在 " + deadline.format(DEADLINE_TEXT) + " 前完成，共 " + count + " 题。";
        Map<Long, StudentInfo> info = classService.students(students);
        for (Long sid : students) {
            notificationMapper.insert(notification(sid, "新作业：" + paper.getTitle(), content, paper.getId(), now));
        }
        for (FamilyBinding b : bindingMapper.selectList(new LambdaQueryWrapper<FamilyBinding>()
                .in(FamilyBinding::getStudentId, students)
                .eq(FamilyBinding::getStatus, "BOUND"))) {
            StudentInfo s = info.get(b.getStudentId());
            String who = s == null || s.displayName() == null ? "孩子" : s.displayName();
            notificationMapper.insert(notification(b.getParentId(), who + "有新作业：" + paper.getTitle(), content, paper.getId(), now));
        }
    }

    private static Notification notification(Long receiver, String title, String content, Long paperId, LocalDateTime now) {
        Notification n = new Notification();
        n.setReceiverId(receiver);
        n.setType("HOMEWORK");
        n.setTitle(title.length() > 64 ? title.substring(0, 64) : title);
        n.setContent(content);
        n.setBizId(paperId);
        n.setReadFlag(0);
        n.setCreateTime(now);
        return n;
    }

    // ------------------------------------------------------------------ 学生：我的作业（UC-S-12）

    public List<AssignmentItem> myAssignments(Long studentId) {
        List<PaperStudent> rows = psMapper.selectList(new LambdaQueryWrapper<PaperStudent>().eq(PaperStudent::getStudentId, studentId));
        if (rows.isEmpty()) {
            return List.of();
        }
        Map<Long, Paper> papers = paperMapper.selectBatchIds(rows.stream().map(PaperStudent::getPaperId).toList()).stream()
                .collect(Collectors.toMap(Paper::getId, Function.identity()));
        LocalDateTime now = LocalDateTime.now(clock);
        return rows.stream()
                .filter(ps -> visible(papers.get(ps.getPaperId())))
                .map(ps -> item(papers.get(ps.getPaperId()), ps, now))
                .sorted(Comparator.comparing((AssignmentItem a) -> "TODO".equals(a.status()) ? 0 : 1)
                        .thenComparing(AssignmentItem::deadline, Comparator.nullsLast(Comparator.naturalOrder())))
                .toList();
    }

    public AssignmentView myAssignment(Long studentId, Long paperId) {
        Paper paper = paperMapper.selectById(paperId);
        PaperStudent ps = requireAssigned(studentId, paper);
        LocalDateTime now = LocalDateTime.now(clock);
        Sheet sheet = sheets.load(paper);
        List<AnswerRecord> records = sheets.records(studentId, paperId);
        AssignmentItem item = item(paper, ps, now);
        if (!records.isEmpty()) {
            return new AssignmentView(item, List.of(), sheets.buildResult(studentId, sheet, records, false));
        }
        boolean canAnswer = paper.getStatus() == PaperService.PUBLISHED && now.isBefore(paper.getDeadline());
        return new AssignmentView(item, canAnswer ? sheets.questionViews(sheet) : List.of(), null);
    }

    /** 提交作业：只能提交一次，重复提交返回首次结果；已撤回或已过截止时间不能提交 */
    @Transactional
    public ResultView submit(Long studentId, Long paperId, SubmitRequest req) {
        Paper paper = paperMapper.selectByIdForUpdate(paperId);
        PaperStudent ps = requireAssigned(studentId, paper);
        Sheet sheet = sheets.load(paper);
        List<AnswerRecord> existing = sheets.records(studentId, paperId);
        if (!existing.isEmpty()) {
            return sheets.buildResult(studentId, sheet, existing, true);
        }
        LocalDateTime now = LocalDateTime.now(clock);
        if (paper.getStatus() == PaperService.WITHDRAWN) {
            throw BizException.conflict("ASSIGNMENT_WITHDRAWN", "作业已撤回，不能提交", null);
        }
        if (!now.isBefore(paper.getDeadline())) {
            throw BizException.conflict("DEADLINE_PASSED", "已过截止时间，不能提交", null);
        }
        List<AnswerRecord> saved = sheets.gradeAndSave(studentId, sheet, req.answers(), req.batchNo(), now);
        refreshStudentScore(ps, saved, now);
        paperMapper.update(null, new LambdaUpdateWrapper<Paper>()
                .eq(Paper::getId, paperId)
                .set(Paper::getSubmitCount, psMapper.selectCount(new LambdaQueryWrapper<PaperStudent>()
                        .eq(PaperStudent::getPaperId, paperId).ge(PaperStudent::getSubmitStatus, 1))));
        return sheets.buildResult(studentId, sheet, saved, false);
    }

    // ------------------------------------------------------------------ 教师：批改与讲评（UC-T-08）

    public SubmissionSummary submissions(Long teacherId, Long paperId) {
        Paper paper = paperService.requireOwn(teacherId, paperId);
        List<PaperStudent> rows = psMapper.selectList(new LambdaQueryWrapper<PaperStudent>()
                .eq(PaperStudent::getPaperId, paperId)
                .orderByAsc(PaperStudent::getId));
        Map<Long, StudentInfo> info = classService.students(rows.stream().map(PaperStudent::getStudentId).toList());
        Map<Long, Long> pending = answerMapper.selectList(new LambdaQueryWrapper<AnswerRecord>()
                        .eq(AnswerRecord::getPaperId, paperId).eq(AnswerRecord::getGradeStatus, 1))
                .stream().collect(Collectors.groupingBy(AnswerRecord::getStudentId, Collectors.counting()));
        List<SubmissionItem> items = rows.stream().map(ps -> {
            StudentInfo s = info.get(ps.getStudentId());
            int status = ps.getSubmitStatus() == null ? 0 : ps.getSubmitStatus();
            return new SubmissionItem(ps.getStudentId(), s == null ? null : s.displayName(), ps.getLayer(), status,
                    switch (status) { case 1 -> "已提交，待批阅"; case 2 -> "已批阅"; default -> "未提交"; },
                    ps.getSubmitAt(), ps.getScore(), pending.getOrDefault(ps.getStudentId(), 0L).intValue());
        }).toList();
        int submitted = (int) items.stream().filter(i -> i.submitStatus() >= 1).count();
        int graded = (int) items.stream().filter(i -> i.submitStatus() == 2).count();
        return new SubmissionSummary(paperId, paper.getTitle(), paper.getStatus(), items.size(), submitted, graded,
                items.size() - submitted, items);
    }

    /** 主观题批阅队列：待批阅在前，已批阅在后（可改分） */
    public List<GradingItem> gradingQueue(Long teacherId, Long paperId) {
        paperService.requireOwn(teacherId, paperId);
        List<AnswerRecord> rows = answerMapper.selectList(new LambdaQueryWrapper<AnswerRecord>()
                .eq(AnswerRecord::getPaperId, paperId)
                .in(AnswerRecord::getGradeStatus, 1, 2)
                .orderByAsc(AnswerRecord::getGradeStatus, AnswerRecord::getSubmitAt, AnswerRecord::getId));
        return gradingItems(paperId, rows);
    }

    /** 批阅一条主观题作答：只写 score、grade_status=2、graded_at、grader_id；可重复批阅（改分） */
    @Transactional
    public GradingItem grade(Long teacherId, Long answerId, int score) {
        AnswerRecord r = answerId == null ? null : answerMapper.selectById(answerId);
        if (r == null || r.getPaperId() == null) {
            throw BizException.forbidden();
        }
        paperService.requireOwn(teacherId, r.getPaperId());
        if (r.getGradeStatus() == null || r.getGradeStatus() == 0) {
            throw BizException.badRequest("客观题已自动判分，无需批阅");
        }
        PaperQuestion pq = paperService.paperQuestions(r.getPaperId()).stream()
                .filter(x -> x.getQuestionId().equals(r.getQuestionId())).findFirst().orElse(null);
        int full = pq == null ? 0 : pq.getScore();
        if (score > full) {
            throw BizException.badRequest("得分需在 0~" + full + " 分之间");
        }
        LocalDateTime now = LocalDateTime.now(clock);
        answerMapper.update(null, new LambdaUpdateWrapper<AnswerRecord>()
                .eq(AnswerRecord::getId, answerId)
                .set(AnswerRecord::getScore, score)
                .set(AnswerRecord::getGradeStatus, 2)
                .set(AnswerRecord::getGradedAt, now)
                .set(AnswerRecord::getGraderId, teacherId));
        PaperStudent ps = psMapper.selectOne(new LambdaQueryWrapper<PaperStudent>()
                .eq(PaperStudent::getPaperId, r.getPaperId())
                .eq(PaperStudent::getStudentId, r.getStudentId()));
        if (ps != null) {
            refreshStudentScore(ps, sheets.records(r.getStudentId(), r.getPaperId()), ps.getSubmitAt());
        }
        return gradingItems(r.getPaperId(), List.of(answerMapper.selectById(answerId))).get(0);
    }

    /** 讲评清单：逐题统计正确率与高频错误答案，按正确率从低到高 */
    public ReviewView review(Long teacherId, Long paperId) {
        Paper paper = paperService.requireOwn(teacherId, paperId);
        Sheet sheet = sheets.load(paper);
        Map<Long, List<AnswerRecord>> byQuestion = answerMapper.selectList(new LambdaQueryWrapper<AnswerRecord>()
                        .eq(AnswerRecord::getPaperId, paperId))
                .stream().collect(Collectors.groupingBy(AnswerRecord::getQuestionId));
        int submitted = (int) byQuestion.values().stream().flatMap(List::stream).map(AnswerRecord::getStudentId).distinct().count();
        List<ReviewItem> items = new ArrayList<>();
        for (PaperQuestion pq : sheet.pqs()) {
            Question q = sheet.questions().get(pq.getQuestionId());
            List<AnswerRecord> rs = byQuestion.getOrDefault(pq.getQuestionId(), List.of());
            boolean subjective = q != null && "SUBJECTIVE".equals(q.getType());
            int correct = (int) rs.stream().filter(a -> a.getIsCorrect() != null && a.getIsCorrect() == 1).count();
            List<AnswerRecord> graded = rs.stream().filter(a -> a.getGradeStatus() != null && a.getGradeStatus() == 2).toList();
            int pendingCnt = (int) rs.stream().filter(a -> a.getGradeStatus() != null && a.getGradeStatus() == 1).count();
            BigDecimal rate = subjective || rs.isEmpty() ? null
                    : BigDecimal.valueOf(correct * 100L).divide(BigDecimal.valueOf(rs.size()), 2, RoundingMode.HALF_UP);
            BigDecimal avg = !subjective || graded.isEmpty() ? null
                    : BigDecimal.valueOf(graded.stream().mapToInt(a -> a.getScore() == null ? 0 : a.getScore()).sum())
                    .divide(BigDecimal.valueOf(graded.size()), 2, RoundingMode.HALF_UP);
            List<AnswerCount> wrongAnswers = subjective ? List.of() : rs.stream()
                    .filter(a -> a.getIsCorrect() != null && a.getIsCorrect() == 0 && a.getAnswer() != null)
                    .collect(Collectors.groupingBy(AnswerRecord::getAnswer, Collectors.counting()))
                    .entrySet().stream()
                    .sorted(Map.Entry.<String, Long>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey()))
                    .limit(3).map(e -> new AnswerCount(e.getKey(), e.getValue().intValue())).toList();
            items.add(new ReviewItem(pq.getQuestionId(), pq.getSeq(), q == null ? null : q.getType(), q == null ? null : q.getStem(),
                    QuestionImageService.imageUrl(q), q == null ? null : q.getAnswer(), rs.size(), correct, rate,
                    graded.size(), avg, pendingCnt, wrongAnswers));
        }
        items.sort(Comparator.comparing(ReviewItem::correctRate, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(ReviewItem::seq));
        return new ReviewView(paperId, paper.getTitle(), submitted, items);
    }

    // ------------------------------------------------------------------ 内部

    /** 作业得分 = 已有分数之和；还有待批阅的主观题时状态为"已提交"，否则"已批阅" */
    private void refreshStudentScore(PaperStudent ps, List<AnswerRecord> records, LocalDateTime submitAt) {
        int score = records.stream().mapToInt(a -> a.getScore() == null ? 0 : a.getScore()).sum();
        boolean pending = records.stream().anyMatch(a -> a.getGradeStatus() != null && a.getGradeStatus() == 1);
        psMapper.update(null, new LambdaUpdateWrapper<PaperStudent>()
                .eq(PaperStudent::getId, ps.getId())
                .set(PaperStudent::getSubmitStatus, pending ? 1 : 2)
                .set(PaperStudent::getSubmitAt, submitAt)
                .set(PaperStudent::getScore, score));
    }

    private List<GradingItem> gradingItems(Long paperId, List<AnswerRecord> rows) {
        if (rows.isEmpty()) {
            return List.of();
        }
        Map<Long, PaperQuestion> pqs = paperService.paperQuestions(paperId).stream()
                .collect(Collectors.toMap(PaperQuestion::getQuestionId, Function.identity()));
        Sheet sheet = sheets.load(paperMapper.selectById(paperId));
        Map<Long, StudentInfo> info = classService.students(rows.stream().map(AnswerRecord::getStudentId).toList());
        return rows.stream().map(r -> {
            Question q = sheet.questions().get(r.getQuestionId());
            PaperQuestion pq = pqs.get(r.getQuestionId());
            StudentInfo s = info.get(r.getStudentId());
            return new GradingItem(r.getId(), r.getStudentId(), s == null ? null : s.displayName(), r.getQuestionId(),
                    pq == null ? 0 : pq.getSeq(), q == null ? null : q.getStem(), QuestionImageService.imageUrl(q),
                    q == null ? null : q.getAnswer(),
                    r.getAnswer(), pq == null ? 0 : pq.getScore(), r.getGradeStatus(), r.getScore(), r.getGradedAt());
        }).toList();
    }

    private PaperStudent requireAssigned(Long studentId, Paper paper) {
        if (!visible(paper)) {
            throw BizException.forbidden();
        }
        PaperStudent ps = psMapper.selectOne(new LambdaQueryWrapper<PaperStudent>()
                .eq(PaperStudent::getPaperId, paper.getId())
                .eq(PaperStudent::getStudentId, studentId));
        if (ps == null) {
            throw BizException.forbidden();
        }
        return ps;
    }

    /** 学生能看到的作业：已发布或已撤回的 HOMEWORK（草稿不可见） */
    private static boolean visible(Paper p) {
        return p != null && "HOMEWORK".equals(p.getType())
                && (p.getStatus() == PaperService.PUBLISHED || p.getStatus() == PaperService.WITHDRAWN);
    }

    private AssignmentItem item(Paper p, PaperStudent ps, LocalDateTime now) {
        int submit = ps.getSubmitStatus() == null ? 0 : ps.getSubmitStatus();
        String status;
        if (submit == 2) status = "GRADED";
        else if (submit == 1) status = "SUBMITTED";
        else if (p.getStatus() == PaperService.WITHDRAWN) status = "WITHDRAWN";
        else if (p.getDeadline() != null && !now.isBefore(p.getDeadline())) status = "OVERDUE";
        else status = "TODO";
        String text = switch (status) {
            case "GRADED" -> "已批改";
            case "SUBMITTED" -> "已提交，待批阅";
            case "WITHDRAWN" -> "作业已撤回";
            case "OVERDUE" -> "已过截止时间";
            default -> "待完成";
        };
        if (submit >= 1 && p.getStatus() == PaperService.WITHDRAWN) {
            text += "（作业已撤回）";
        }
        String className = p.getClazzId() == null ? null : clazzName(p.getClazzId());
        return new AssignmentItem(p.getId(), p.getTitle(), className, ps.getLayer(), p.getDeadline(), status, text,
                submit >= 1 ? ps.getScore() : null, p.getTotalScore(), paperService.paperQuestions(p.getId()).size(),
                ps.getSubmitAt());
    }

    private String clazzName(Long id) {
        Clazz c = clazzMapper.selectById(id);
        return c == null ? null : c.getName();
    }
}
