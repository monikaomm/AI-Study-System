package com.studyplan.service;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.studyplan.service.GradingService.Outcome;
import com.studyplan.service.GradingService.Verdict;

class GradingServiceTest {

    private final GradingService grading = new GradingService();

    @ParameterizedTest
    @CsvSource({"A,CORRECT,10", "a,CORRECT,10", "' A ',CORRECT,10", "Ａ,CORRECT,10", "B,WRONG,0", "AB,WRONG,0"})
    void singleChoice(String answer, Verdict verdict, int score) {
        Outcome o = grading.grade("CHOICE", "A", answer, 10);
        assertThat(o.verdict()).isEqualTo(verdict);
        assertThat(o.score()).isEqualTo(score);
    }

    @ParameterizedTest
    @CsvSource({
            "AC,CORRECT,10,1", "CA,CORRECT,10,1", "'a, c',CORRECT,10,1",
            "A,PARTIAL,5,0", "C,PARTIAL,5,0",
            "AB,WRONG,0,0", "ABC,WRONG,0,0", "B,WRONG,0,0"})
    void multipleChoiceHalfCreditForMissingOnly(String answer, Verdict verdict, int score, int isCorrect) {
        Outcome o = grading.grade("MULTI", "AC", answer, 10);
        assertThat(o.verdict()).isEqualTo(verdict);
        assertThat(o.score()).isEqualTo(score);
        assertThat(o.isCorrect()).isEqualTo(isCorrect);
    }

    @Test
    void multiplePartialScoreRoundsDown() {
        assertThat(grading.grade("MULTI", "ABC", "A", 5).score()).isEqualTo(2);
    }

    @ParameterizedTest
    @CsvSource({"-4,CORRECT", "' -4 ',CORRECT", "－４,CORRECT", "4,WRONG", "- 4,CORRECT"})
    void fillNormalizesWidthAndSpaces(String answer, Verdict verdict) {
        assertThat(grading.grade("FILL", "-4", answer, 10).verdict()).isEqualTo(verdict);
    }

    @Test
    void fillIgnoresCase() {
        assertThat(grading.grade("FILL", "bought", "Bought", 10).verdict()).isEqualTo(Verdict.CORRECT);
    }

    @Test
    void blankAnswerIsUnansweredAndScoresZero() {
        Outcome o = grading.grade("FILL", "4", "  ", 10);
        assertThat(o.verdict()).isEqualTo(Verdict.UNANSWERED);
        assertThat(o.score()).isZero();
        assertThat(o.countsAsWrong()).isFalse();
    }

    @Test
    void subjectiveIsPendingWithoutScore() {
        Outcome o = grading.grade("SUBJECTIVE", "参考答案", "我的作答", 10);
        assertThat(o.verdict()).isEqualTo(Verdict.PENDING);
        assertThat(o.isCorrect()).isNull();
        assertThat(o.score()).isNull();
    }
}
