package com.studyplan.service;

import java.text.Normalizer;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;

import org.springframework.stereotype.Component;

/**
 * 客观题自动判分（UC-S-02 第 4 步，规则需在前端页面写明）：
 * <ul>
 *   <li>单选 CHOICE：与标准答案字母一致得满分，否则 0 分</li>
 *   <li>多选 MULTI：全对满分；只漏选、没有错选得一半分（向下取整）；有错选 0 分</li>
 *   <li>填空 FILL：忽略首尾及中间空格、全角半角、英文大小写后完全一致得满分</li>
 *   <li>主观 SUBJECTIVE：不自动判分，给出参考答案并标记"待批阅"</li>
 *   <li>未作答：0 分，记为错误</li>
 * </ul>
 */
@Component
public class GradingService {

    public enum Verdict { CORRECT, PARTIAL, WRONG, UNANSWERED, PENDING }

    /** isCorrect：1 正确 / 0 错误 / null 待批阅；score：null 表示待批阅 */
    public record Outcome(Verdict verdict, Integer isCorrect, Integer score) {
        public boolean countsAsWrong() {
            return verdict == Verdict.WRONG || verdict == Verdict.PARTIAL;
        }
    }

    public Outcome grade(String type, String standardAnswer, String studentAnswer, int fullScore) {
        if ("SUBJECTIVE".equals(type)) {
            return new Outcome(Verdict.PENDING, null, null);
        }
        if (studentAnswer == null || studentAnswer.isBlank()) {
            return new Outcome(Verdict.UNANSWERED, 0, 0);
        }
        return switch (type) {
            case "CHOICE" -> letters(studentAnswer).equals(letters(standardAnswer)) && letters(studentAnswer).size() == 1
                    ? correct(fullScore) : wrong();
            case "MULTI" -> gradeMulti(letters(standardAnswer), letters(studentAnswer), fullScore);
            case "FILL" -> normalizeFill(studentAnswer).equals(normalizeFill(standardAnswer)) ? correct(fullScore) : wrong();
            default -> throw new IllegalArgumentException("未知题型：" + type);
        };
    }

    private static Outcome gradeMulti(Set<Character> standard, Set<Character> answer, int fullScore) {
        if (answer.isEmpty()) {
            return new Outcome(Verdict.UNANSWERED, 0, 0);
        }
        if (answer.equals(standard)) {
            return correct(fullScore);
        }
        if (standard.containsAll(answer)) {
            return new Outcome(Verdict.PARTIAL, 0, fullScore / 2);
        }
        return wrong();
    }

    /** "a, C" → {A, C}：只取 A~Z 字母，大小写与分隔符无关；全角字母先转半角 */
    static Set<Character> letters(String s) {
        Set<Character> set = new TreeSet<>();
        if (s == null) {
            return set;
        }
        for (char ch : Normalizer.normalize(s, Normalizer.Form.NFKC).toUpperCase(Locale.ROOT).toCharArray()) {
            if (ch >= 'A' && ch <= 'Z') {
                set.add(ch);
            }
        }
        return set;
    }

    /** 全角转半角（NFKC），去掉所有空白，英文统一小写 */
    static String normalizeFill(String s) {
        if (s == null) {
            return "";
        }
        return Normalizer.normalize(s, Normalizer.Form.NFKC).replaceAll("\\s+", "").toLowerCase(Locale.ROOT);
    }

    private static Outcome correct(int fullScore) {
        return new Outcome(Verdict.CORRECT, 1, fullScore);
    }

    private static Outcome wrong() {
        return new Outcome(Verdict.WRONG, 0, 0);
    }
}
