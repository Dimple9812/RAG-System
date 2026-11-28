package com.ragsystem.ingest;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;

import static org.assertj.core.api.Assertions.assertThat;

class PdfExtractorTest {

    @Test
    void rewritesTableRowsWithTheirHeaders() throws Exception {
        String md = PdfExtractor.toMarkdown(pdf());
        assertThat(md).startsWith("## Page 1")
                .contains("Some intro text.")
                .contains("Table (Name, Port, Owner):")
                .contains("- Name: api; Port: 8080; Owner: Team A")
                .contains("- Name: db; Port: 5432; Owner: Team B");
    }

    @Test
    void singleLinesWithGapsAreNotTables() {
        String sep = PdfExtractor.CELL;
        assertThat(PdfExtractor.tables("a" + sep + "b\nplain line\n")).doesNotContain("Table (");
    }

    private static byte[] pdf() throws Exception {
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDPage page = new PDPage();
            doc.addPage(page);
            PDType1Font font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                text(cs, font, 72, 720, "Some intro text.");
                String[][] rows = {{"Name", "Port", "Owner"}, {"api", "8080", "Team A"}, {"db", "5432", "Team B"}};
                for (int r = 0; r < rows.length; r++) {
                    for (int c = 0; c < 3; c++) {
                        text(cs, font, 72 + c * 150, 680 - r * 20, rows[r][c]);
                    }
                }
            }
            doc.save(out);
            return out.toByteArray();
        }
    }

    private static void text(PDPageContentStream cs, PDType1Font f, float x, float y, String s) throws Exception {
        cs.beginText();
        cs.setFont(f, 11);
        cs.newLineAtOffset(x, y);
        cs.showText(s);
        cs.endText();
    }
}
