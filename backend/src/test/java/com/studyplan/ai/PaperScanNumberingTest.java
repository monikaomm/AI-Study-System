package com.studyplan.ai;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class PaperScanNumberingTest {

    @Test
    void preservesThePrintedOffsetsAcrossQuestionNumberStyles() {
        String page = "说明\r\n  ２４．请计算。\r\n1 Work out the square.\n"
                + "[5] Draw a line.\n③求面积。\n**46、** 答题。\n(7) Evaluate the expression.";

        assertThat(PaperScanNumbering.numberedLines(page)).containsExactly(
                new PaperScanNumbering.NumberedLine("24", page.indexOf("  ２４")),
                new PaperScanNumbering.NumberedLine("1", page.indexOf("1 Work")),
                new PaperScanNumbering.NumberedLine("5", page.indexOf("[5]")),
                new PaperScanNumbering.NumberedLine("3", page.indexOf("③")),
                new PaperScanNumbering.NumberedLine("46", page.indexOf("**46")),
                new PaperScanNumbering.NumberedLine("7", page.indexOf("(7)")));
    }

    @Test
    void associatesStandaloneNumbersWithTheFollowingQuestionText() {
        String page = "[5]\n\nWrite one word for this meaning.\n  ６\n求 x 的值。\n[PAGE 4]";

        assertThat(PaperScanNumbering.hasNumber(page, "５．")).isTrue();
        assertThat(PaperScanNumbering.hasNumber(page, "(06)")).isTrue();
        assertThat(PaperScanNumbering.hasNumber(page, "4")).isFalse();
    }

    @Test
    void keepsBoxedQuestionNumbersButExcludesMarksBetweenSubparts() {
        String page = """
                [5]
                Write one word for this meaning.
                7 Calculate the two vector results.
                (a) Find the difference between the vectors.
                [2]
                (b) Find the magnitude of the second vector.
                """;

        assertThat(PaperScanNumbering.numberedLines(page)).extracting(PaperScanNumbering.NumberedLine::number)
                .containsExactly("5", "7");
    }

    @Test
    void rejectsDecimalsTableRowsScoresAndPageFurniture() {
        String page = """
                3.14 is a decimal.
                7:30 is a time.
                5 10 20 30
                8 30 cm
                9 | 4 | 8
                11 density
                13–20 answer the following questions.
                2 marks
                10 of 20
                17
                Calculators must not be used in this paper.
                Refer to question 19 above.
                20
                [PAGE 20]
                """;

        assertThat(PaperScanNumbering.numberedLines(page)).isEmpty();
        assertThat(PaperScanNumbering.hasNumber(page, "")).isFalse();
        assertThat(PaperScanNumbering.canonical("1–3")).isEmpty();
        assertThat(PaperScanNumbering.canonical("0")).isEmpty();
    }
}
