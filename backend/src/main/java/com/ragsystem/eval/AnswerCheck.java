package com.ragsystem.eval;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Deterministic key-fact check: the answer passes when every group has at least one alternative in it.
 * Matching is case-insensitive with whitespace and backticks normalised; an alternative that is a bare
 * number must appear as a whole number (so "5" does not match "15" or "50").
 */
public final class AnswerCheck {

    private static final Pattern NUMBER = Pattern.compile("\\d+(?:\\.\\d+)?");

    private AnswerCheck() {
    }

    public record Result(boolean passed, String detail) { }

    public static Result check(String answer, List<List<String>> must) {
        String a = normalize(answer);
        List<String> missing = new ArrayList<>();
        for (List<String> group : must) {
            if (group.stream().noneMatch(alt -> contains(a, normalize(alt)))) {
                missing.add(String.join(" | ", group));
            }
        }
        return missing.isEmpty() ? new Result(true, "all " + must.size() + " facts present")
                : new Result(false, "missing: " + String.join("; ", missing));
    }

    static boolean contains(String text, String alt) {
        if (NUMBER.matcher(alt).matches()) {
            return Pattern.compile("(?<![\\d.])" + Pattern.quote(alt) + "(?![\\d]|\\.\\d)").matcher(text).find();
        }
        return text.contains(alt);
    }

    static String normalize(String s) {
        return s == null ? "" : s.toLowerCase(Locale.ROOT).replace("`", "").replace('–', '-').replaceAll("\\s+", " ");
    }
}
