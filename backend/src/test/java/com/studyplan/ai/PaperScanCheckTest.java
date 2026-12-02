package com.studyplan.ai;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

/** 整卷识别后对"这一题切歪了"的启发式判断 */
class PaperScanCheckTest {

    private List<String> check(String stem, List<String> options, String answer, String type) {
        return CompatiblePaperScanConfiguration.check(stem, options, answer, type);
    }

    @Test
    void cleanQuestionHasNoWarnings() {
        assertThat(check("已知抛物线 y = x² - 4x + 3，求顶点坐标。", List.of(), "顶点 (2, -1)", "SUBJECTIVE"))
                .isEmpty();
    }

    @Test
    void tooShortStemIsFlagged() {
        assertThat(check("求值。", List.of(), "3", "SUBJECTIVE"))
                .anyMatch(w -> w.contains("题干太短"));
    }

    @Test
    void twoBlankPairsMeansMergedQuestions() {
        assertThat(check("已知 a = 3（ ），b = 5（ ），求 a + b。", List.of(), "8", "FILL"))
                .anyMatch(w -> w.contains("两道题并成了一道"));
    }

    @Test
    void stemStartingWithOptionMeansOptionLeaked() {
        assertThat(check("A. 第一项\nB. 第二项\n下列说法正确的是？", List.of(), "A", "CHOICE"))
                .anyMatch(w -> w.contains("上一题的选项"));
    }

    @Test
    void innerNumberingMeansNotSplitCleanly() {
        assertThat(check("第一题的内容。\n2. 第二题也在这里。", List.of(), "x", "SUBJECTIVE"))
                .anyMatch(w -> w.contains("没切干净"));
    }

    @Test
    void choiceWithoutOptionsIsFlagged() {
        assertThat(check("下列各数中最小的数是？", List.of(), "A", "CHOICE"))
                .anyMatch(w -> w.contains("没识别到选项"));
    }

    @Test
    void missingAnswerIsFlagged() {
        assertThat(check("解方程 x² - 5x + 6 = 0。", List.of(), "  ", "SUBJECTIVE"))
                .anyMatch(w -> w.contains("没识别到答案"));
    }

    @Test
    void decimalsAreNotMistakenForQuestionNumbers() {
        assertThat(check("取 3.14 为圆周率，求半径为 2 的圆面积。", List.of(), "12.56", "SUBJECTIVE"))
                .noneMatch(w -> w.contains("没切干净"));
    }
}
