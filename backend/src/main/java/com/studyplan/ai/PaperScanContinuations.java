package com.studyplan.ai;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import com.studyplan.ai.PaperScanService.DraftQuestion;

/** Links the leading subpart of a page to the final question on the preceding printed page. */
final class PaperScanContinuations {

    private static final Pattern SUBPART = Pattern.compile("(?m)^\\h*[（(]([a-z]|[1-9])[）)]");
    private static final Pattern PAGE_HEADER = Pattern.compile("(?i)^(?:\\[page\\h+(\\d+)]|(?:page\\h+)?(\\d+)(?:\\h+of\\h+\\d+)?|第\\h*(\\d+)\\h*页(?:\\h*[/／]\\h*共\\h*\\d+\\h*页)?)\\h*\\R");
    private static final Pattern PAGE_FOOTER = Pattern.compile("(?im)^\\h*(?:\\[page\\h+\\d+]|\\[?turn over]?|©[^\\r\\n]*)\\h*(?:\\R|$)");
    private static final String REVIEW_WARNING = "已拼接下一页的小问，请核对题干与图表";

    private PaperScanContinuations() {
    }

    record ScannedPage(int index, Integer pageNo, String transcription, List<DraftQuestion> questions) {
    }

    record MergeResult(List<DraftQuestion> questions, Set<Integer> attachedPages, Set<Integer> unresolvedPages) {
    }

    private record Part(String label, String text) {
    }

    private record LastQuestion(int position, String transcription) {
    }

    static MergeResult merge(List<ScannedPage> pages, List<DraftQuestion> questions, int maxStemLength) {
        List<DraftQuestion> result = new ArrayList<>(questions);
        Map<DraftQuestion, Integer> positions = new IdentityHashMap<>();
        for (int i = 0; i < questions.size(); i++) {
            positions.put(questions.get(i), i);
        }
        Map<Integer, Long> occurrences = pages.stream().filter(page -> page.pageNo() != null)
                .collect(Collectors.groupingBy(ScannedPage::pageNo, Collectors.counting()));
        Map<Integer, LastQuestion> lastByPage = new HashMap<>();
        Set<Integer> attached = new HashSet<>();
        Set<Integer> unresolved = new HashSet<>();

        List<ScannedPage> ordered = pages.stream().sorted(Comparator.comparing(ScannedPage::pageNo,
                Comparator.nullsLast(Comparator.naturalOrder()))).toList();
        for (ScannedPage page : ordered) {
            Integer no = page.pageNo();
            boolean unique = no != null && occurrences.get(no) == 1;
            LastQuestion previous = unique ? lastByPage.get(no - 1) : null;
            Part part = leadingPart(page);
            LastQuestion continuation = null;
            if (part != null) {
                if (previous != null && attach(result, previous, part, maxStemLength)) {
                    attached.add(page.index());
                    continuation = new LastQuestion(previous.position(), part.text());
                } else {
                    unresolved.add(page.index());
                }
            }
            if (unique) {
                LastQuestion last = lastQuestion(page, positions);
                if (last != null || continuation != null) {
                    lastByPage.put(no, last != null ? last : continuation);
                }
            }
        }
        return new MergeResult(result, attached, unresolved);
    }

    private static Part leadingPart(ScannedPage page) {
        if (page.transcription() == null || page.transcription().isBlank()) {
            return null;
        }
        String transcription = page.transcription();
        String start = transcription.stripLeading();
        Matcher header = PAGE_HEADER.matcher(start);
        if (header.lookingAt() && page.pageNo() != null
                && List.of(1, 2, 3).stream().anyMatch(i -> page.pageNo().toString().equals(header.group(i)))) {
            start = start.substring(header.end()).stripLeading();
        }
        Matcher label = SUBPART.matcher(start);
        if (!label.lookingAt()) {
            return null;
        }
        int offset = transcription.length() - start.length();
        int firstLine = transcription.lastIndexOf('\n', offset - 1) + 1;
        Set<String> questionNumbers = page.questions().stream().map(DraftQuestion::no).collect(Collectors.toSet());
        int end = PaperScanNumbering.numberedLines(transcription).stream()
                .filter(line -> line.start() >= firstLine && questionNumbers.contains(line.number()))
                .mapToInt(PaperScanNumbering.NumberedLine::start).min().orElse(transcription.length());
        if (end <= offset) {
            return null;
        }
        String fragment = PAGE_FOOTER.matcher(transcription.substring(offset, end)).replaceAll("").strip();
        return new Part(label.group(1), fragment);
    }

    private static LastQuestion lastQuestion(ScannedPage page, Map<DraftQuestion, Integer> positions) {
        if (page.questions().isEmpty() || page.transcription() == null) {
            return null;
        }
        LastQuestion last = null;
        for (PaperScanNumbering.NumberedLine line : PaperScanNumbering.numberedLines(page.transcription())) {
            for (DraftQuestion question : page.questions()) {
                Integer position = positions.get(question);
                if (position != null && line.number().equals(question.no())) {
                    last = new LastQuestion(position, page.transcription().substring(line.start()));
                    break;
                }
            }
        }
        return last;
    }

    private static boolean attach(List<DraftQuestion> result, LastQuestion previous, Part part, int maxStemLength) {
        DraftQuestion question = result.get(previous.position());
        String stem = question.stem();
        char label = part.label().charAt(0);
        if (label == 'a' || label == '1' || part.text().isBlank()
                || stem.length() + part.text().length() + 1 > maxStemLength) {
            return false;
        }
        String predecessor = String.valueOf((char) (label - 1));
        boolean precedingPart = hasPart(stem, predecessor) || hasPart(previous.transcription(), predecessor);
        if (!precedingPart || hasPart(stem, part.label())) {
            return false;
        }
        List<String> warnings = new ArrayList<>(question.warnings());
        if (!warnings.contains(REVIEW_WARNING)) {
            warnings.add(REVIEW_WARNING);
        }
        result.set(previous.position(), new DraftQuestion(stem + "\n" + part.text(), question.options(),
                question.answer(), question.analysis(), question.type(), question.kpName(), question.pageNo(),
                question.no(), warnings));
        return true;
    }

    private static boolean hasPart(String text, String label) {
        return SUBPART.matcher(text).results().anyMatch(match -> match.group(1).equals(label));
    }
}
