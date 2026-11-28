package com.ragsystem.ingest;

import com.ragsystem.common.ApiException;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

public class ExtractorsTest {

    public static byte[] docx(String bodyXml) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(out)) {
            z.putNextEntry(new ZipEntry("[Content_Types].xml"));
            z.write("<Types/>".getBytes());
            z.putNextEntry(new ZipEntry("word/document.xml"));
            z.write(("<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"><w:body>"
                    + bodyXml + "</w:body></w:document>").getBytes(StandardCharsets.UTF_8));
        }
        return out.toByteArray();
    }

    public static String p(String style, String text) {
        return "<w:p>" + (style == null ? "" : "<w:pPr><w:pStyle w:val=\"" + style + "\"/></w:pPr>")
                + "<w:r><w:t>" + text + "</w:t></w:r></w:p>";
    }

    public static String row(String... cells) {
        StringBuilder sb = new StringBuilder("<w:tr>");
        for (String c : cells) {
            sb.append("<w:tc>").append(p(null, c)).append("</w:tc>");
        }
        return sb.append("</w:tr>").toString();
    }

    @Test
    void docxHeadingsParagraphsAndTables() throws Exception {
        String md = DocxExtractor.toMarkdown(docx(p("Title", "Leave Policy") + p("Heading2", "Annual leave")
                + p(null, "Staff get 24 days a year.") + "<w:tbl>" + row("Grade", "Days") + row("Junior", "20") + row("Senior", "28") + "</w:tbl>"));
        assertThat(md).contains("# Leave Policy").contains("## Annual leave").contains("Staff get 24 days a year.")
                .contains("Table (Grade, Days):").contains("- Grade: Junior; Days: 20").contains("- Grade: Senior; Days: 28");
    }

    @Test
    void docxRejectsDoctypeAndNonWordFiles() throws Exception {
        byte[] evil = docx("").clone();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(out)) {
            z.putNextEntry(new ZipEntry("word/document.xml"));
            z.write("<!DOCTYPE x [<!ENTITY e SYSTEM \"file:///etc/passwd\">]><x>&e;</x>".getBytes());
        }
        assertThatThrownBy(() -> DocxExtractor.toMarkdown(out.toByteArray())).isInstanceOf(java.io.IOException.class);
        assertThatThrownBy(() -> DocxExtractor.toMarkdown("not a zip".getBytes())).isInstanceOf(java.io.IOException.class);
        assertThat(evil).isNotEmpty();
    }

    @Test
    void htmlKeepsStructureAndDropsChrome() {
        HtmlExtractor.Result r = HtmlExtractor.toMarkdown("""
                <html><head><title>Pricing</title><script>var x=1</script></head><body>
                <nav>Home | About</nav><h1>Plans</h1><p>Choose a plan.</p>
                <table><tr><th>Plan</th><th>Price</th></tr><tr><td>Basic</td><td>$5</td></tr></table>
                <ul><li>Cancel anytime</li></ul><footer>© 2026</footer></body></html>""");
        assertThat(r.title()).isEqualTo("Pricing");
        assertThat(r.markdown()).contains("# Plans").contains("Choose a plan.").contains("- Plan: Basic; Price: $5")
                .contains("- Cancel anytime").doesNotContain("Home | About").doesNotContain("var x").doesNotContain("2026");
    }

    @Test
    void csvParsesQuotesAndRepeatsHeadersPerSection() {
        String csv = "name,city,note\n\"Smith, J\",Pune,\"says \"\"hi\"\"\"\nLee,Delhi,\n";
        assertThat(CsvExtractor.parse(csv, ',')).containsExactly(List.of("name", "city", "note"),
                List.of("Smith, J", "Pune", "says \"hi\""), List.of("Lee", "Delhi", ""));
        String md = CsvExtractor.toMarkdown(csv, ',');
        assertThat(md).contains("- name: Smith, J; city: Pune; note: says \"hi\"").contains("- name: Lee; city: Delhi");

        StringBuilder big = new StringBuilder("id,v\n");
        for (int i = 1; i <= 120; i++) {
            big.append(i).append(",x\n");
        }
        String out = CsvExtractor.toMarkdown(big.toString(), ',');
        assertThat(out).contains("## Rows 1–50").contains("## Rows 51–100").contains("## Rows 101–120");
        assertThat(out.split("Table \\(id, v\\)", -1)).hasSize(4);
    }

    @Test
    void tableRowsNamesMissingHeaders() {
        assertThat(TableRows.render(List.of(List.of("A", ""), List.of("1", "2", "3"))))
                .contains("- A: 1; Column 2: 2; Column 3: 3");
    }

    @Test
    void dispatchesByExtension() {
        assertThat(DocumentExtractor.extract("notes_v2.md", "# Hi\n\nBody".getBytes()).fileType()).isEqualTo("md");
        assertThat(DocumentExtractor.extract("data.tsv", "a\tb\n1\t2".getBytes()).markdown()).contains("- a: 1; b: 2");
        assertThatThrownBy(() -> DocumentExtractor.extract("x.exe", new byte[1]))
                .isInstanceOf(ApiException.class).hasMessageContaining(".docx");
    }
}
