package com.ragsystem.ingest;

import com.ragsystem.common.ApiException;
import org.springframework.http.HttpStatus;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;

/** Picks the extractor for an uploaded file by its extension and returns a title plus Markdown. */
public final class DocumentExtractor {

    public static final List<String> SUPPORTED = List.of("pdf", "docx", "html", "htm", "md", "markdown", "txt", "csv", "tsv");

    private DocumentExtractor() {
    }

    public record Extracted(String title, String markdown, String fileType) { }

    public static Extracted extract(String filename, byte[] bytes) {
        String lower = filename.toLowerCase(Locale.ROOT);
        String ext = lower.contains(".") ? lower.substring(lower.lastIndexOf('.') + 1) : "";
        String title = filename.replaceFirst("\\.[^.]+$", "").replace('_', ' ').replace('-', ' ').strip();
        try {
            return switch (ext) {
                case "pdf" -> new Extracted(title, PdfExtractor.toMarkdown(bytes), "pdf");
                case "docx" -> new Extracted(title, DocxExtractor.toMarkdown(bytes), "docx");
                case "html", "htm" -> {
                    HtmlExtractor.Result r = HtmlExtractor.toMarkdown(new String(bytes, StandardCharsets.UTF_8));
                    yield new Extracted(r.title() == null ? title : r.title(), r.markdown(), "html");
                }
                case "csv", "tsv" -> new Extracted(title,
                        CsvExtractor.toMarkdown(new String(bytes, StandardCharsets.UTF_8), ext.equals("tsv") ? '\t' : ','), ext);
                case "md", "markdown", "txt" -> {
                    MarkdownCleaner.Cleaned c = MarkdownCleaner.clean(new String(bytes, StandardCharsets.UTF_8), title);
                    yield new Extracted(c.title(), c.body(), ext.equals("txt") ? "txt" : "md");
                }
                default -> throw new ApiException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "UNSUPPORTED_FILE",
                        "Supported files: " + String.join(", ", SUPPORTED.stream().map(s -> "." + s).toList()));
            };
        } catch (IOException e) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "UNREADABLE_FILE", "Couldn't read " + filename + ": " + e.getMessage());
        }
    }
}
