package com.studyplan.ai;

import java.util.List;
import java.util.regex.Pattern;

import org.springframework.stereotype.Component;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.studyplan.common.Texts;
import com.studyplan.entity.Question;
import com.studyplan.mapper.QuestionMapper;

/**
 * 知识点推荐的本地 Mock：
 * 1. 题干与公共题库中某题一致 → 直接取该题的科目、知识点、题型、答案；
 * 2. 否则按关键词猜知识点（规则见 RULES），题型按题干特征判断。
 * 真实实现可换成调用大模型，接口不变。
 */
@Component
public class MockAiAnalysisService implements AiAnalysisService {

    private record Rule(Pattern pattern, long subjectId, long kpId) {
    }

    /** 关键词 → (科目, 知识点)，按顺序匹配，越具体的放越前（id 对应 seed.sql） */
    private static final List<Rule> RULES = List.of(
            new Rule(Pattern.compile("判别式|Δ"), 1, 2),
            new Rule(Pattern.compile("两根之和|两根之积|韦达"), 1, 3),
            new Rule(Pattern.compile("方程"), 1, 1),
            new Rule(Pattern.compile("SSS|三边"), 1, 5),
            new Rule(Pattern.compile("SAS|夹角"), 1, 6),
            new Rule(Pattern.compile("全等|三角形"), 1, 4),
            new Rule(Pattern.compile("斜率|截距"), 1, 8),
            new Rule(Pattern.compile("一次函数"), 1, 7),
            new Rule(Pattern.compile("(?i)past tense|过去式"), 3, 13),
            new Rule(Pattern.compile("(?i)yesterday|last (week|year|night)"), 3, 12),
            new Rule(Pattern.compile("病句|语病"), 2, 11));

    private final QuestionMapper questionMapper;

    public MockAiAnalysisService(QuestionMapper questionMapper) {
        this.questionMapper = questionMapper;
    }

    @Override
    public Suggestion analyze(String stem) {
        String key = Texts.normalizeStem(stem);
        List<Question> bank = questionMapper.selectList(new LambdaQueryWrapper<Question>()
                .eq(Question::getSource, "PUBLIC")
                .isNull(Question::getDeletedAt));
        for (Question q : bank) {
            if (Texts.normalizeStem(q.getStem()).equals(key)) {
                return new Suggestion(q.getSubjectId(), q.getKpId(), q.getType(), q.getId(), q.getAnswer());
            }
        }
        for (Rule r : RULES) {
            if (r.pattern().matcher(stem).find()) {
                return new Suggestion(r.subjectId(), r.kpId(), guessType(stem), null, null);
            }
        }
        return new Suggestion(null, null, guessType(stem), null, null);
    }

    static String guessType(String stem) {
        if (stem.contains("____") || stem.contains("（ ）") || stem.contains("( )")) {
            return "FILL";
        }
        if (stem.contains("A.") && stem.contains("B.")) {
            return "CHOICE";
        }
        return "SUBJECTIVE";
    }
}
