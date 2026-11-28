package com.ragsystem.ingest;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Text from an uploaded PDF, one "## Page n" section per page so chunks and citations point to a page.
 *
 * Tables: PDF text has no table structure, only positioned glyphs. A horizontal gap between glyphs much
 * wider than a space marks a cell boundary. Two or more consecutive lines with the same number (>= 2) of
 * cells are treated as a table whose first line is the header, and each row is written as
 * "Header: value; Header: value". That keeps the column names attached to every row, so a row still
 * makes sense after chunking and matches questions phrased with the header words.
 */
public final class PdfExtractor {

    static final String CELL = "␟"; // a separator that never occurs in real text
    private static final float GAP_FACTOR = 2.5f; // gap > 2.5 space widths = new cell

    private PdfExtractor() {
    }

    public static String toMarkdown(byte[] pdf) throws IOException {
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            PDFTextStripper stripper = new CellAwareStripper();
            stripper.setSortByPosition(true);
            StringBuilder out = new StringBuilder();
            for (int p = 1; p <= doc.getNumberOfPages(); p++) {
                stripper.setStartPage(p);
                stripper.setEndPage(p);
                String page = stripper.getText(doc);
                if (!page.isBlank()) {
                    out.append("## Page ").append(p).append("\n\n").append(tables(page)).append("\n\n");
                }
            }
            return out.toString().strip();
        }
    }

    /**
     * PDFBox reports a line as words (writeString per word, writeWordSeparator between them). The words
     * of a line are buffered with their x extents; at the end of the line each gap becomes a space or,
     * when much wider than a space, a cell separator.
     */
    static final class CellAwareStripper extends PDFTextStripper {
        private record Word(String text, float start, float end, float space) { }

        private final List<Word> line = new ArrayList<>();

        CellAwareStripper() throws IOException {
            super();
        }

        @Override
        protected void writeString(String text, List<TextPosition> positions) {
            if (positions.isEmpty()) {
                return;
            }
            TextPosition first = positions.getFirst();
            TextPosition last = positions.getLast();
            line.add(new Word(text, first.getXDirAdj(), last.getXDirAdj() + last.getWidthDirAdj(), Math.max(first.getWidthOfSpace(), 1f)));
        }

        @Override
        protected void writeWordSeparator() {
            // decided per gap in flush()
        }

        @Override
        protected void writeLineSeparator() throws IOException {
            flush();
            super.writeLineSeparator();
        }

        @Override
        protected void writePageEnd() throws IOException {
            flush();
            super.writePageEnd();
        }

        private void flush() throws IOException {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < line.size(); i++) {
                Word w = line.get(i);
                if (i > 0) {
                    Word prev = line.get(i - 1);
                    sb.append(w.start() - prev.end() > GAP_FACTOR * prev.space() ? CELL : " ");
                }
                sb.append(w.text());
            }
            line.clear();
            if (!sb.isEmpty()) {
                writeString(sb.toString());
            }
        }
    }

    static String tables(String text) {
        List<String> lines = new ArrayList<>();
        for (String l : text.split("\n")) {
            if (!l.isBlank()) {
                lines.add(l.strip());
            }
        }
        StringBuilder out = new StringBuilder();
        int i = 0;
        while (i < lines.size()) {
            int n = cells(lines.get(i)).size();
            int j = i;
            while (n >= 2 && j < lines.size() && cells(lines.get(j)).size() == n) {
                j++;
            }
            if (n >= 2 && j - i >= 2) {
                List<String> header = cells(lines.get(i));
                out.append("\nTable (").append(String.join(", ", header)).append("):\n");
                for (int k = i + 1; k < j; k++) {
                    List<String> row = cells(lines.get(k));
                    List<String> pairs = new ArrayList<>();
                    for (int c = 0; c < n; c++) {
                        pairs.add(header.get(c) + ": " + row.get(c));
                    }
                    out.append("- ").append(String.join("; ", pairs)).append('\n');
                }
                out.append('\n');
                i = j;
            } else {
                out.append(lines.get(i).replace(CELL, "  ")).append('\n');
                i++;
            }
        }
        return out.toString();
    }

    static List<String> cells(String line) {
        List<String> out = new ArrayList<>();
        for (String c : line.split(CELL)) {
            if (!c.isBlank()) {
                out.add(c.strip());
            }
        }
        return out;
    }
}
