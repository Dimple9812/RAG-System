package com.ragsystem.web;

import com.ragsystem.common.ApiException;
import com.ragsystem.ingest.IngestionRepository;
import com.ragsystem.ingest.IngestionService;
import com.ragsystem.ingest.MarkdownCleaner;
import com.ragsystem.ingest.PdfExtractor;
import com.ragsystem.ingest.SourceDocument;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/admin")
public class AdminController {

    private final AdminAuth auth;
    private final IngestionService ingestion;
    private final IngestionRepository repo;

    public AdminController(AdminAuth auth, IngestionService ingestion, IngestionRepository repo) {
        this.auth = auth;
        this.ingestion = ingestion;
        this.repo = repo;
    }

    /** Re-index the bundled corpus in the background (incremental: unchanged files cost nothing). */
    @PostMapping("/ingest")
    public ResponseEntity<Map<String, Object>> ingest(HttpServletRequest req) {
        auth.require(req);
        if (ingestion.running()) {
            throw new ApiException(HttpStatus.CONFLICT, "INGESTION_RUNNING", "An ingestion run is already in progress");
        }
        Thread.ofVirtual().name("admin-ingest").start(() -> {
            try {
                ingestion.ingestCorpus("ADMIN");
            } catch (RuntimeException ignored) {
                // recorded in ingestion_runs
            }
        });
        return ResponseEntity.accepted().body(Map.of("status", "started"));
    }

    @GetMapping("/ingestion-runs")
    public List<Map<String, Object>> runs(HttpServletRequest req) {
        auth.require(req);
        return repo.recentRuns(20);
    }

    /** Add one Markdown, text or PDF file to the index (replaces an earlier upload with the same name). */
    @PostMapping(value = "/documents", consumes = "multipart/form-data")
    public Map<String, Object> upload(@RequestParam("file") MultipartFile file, HttpServletRequest req) throws IOException {
        auth.require(req);
        String name = file.getOriginalFilename() == null ? "upload" : file.getOriginalFilename().replaceAll("[^A-Za-z0-9._-]", "_");
        String lower = name.toLowerCase(Locale.ROOT);
        String title = name.replaceFirst("\\.[^.]+$", "");
        String markdown;
        if (lower.endsWith(".pdf")) {
            markdown = PdfExtractor.toMarkdown(file.getBytes());
        } else if (lower.endsWith(".md") || lower.endsWith(".markdown") || lower.endsWith(".txt")) {
            MarkdownCleaner.Cleaned c = MarkdownCleaner.clean(new String(file.getBytes(), StandardCharsets.UTF_8), title);
            markdown = c.body();
            title = c.title();
        } else {
            throw new ApiException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "UNSUPPORTED_FILE", "Upload a .md, .txt or .pdf file");
        }
        if (markdown.isBlank()) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "NO_TEXT", "No text could be extracted from the file");
        }
        IngestionRepository.IngestionStats s = ingestion.ingestOne(new SourceDocument("upload:" + name, title, null, markdown));
        return Map.of("source", "upload:" + name, "added", s.docsAdded, "updated", s.docsUpdated, "unchanged", s.docsUnchanged,
                "chunksEmbedded", s.chunksEmbedded, "costUsd", s.costUsd);
    }
}
