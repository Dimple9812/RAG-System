package com.ragsystem.ingest;

import java.util.ArrayList;
import java.util.List;

/** CSV/TSV files: RFC 4180 parsing (quoted fields, embedded commas and newlines), rows rendered with their headers. */
public final class CsvExtractor {

    static final int ROWS_PER_SECTION = 50;

    private CsvExtractor() {
    }

    public static String toMarkdown(String text, char sep) {
        List<List<String>> rows = parse(text, sep);
        if (rows.isEmpty()) {
            return "";
        }
        // sections of N rows, each repeating the header, so every chunk is self-describing
        StringBuilder out = new StringBuilder();
        List<String> header = rows.getFirst();
        for (int from = 1; from < Math.max(2, rows.size()); from += ROWS_PER_SECTION) {
            int to = Math.min(rows.size(), from + ROWS_PER_SECTION);
            List<List<String>> part = new ArrayList<>();
            part.add(header);
            part.addAll(rows.subList(Math.min(from, rows.size()), to));
            out.append("## Rows ").append(from).append('–').append(Math.max(from, to - 1)).append("\n\n").append(TableRows.render(part));
        }
        return out.toString().strip();
    }

    static List<List<String>> parse(String text, char sep) {
        List<List<String>> rows = new ArrayList<>();
        List<String> row = new ArrayList<>();
        StringBuilder f = new StringBuilder();
        boolean quoted = false;
        String s = text.startsWith("﻿") ? text.substring(1) : text;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (quoted) {
                if (c == '"' && i + 1 < s.length() && s.charAt(i + 1) == '"') {
                    f.append('"');
                    i++;
                } else if (c == '"') {
                    quoted = false;
                } else {
                    f.append(c);
                }
            } else if (c == '"' && f.isEmpty()) {
                quoted = true;
            } else if (c == sep) {
                row.add(f.toString());
                f.setLength(0);
            } else if (c == '\n' || c == '\r') {
                if (c == '\r' && i + 1 < s.length() && s.charAt(i + 1) == '\n') {
                    i++;
                }
                row.add(f.toString());
                f.setLength(0);
                if (!(row.size() == 1 && row.getFirst().isEmpty())) {
                    rows.add(row);
                }
                row = new ArrayList<>();
            } else {
                f.append(c);
            }
        }
        if (!f.isEmpty() || !row.isEmpty()) {
            row.add(f.toString());
            rows.add(row);
        }
        return rows;
    }
}
