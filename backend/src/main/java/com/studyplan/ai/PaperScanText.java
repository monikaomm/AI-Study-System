package com.studyplan.ai;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.studyplan.ai.PaperScanNumbering.NumberedLine;

/** Extracts verifiable question boundaries and reading passages from one transcribed page. */
final class PaperScanText {

    private static final Pattern PAGE_LABEL = Pattern.compile(
            "(?im)^\\h*\\[PAGE\\h+([0-9]{1,3})]\\h*$");
    private static final Pattern PRINTED_PAGE = Pattern.compile(
            "(?im)^\\h*(?:page\\h+([0-9]{1,3})(?:\\h+of\\h+[0-9]{1,3})?"
            + "|(?:[\\p{IsHan}]{1,12}\\h+)?第\\h*([0-9]{1,3})\\h*页"
            + "(?:\\h*(?:[/／(（]\\h*)?共\\h*[0-9]{1,3}\\h*页[）)]?)?)\\h*$");
    private static final Pattern LEADING_PAGE_NUMBER = Pattern.compile("^(\\d{1,3})\\h*\\R");
    private static final Pattern CONTINUATION = Pattern.compile("(?i)^\\h*[（(][b-z2-9][）)]");
    private static final Pattern NESTED_NUMBER = Pattern.compile("^\\h*(?:[（(][０-９0-9]+[）)]|[①-⑳])");
    private static final Pattern READING_HEADING = Pattern.compile(
            "(?im)^\\h*(?:[A-H][.．)]?|(?:Text|Passage|Reading)\\h+[A-H0-9]+"
            + "|阅读材料(?:\\h*[一二三四五0-9]+)?[：:]?)\\h*$");
    private static final Pattern WORD = Pattern.compile("\\p{L}");
    private static final Pattern SENTENCE_END = Pattern.compile("[.!?。！？](?=\\s|\\p{IsHan}|$)");
    private static final Pattern NUMBER_PREFIX = Pattern.compile(
            "^\\h*(?:\\*{1,2})?(?:[①-⑳]|[（(\\[［]\\h*[0-9０-９]{1,3}\\h*[）)\\]］]"
            + "|[0-9０-９]{1,3}(?:\\*{1,2})?(?:[.．、。:：)）]|(?=\\h|\\R|$)))"
            + "(?:\\*{1,2})?\\h*");
    private static final Pattern OPTION = Pattern.compile(
            "(?m)(?:^\\h*|(?<=\\h))([A-F])[.．、)）]\\h*(?=\\S)");

    private PaperScanText() {
    }

    record Passage(int start, String body) {
    }

    record Page(Integer number, String body, List<NumberedLine> questions, List<Passage> passages) {

        String questionText(int position) {
            int start = questions.get(position).start();
            int next = position + 1 < questions.size() ? questions.get(position + 1).start() : body.length();
            int end = passages.stream().mapToInt(Passage::start).filter(at -> at > start && at < next)
                    .min().orElse(next);
            return NUMBER_PREFIX.matcher(body.substring(start, end)).replaceFirst("").strip();
        }
    }

    record QuestionText(String stem, List<String> options) {
    }

    static Page parse(String transcription) {
        Integer printed = lastPageNumber(PRINTED_PAGE, transcription);
        Integer labeled = lastPageNumber(PAGE_LABEL, transcription);
        Integer pageNumber = printed != null ? printed : labeled;
        String body = PRINTED_PAGE.matcher(PAGE_LABEL.matcher(transcription).replaceAll("")).replaceAll("").strip();
        Matcher topNumber = LEADING_PAGE_NUMBER.matcher(body);
        if (pageNumber != null && topNumber.find() && Integer.parseInt(topNumber.group(1)) == pageNumber
                && CONTINUATION.matcher(body.substring(topNumber.end()).stripLeading()).lookingAt()) {
            // A bare page number above a continuation is not a question heading.
            body = body.substring(topNumber.end()).stripLeading();
        }
        List<NumberedLine> questions = topLevelQuestions(body);
        return new Page(pageNumber, body, questions, findPassages(body, questions));
    }

    private static Integer lastPageNumber(Pattern pattern, String text) {
        Matcher matcher = pattern.matcher(text);
        Integer result = null;
        while (matcher.find()) {
            String digits = matcher.group(1);
            if (digits == null) {
                digits = matcher.group(2);
            }
            int number = Integer.parseInt(digits);
            if (number > 0) {
                result = number;
            }
        }
        return result;
    }

    private static List<NumberedLine> topLevelQuestions(String body) {
        List<NumberedLine> lines = PaperScanNumbering.numberedLines(body);
        // When the page also uses unparenthesized main numbers, parenthesized numbers and
        // circled digits are normally subparts of those questions.
        boolean plain = lines.stream().anyMatch(line -> !isNested(body, line));
        return plain ? lines.stream().filter(line -> !isNested(body, line)).toList() : lines;
    }

    private static boolean isNested(String body, NumberedLine line) {
        return NESTED_NUMBER.matcher(body).region(line.start(), body.length()).lookingAt();
    }

    private static List<Passage> findPassages(String body, List<NumberedLine> questions) {
        List<Passage> passages = new ArrayList<>();
        List<int[]> headings = READING_HEADING.matcher(body).results()
                .map(match -> new int[] {match.start(), match.end()}).toList();
        if (!questions.isEmpty()) {
            int firstHeading = headings.isEmpty() ? body.length() : headings.get(0)[0];
            String prefix = body.substring(0, Math.min(firstHeading, questions.get(0).start())).strip();
            if (isPassage(prefix)) {
                passages.add(new Passage(0, prefix));
            }
        }
        for (int i = 0; i < headings.size(); i++) {
            int start = headings.get(i)[0];
            int textStart = headings.get(i)[1];
            int nextHeading = i + 1 < headings.size() ? headings.get(i + 1)[0] : body.length();
            int end = questions.stream().mapToInt(NumberedLine::start)
                    .filter(offset -> offset > textStart && offset < nextHeading).min().orElse(nextHeading);
            String candidate = body.substring(textStart, end).strip();
            if (isPassage(candidate)) {
                passages.add(new Passage(start, candidate));
            }
        }
        return passages;
    }

    static boolean isPassage(String text) {
        return WORD.matcher(text).results().limit(65).count() >= 65
                && SENTENCE_END.matcher(text).results().limit(2).count() == 2;
    }

    static QuestionText separateOptions(String text) {
        var matches = OPTION.matcher(text).results().toList();
        if (matches.size() < 2 || matches.size() > 6 || !matches.get(0).group(1).equals("A")) {
            return new QuestionText(text, List.of());
        }
        List<String> options = new ArrayList<>();
        for (int i = 0; i < matches.size(); i++) {
            var match = matches.get(i);
            int end = i + 1 < matches.size() ? matches.get(i + 1).start() : text.length();
            String option = text.substring(match.end(), end).strip();
            if (option.isBlank() || match.group(1).charAt(0) != 'A' + i) {
                return new QuestionText(text, List.of());
            }
            options.add(match.group(1) + ". " + option);
        }
        String stem = text.substring(0, matches.get(0).start()).strip();
        return stem.isBlank() ? new QuestionText(text, List.of()) : new QuestionText(stem, options);
    }
}
