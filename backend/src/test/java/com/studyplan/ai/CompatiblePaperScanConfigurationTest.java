package com.studyplan.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.studyplan.ai.PaperScanService.DraftQuestion;
import com.studyplan.ai.PaperScanService.Material;
import com.studyplan.ai.PaperScanService.ScanResult;
import com.studyplan.config.AppProperties;

class CompatiblePaperScanConfigurationTest {

    private final ObjectMapper json = new ObjectMapper();

    @Test
    void acceptsBareFullWidthAndBoxedQuestionNumbersInReverseUploadOrder() {
        ScanResult result = scan(
                new Page("circle diameter", "24．Find the length of the circle diameter.\n[PAGE 5]", """
                        {"pageNo":5,"questions":[{"no":"24","stem":"Find the length of the circle diameter."}]}
                        """),
                new Page("Write 57.3997", """
                        1 Work out (0.01)^2.
                        [2] Write 57.3997 correct to four significant figures.
                        [PAGE 3]
                        """, """
                        {"pageNo":3,"questions":[
                          {"no":"1","stem":"Work out (0.01)^2."},
                          {"no":"2","stem":"Write 57.3997 correct to four significant figures."}]}
                        """));

        assertThat(result.questions()).extracting(DraftQuestion::no).containsExactly("1", "2", "24");
    }

    @Test
    void dropsBlankAndFabricatedQuestionNumbers() {
        ScanResult result = scan(new Page("training schedule", """
                Players follow a training schedule for 10 weeks.
                3. How long is the training schedule?
                [PAGE 4]
                """, """
                {"pageNo":4,"questions":[
                  {"no":"","stem":"A fabricated blank-number question."},
                  {"no":"10","stem":"A number found only inside the reading passage."},
                  {"no":"99","stem":"A number absent from the page."},
                  {"no":"3","stem":"How long is the training schedule?"}]}
                """));

        assertThat(result.questions()).extracting(DraftQuestion::no).containsExactly("3");
    }

    @Test
    void keepsReadingPassageOnMixedPageWhenModelOmitsMaterial() {
        String passage = "The coastal train brings medical services to villages far from the nearest hospital.";
        ScanResult result = scan(new Page("coastal train", """
                B
                %s
                Its doctors and nurses help patients in these communities throughout the winter.

                8. What is the main role of the train?
                A. Carrying tourists. B. Providing medical care.
                C. Transporting goods. D. Training drivers.
                [PAGE 5]
                """.formatted(passage), """
                {"pageNo":5,"material":"","questions":[
                  {"no":"8","stem":"What is the main role of the train?","type":"CHOICE",
                   "options":["A. Carrying tourists.","B. Providing medical care.","C. Transporting goods.","D. Training drivers."]}]}
                """));

        assertThat(result.questions()).extracting(DraftQuestion::no).containsExactly("8");
        assertThat(result.materials()).extracting(Material::text).anySatisfy(text -> assertThat(text)
                .contains(passage).doesNotContain("8. What is the main role"));
    }

    @Test
    void recoversQuestionOmittedBeforeNextReadingPassageWithoutSwallowingThatPassage() {
        String nextPassage = "Cats make several distinct sounds to communicate with their owners.";
        ScanResult result = scan(new Page("festival visitors", """
                3. What can festival visitors make at the workshop?
                A. A painting.
                B. A paper sculpture.
                C. A short film.
                D. A map.

                B
                %s
                Their sounds vary according to what they need.

                4. What do the sounds communicate?
                A. Their needs. B. Their age. C. Their color. D. Their size.
                [PAGE 4]
                """.formatted(nextPassage), """
                {"pageNo":4,"material":"%s","questions":[
                  {"no":"4","stem":"What do the sounds communicate?","type":"CHOICE",
                   "options":["A. Their needs.","B. Their age.","C. Their color.","D. Their size."]}]}
                """.formatted(nextPassage)));

        assertThat(result.questions()).extracting(DraftQuestion::no).containsExactly("3", "4");
        DraftQuestion recovered = result.questions().get(0);
        assertThat(recovered.stem()).contains("What can festival visitors make").doesNotContain(nextPassage);
        assertThat(recovered.options()).hasSize(4);
    }

    @Test
    void countsFailedTranscriptionOnlyOnce() {
        ScanResult result = scan(new Page("working page", "3. Find the area of the working page.\n[PAGE 2]", """
                {"pageNo":2,"questions":[{"no":"3","stem":"Find the area of the working page."}]}
                """), new Page("unreadable image", null, null));

        assertThat(result.questions()).extracting(DraftQuestion::no).containsExactly("3");
        assertThat(result.notice()).contains("1 页").doesNotContain("2 页");
    }

    @Test
    void recoversIndependentQuestionsWhenSegmentationJsonIsMalformed() {
        ScanResult result = scan(new Page("school garden", """
                4. How many plants are in the school garden?
                (a) Count the seedlings.
                (b) Explain your choice.
                5. What is the area of the garden?
                [PAGE 7]
                """, "{not valid JSON"));

        assertThat(result.questions()).extracting(DraftQuestion::no).containsExactly("4", "5");
        assertThat(result.questions().get(0).stem()).contains("Count the seedlings", "Explain your choice");
    }

    @Test
    void mergesLeadingSubquestionIntoPreviousPrintedPageWhenUploadedInReverse() {
        ScanResult result = scan(new Page("frequency table", """
                10
                (b) The heights are also shown in the frequency table.
                Height (cm) | 0 < h <= 20 | 20 < h <= 30
                Frequency   | 120         | 80
                Complete the histogram to show this information.
                Page 10 of 20
                [PAGE 20]
                """, """
                {"pageNo":10,"material":"","questions":[],
                 "continuation":"(b) The heights are also shown in the frequency table.\\nComplete the histogram to show this information."}
                """), new Page("400 plants", """
                9
                16 A student measures the heights of 400 plants.
                (a) The cumulative frequency diagram shows the results.
                (i) Find an estimate for the median.
                Page 9 of 20
                [PAGE 20]
                """, """
                {"pageNo":9,"questions":[{"no":"16","stem":"A student measures the heights of 400 plants.\\n(a) The cumulative frequency diagram shows the results.\\n(i) Find the median."}]}
                """));

        assertThat(result.questions()).singleElement().satisfies(q -> {
            assertThat(q.no()).isEqualTo("16");
            assertThat(q.stem()).contains("Find the median", "(b)", "Complete the histogram");
            assertThat(q.warnings()).anySatisfy(warning -> assertThat(warning).contains("核对"));
        });
    }

    @Test
    void preservesUnresolvedContinuationWhenPrintedPageNumbersAreAmbiguous() {
        ScanResult result = scan(new Page("frequency table", """
                (b) Use the frequency table to complete the histogram.
                [PAGE 6]
                """, """
                {"questions":[]}
                """), new Page("400 plants", """
                16 A student measures the heights of 400 plants.
                (a) Estimate their median height.
                [PAGE 6]
                """, """
                {"questions":[{"no":"16","stem":"A student measures the heights of 400 plants.\\n(a) Estimate their median height."}]}
                """));

        assertThat(result.questions()).singleElement().satisfies(q -> assertThat(q.stem()).doesNotContain("frequency table"));
        assertThat(result.materials()).extracting(Material::text).anySatisfy(text -> assertThat(text).contains("frequency table"));
        assertThat(result.notice()).contains("无法确认所属题目");
    }

    @Test
    void keepsASingleQuestionNumberAboveItsFirstSubpart() {
        ScanResult result = scan(new Page("complete the table", """
                6
                (a) First complete the table.
                (b) Explain how you chose the missing numbers.
                [PAGE 6]
                """, """
                {"questions":[{"no":"6","stem":"(a) First complete the table.\\n(b) Explain how you chose the missing numbers."}]}
                """));

        assertThat(result.questions()).extracting(DraftQuestion::no).containsExactly("6");
    }

    private ScanResult scan(Page... fixture) {
        var client = mock(CompatibleAiClient.class);
        var props = new AppProperties();
        props.getAi().setModel("text-test");
        props.getAi().setVisionModel("vision-test");
        when(client.completeWith(nullable(String.class), nullable(String.class), any(), any(), any(), any()))
                .thenAnswer(invocation -> {
                    Object content = invocation.getArgument(3);
                    if (content instanceof String prompt) {
                        for (Page page : fixture) {
                            if (prompt.contains(page.anchor())) {
                                return page.cut();
                            }
                        }
                        throw new AssertionError("Unexpected segmentation request");
                    }

                    JsonNode parts = json.valueToTree(content);
                    String url = parts.at("/1/image_url/url").asText();
                    Page page = fixture[Base64.getDecoder().decode(url.substring(url.indexOf(',') + 1))[0]];
                    if (page.transcription() == null) {
                        throw new AiUnavailableException("vision fixture unavailable");
                    }
                    return page.transcription();
                });

        List<byte[]> images = new ArrayList<>();
        List<String> names = new ArrayList<>();
        for (byte index = 0; index < fixture.length; index++) {
            images.add(new byte[] { index });
            names.add("scan-" + (index + 1) + ".jpg");
        }
        PaperScanService service = new CompatiblePaperScanConfiguration().compatiblePaperScan(client, props, json);
        return service.scan(images, names, PaperScanService.ScanOptions.DEFAULT);
    }

    private record Page(String anchor, String transcription, String cut) {}
}
