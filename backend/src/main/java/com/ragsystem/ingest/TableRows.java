package com.ragsystem.ingest;

import java.util.ArrayList;
import java.util.List;

/**
 * The one way every extractor writes a table: the first row is the header, and each later row becomes
 * "- Header: value; Header: value". Column names stay attached to every row, so a row still makes sense
 * after chunking and matches questions phrased with the header words.
 */
final class TableRows {
    private TableRows() {
    }

    static String render(List<List<String>> rows) {
        List<List<String>> clean = new ArrayList<>();
        for (List<String> r : rows) {
            List<String> cells = r.stream().map(c -> c.replaceAll("\\s+", " ").strip()).toList();
            if (cells.stream().anyMatch(c -> !c.isEmpty())) {
                clean.add(cells);
            }
        }
        if (clean.isEmpty()) {
            return "";
        }
        if (clean.size() == 1) {
            return String.join(" | ", clean.getFirst()) + "\n";
        }
        List<String> header = new ArrayList<>(clean.getFirst());
        int width = clean.stream().mapToInt(List::size).max().orElse(0);
        for (int i = 0; i < width; i++) {
            if (i >= header.size()) {
                header.add("Column " + (i + 1));
            } else if (header.get(i).isEmpty()) {
                header.set(i, "Column " + (i + 1));
            }
        }
        StringBuilder sb = new StringBuilder("\nTable (").append(String.join(", ", header)).append("):\n");
        for (List<String> row : clean.subList(1, clean.size())) {
            List<String> pairs = new ArrayList<>();
            for (int i = 0; i < row.size(); i++) {
                if (!row.get(i).isEmpty()) {
                    pairs.add(header.get(i) + ": " + row.get(i));
                }
            }
            if (!pairs.isEmpty()) {
                sb.append("- ").append(String.join("; ", pairs)).append('\n');
            }
        }
        return sb.append('\n').toString();
    }
}
