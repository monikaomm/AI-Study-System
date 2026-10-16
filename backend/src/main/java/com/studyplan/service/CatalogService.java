package com.studyplan.service;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.studyplan.common.BizException;
import com.studyplan.entity.KnowledgePoint;
import com.studyplan.entity.Subject;
import com.studyplan.mapper.KnowledgePointMapper;
import com.studyplan.mapper.SubjectMapper;

/** 科目与知识点字典（数据量很小，按需直接查库）。 */
@Service
public class CatalogService {

    public static final String UNCLASSIFIED = "未分类";

    private final SubjectMapper subjectMapper;
    private final KnowledgePointMapper kpMapper;

    public CatalogService(SubjectMapper subjectMapper, KnowledgePointMapper kpMapper) {
        this.subjectMapper = subjectMapper;
        this.kpMapper = kpMapper;
    }

    public List<Subject> subjects() {
        return subjectMapper.selectList(new LambdaQueryWrapper<Subject>().orderByAsc(Subject::getSortNo, Subject::getId));
    }

    public Map<Long, Subject> subjectMap() {
        return subjects().stream().collect(Collectors.toMap(Subject::getId, Function.identity()));
    }

    public Subject requireSubject(Long subjectId) {
        Subject s = subjectId == null ? null : subjectMapper.selectById(subjectId);
        if (s == null) {
            throw BizException.badRequest("科目不存在");
        }
        return s;
    }

    public List<KnowledgePoint> knowledgePoints(Long subjectId) {
        return kpMapper.selectList(new LambdaQueryWrapper<KnowledgePoint>()
                .eq(KnowledgePoint::getSubjectId, subjectId)
                .orderByAsc(KnowledgePoint::getLevel, KnowledgePoint::getId));
    }

    public Map<Long, KnowledgePoint> kpMap(List<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return Map.of();
        }
        return kpMapper.selectBatchIds(ids).stream().collect(Collectors.toMap(KnowledgePoint::getId, Function.identity()));
    }

    /** 知识点必须存在且属于该科目 */
    public KnowledgePoint requireKp(Long kpId, Long subjectId) {
        KnowledgePoint kp = kpMapper.selectById(kpId);
        if (kp == null || !kp.getSubjectId().equals(subjectId)) {
            throw BizException.badRequest("知识点不存在或不属于该科目");
        }
        return kp;
    }

    /** 该知识点及其全部下级知识点的 id（按章节练习时包含小节题目） */
    public List<Long> subtreeIds(KnowledgePoint root) {
        Map<Long, List<KnowledgePoint>> children = knowledgePoints(root.getSubjectId()).stream()
                .filter(k -> k.getParentId() != null)
                .collect(Collectors.groupingBy(KnowledgePoint::getParentId));
        List<Long> ids = new ArrayList<>();
        Deque<KnowledgePoint> stack = new ArrayDeque<>();
        stack.push(root);
        while (!stack.isEmpty()) {
            KnowledgePoint k = stack.pop();
            ids.add(k.getId());
            children.getOrDefault(k.getId(), List.of()).forEach(stack::push);
        }
        return ids;
    }

    /** 章节名 = 知识点的顶层祖先名称（与 seed.sql 中 question.chapter 的口径一致） */
    public String chapterOf(KnowledgePoint kp) {
        KnowledgePoint cur = kp;
        for (int depth = 0; depth < 10 && cur.getParentId() != null; depth++) {
            KnowledgePoint parent = kpMapper.selectById(cur.getParentId());
            if (parent == null) {
                break;
            }
            cur = parent;
        }
        return cur.getName();
    }
}
