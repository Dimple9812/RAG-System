package com.ragsystem.answer;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Finds [n] / [n, m] / [n][m] citation markers in an answer. */
public final class Citations {

    private static final Pattern MARKER = Pattern.compile("\\[(\\d{1,2}(?:\\s*,\\s*\\d{1,2})*)]");

    private Citations() {
    }

    public record Parsed(List<Integer> valid, List<Integer> invalid) { }

    /** @param contextSize how many numbered passages the model was given */
    public static Parsed parse(String answer, int contextSize) {
        Set<Integer> valid = new LinkedHashSet<>();
        Set<Integer> invalid = new LinkedHashSet<>();
        Matcher m = MARKER.matcher(answer == null ? "" : answer);
        while (m.find()) {
            for (String n : m.group(1).split(",")) {
                int i = Integer.parseInt(n.trim());
                (i >= 1 && i <= contextSize ? valid : invalid).add(i);
            }
        }
        return new Parsed(new ArrayList<>(valid), new ArrayList<>(invalid));
    }
}
