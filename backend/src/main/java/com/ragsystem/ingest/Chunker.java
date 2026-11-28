package com.ragsystem.ingest;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Splits Markdown by headings first (each chunk knows its heading path), then packs paragraphs
 * up to a target size with a small overlap. Fenced code blocks and Markdown tables are never cut
 * in the middle unless a single one exceeds the hard maximum.
 */
public final class Chunker {

    public record Chunk(int ordinal, String headingPath, String content) { }

    private static final Pattern HEADING = Pattern.compile("^(#{1,6})\\s+(.+?)\\s*#*\\s*$");

    private final int target;
    private final int max;
    private final int overlap;

    public Chunker(int targetChars, int maxChars, int overlapChars) {
        this.target = targetChars;
        this.max = maxChars;
        this.overlap = overlapChars;
    }

    public List<Chunk> split(String title, String markdown) {
        List<Section> sections = sections(title, markdown);
        List<Chunk> out = new ArrayList<>();
        for (Section s : sections) {
            for (String piece : pack(blocks(s.body))) {
                if (!piece.isBlank()) {
                    out.add(new Chunk(out.size(), s.path, piece.strip()));
                }
            }
        }
        return out;
    }

    private record Section(String path, String body) { }

    private static List<Section> sections(String title, String md) {
        List<Section> out = new ArrayList<>();
        Deque<String[]> stack = new ArrayDeque<>(); // {level, text}
        StringBuilder body = new StringBuilder();
        String path = title;
        boolean inFence = false;
        for (String line : md.split("\n", -1)) {
            if (line.stripLeading().startsWith("```") || line.stripLeading().startsWith("~~~")) {
                inFence = !inFence;
            }
            Matcher h = inFence ? null : HEADING.matcher(line);
            if (h != null && h.matches()) {
                out.add(new Section(path, body.toString()));
                body.setLength(0);
                int level = h.group(1).length();
                while (!stack.isEmpty() && Integer.parseInt(stack.peek()[0]) >= level) {
                    stack.pop();
                }
                stack.push(new String[] {String.valueOf(level), h.group(2).replaceAll("\\s*\\{#[^}]*}$", "")});
                StringBuilder p = new StringBuilder(title);
                stack.descendingIterator().forEachRemaining(e -> p.append(" > ").append(e[1]));
                path = p.toString();
            } else {
                body.append(line).append('\n');
            }
        }
        out.add(new Section(path, body.toString()));
        out.removeIf(s -> s.body.isBlank());
        return out;
    }

    /** Paragraphs, with code fences and tables kept whole. */
    static List<String> blocks(String body) {
        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        boolean inFence = false;
        for (String line : body.split("\n", -1)) {
            boolean fence = line.stripLeading().startsWith("```") || line.stripLeading().startsWith("~~~");
            if (fence) {
                inFence = !inFence;
            }
            if (!inFence && !fence && line.isBlank()) {
                if (!cur.isEmpty()) {
                    out.add(cur.toString());
                    cur.setLength(0);
                }
            } else {
                cur.append(line).append('\n');
            }
        }
        if (!cur.isEmpty()) {
            out.add(cur.toString());
        }
        return out;
    }

    private List<String> pack(List<String> blocks) {
        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        for (String b : blocks) {
            for (String part : b.length() > max ? hardSplit(b) : List.of(b)) {
                if (!cur.isEmpty() && cur.length() + part.length() > target) {
                    out.add(cur.toString());
                    String tail = overlapTail(cur.toString());
                    cur.setLength(0);
                    cur.append(tail);
                }
                cur.append(part).append('\n');
            }
        }
        if (!cur.isEmpty() && !cur.toString().isBlank()) {
            // a tiny remainder that is only overlap would duplicate the previous chunk
            if (out.isEmpty() || cur.length() > overlap + 40) {
                out.add(cur.toString());
            }
        }
        return out;
    }

    /** The last sentences (up to the overlap size) of a chunk, carried into the next one. */
    private String overlapTail(String s) {
        if (overlap == 0 || s.contains("```")) {
            return "";
        }
        String t = s.strip();
        if (t.length() <= overlap) {
            return "";
        }
        int from = t.length() - overlap;
        int sentence = t.indexOf(". ", from);
        int start = sentence >= 0 && sentence < t.length() - 20 ? sentence + 2 : t.indexOf(' ', from) + 1;
        return start <= 0 ? "" : t.substring(start) + "\n";
    }

    /** A single oversized block: split on lines, then on whitespace. */
    private List<String> hardSplit(String block) {
        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        for (String line : block.split("\n")) {
            while (line.length() > max) {
                int cut = line.lastIndexOf(' ', max);
                cut = cut <= 0 ? max : cut;
                if (!cur.isEmpty()) {
                    out.add(cur.toString());
                    cur.setLength(0);
                }
                out.add(line.substring(0, cut));
                line = line.substring(cut).stripLeading();
            }
            if (cur.length() + line.length() + 1 > max && !cur.isEmpty()) {
                out.add(cur.toString());
                cur.setLength(0);
            }
            cur.append(line).append('\n');
        }
        if (!cur.isEmpty()) {
            out.add(cur.toString());
        }
        return out;
    }
}
