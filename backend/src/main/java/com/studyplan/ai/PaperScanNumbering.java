package com.studyplan.ai;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Recognizes printed question markers in the OCR text without changing their offsets. */
final class PaperScanNumbering {

    private static final Pattern LINE = Pattern.compile("[^\\r\\n\\u0085\\u2028\\u2029]+");
    private static final Pattern CIRCLED_DIGIT = Pattern.compile("[①-⑳]");
    private static final String DIGITS = "[0-9]{1,3}";
    private static final Pattern MARKER = Pattern.compile("^(?:\\*{1,2})?(?:"
            + "\\[\\h*(?<box>" + DIGITS + ")\\h*\\]|"
            + "\\(\\h*(?<paren>" + DIGITS + ")\\h*\\)|"
            + "(?<plain>" + DIGITS + ")(?:\\*{1,2})?(?<separator>[.)、。:]|(?=\\h|$)))"
            + "(?:\\*{1,2})?(?<body>.*)$");
    private static final Pattern PAGE_FURNITURE = Pattern.compile(
            "(?i)^(?:\\[/?page|page\\b|turn over\\b|copyright\\b|©|continued\\b|blank page\\b|"
            + "calculators?\\b.*(?:must not|not allowed)|do not write\\b|answer all (?:the )?questions\\b|"
            + "questions?\\h+\\d+\\h*[-–—~～]|第\\h*\\d+\\h*页|共\\h*\\d+\\h*页|"
            + "注意事项|考试时间|答题卡|姓名|准考证|试卷|数学试卷)");
    private static final Pattern SCORE_OR_RANGE = Pattern.compile(
            "(?i)^(?:marks?\\b|points?\\b|of\\h+\\d|分(?:钟|$|[）)])|页(?:$|[，。])|[-–—～~/]\\h*\\d)");
    private static final Pattern TEXT = Pattern.compile("\\p{L}");
    private static final Pattern EXPRESSION = Pattern.compile("[=+×÷√^?？<>≤≥]");
    private static final Pattern SINGLE_LATIN_WORD = Pattern.compile("[a-zA-Z]+");
    private static final Pattern FOLLOWING_SUBPART = Pattern.compile("(?i)^\\(\\h*(?:[b-hj-z]|[ivx]{2,})\\h*\\)");

    private PaperScanNumbering() {
    }

    record NumberedLine(String number, int start) {
    }

    /** Folds presentation variants such as ０３, (3), [3], and ③ to the same question number. */
    static String canonical(String value) {
        if (value == null) {
            return "";
        }
        Matcher marker = MARKER.matcher(normalize(value));
        return marker.matches() && marker.group("body").isBlank() ? number(marker) : "";
    }

    static boolean hasNumber(String pageText, String canonicalNumber) {
        String number = canonical(canonicalNumber);
        return !number.isEmpty() && numberedLines(pageText).stream().anyMatch(line -> number.equals(line.number()));
    }

    static List<NumberedLine> numberedLines(String pageText) {
        if (pageText == null || pageText.isBlank()) {
            return List.of();
        }
        List<NumberedLine> numbers = new ArrayList<>();
        Matcher lines = LINE.matcher(pageText);
        NumberedLine pending = null;
        boolean pendingBracketed = false;
        while (lines.find()) {
            String line = normalize(lines.group());
            if (line.isBlank()) {
                continue;
            }
            Matcher marker = MARKER.matcher(line);
            if (!marker.matches()) {
                // A standalone mark such as [2] before (b) belongs to the preceding subpart.
                if (pending != null && isBody(line) && (!pendingBracketed || !FOLLOWING_SUBPART.matcher(line).find())) {
                    numbers.add(pending);
                }
                pending = null;
                continue;
            }
            pending = null;
            String number = number(marker);
            if (number.isEmpty()) {
                continue;
            }
            var candidate = new NumberedLine(number, lines.start());
            String body = marker.group("body");
            String separator = marker.group("separator");
            if (body.isBlank()) {
                pending = candidate;
                pendingBracketed = marker.group("box") != null;
            } else if (isQuestionBody(body, separator)) {
                numbers.add(candidate);
            }
        }
        return numbers;
    }

    private static boolean isQuestionBody(String body, String separator) {
        String text = body.strip();
        if (!isBody(text)) {
            return false;
        }
        if (Character.isDigit(text.charAt(0))) {
            // A point or colon touching the next digit is a decimal or time rather than a question marker.
            if ((".".equals(separator) || ":".equals(separator)) && Character.isDigit(body.charAt(0))) {
                return false;
            }
            // Bare aligned numbers occur in tables. A leading numeral is still valid in an expression.
            return !"".equals(separator) || EXPRESSION.matcher(text).find();
        }
        return !"".equals(separator) || !SINGLE_LATIN_WORD.matcher(text).matches();
    }

    private static boolean isBody(String text) {
        return !PAGE_FURNITURE.matcher(text).find() && !SCORE_OR_RANGE.matcher(text).find()
                && !text.startsWith("|") && (TEXT.matcher(text).find() || EXPRESSION.matcher(text).find());
    }

    private static String number(Matcher marker) {
        String digits = marker.group("box");
        if (digits == null) {
            digits = marker.group("paren");
        }
        if (digits == null) {
            digits = marker.group("plain");
        }
        int number = Integer.parseInt(digits);
        return number == 0 ? "" : Integer.toString(number);
    }

    private static String normalize(String value) {
        // NFKC makes ③ a plain 3. Keep its explicit boundary for adjacent text such as ③求x.
        String marked = CIRCLED_DIGIT.matcher(value).replaceAll(match -> "(" + Character.getNumericValue(match.group().charAt(0)) + ")");
        return Normalizer.normalize(marked, Normalizer.Form.NFKC).strip();
    }
}
