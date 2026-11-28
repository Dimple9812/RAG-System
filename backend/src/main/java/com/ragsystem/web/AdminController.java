package com.ragsystem.web;

import com.ragsystem.collection.Collection;
import com.ragsystem.collection.CollectionRepository;
import com.ragsystem.collection.CollectionService;
import com.ragsystem.common.ApiException;
import com.ragsystem.ingest.DocumentExtractor;
import com.ragsystem.ingest.IngestionRepository;
import com.ragsystem.ingest.IngestionService;
import com.ragsystem.ingest.SourceDocument;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Everything that changes what is indexed. Needs the admin token. */
@RestController
@RequestMapping("/api/v1/admin")
public class AdminController {

    static final int MAX_FILES_PER_UPLOAD = 20;

    private final AdminAuth auth;
    private final IngestionService ingestion;
    private final IngestionRepository repo;
    private final CollectionService collections;
    private final CollectionRepository collectionRepo;

    public AdminController(AdminAuth auth, IngestionService ingestion, IngestionRepository repo, CollectionService collections,
                           CollectionRepository collectionRepo) {
        this.auth = auth;
        this.ingestion = ingestion;
        this.repo = repo;
        this.collections = collections;
        this.collectionRepo = collectionRepo;
    }

    /** Re-index the bundled Kubernetes corpus in the background (incremental: unchanged files cost nothing). */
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

    public record NewCollection(String name, String description) { }

    @PostMapping("/collections")
    public ResponseEntity<Collection> createCollection(@RequestBody NewCollection body, HttpServletRequest req) {
        auth.require(req);
        return ResponseEntity.status(HttpStatus.CREATED).body(collections.create(body.name(), body.description()));
    }

    @DeleteMapping("/collections/{id}")
    public ResponseEntity<Void> deleteCollection(@PathVariable String id, HttpServletRequest req) {
        auth.require(req);
        collections.delete(id);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/documents/{id}")
    public ResponseEntity<Void> deleteDocument(@PathVariable long id, HttpServletRequest req) {
        auth.require(req);
        Map<String, Object> d = collectionRepo.document(id)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "DOCUMENT_NOT_FOUND", "No document " + id));
        if (String.valueOf(d.get("source")).startsWith("k8s:")) {
            throw new ApiException(HttpStatus.CONFLICT, "BUILTIN_DOCUMENT", "Bundled Kubernetes pages are managed by re-indexing");
        }
        collectionRepo.deleteDocument(id);
        return ResponseEntity.noContent().build();
    }

    /**
     * Add files to a collection. Each file is indexed on its own: one bad file doesn't stop the rest, and
     * re-uploading a file with the same name replaces it (unchanged content costs nothing).
     */
    @PostMapping(value = "/documents", consumes = "multipart/form-data")
    public Map<String, Object> upload(@RequestParam("file") List<MultipartFile> files,
                                      @RequestParam(value = "collection", required = false) String collectionId,
                                      HttpServletRequest req) {
        auth.require(req);
        Collection c = collections.require(collectionId);
        if (files.isEmpty() || files.size() > MAX_FILES_PER_UPLOAD) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "BAD_FILE_COUNT", "Upload 1 to " + MAX_FILES_PER_UPLOAD + " files at a time");
        }
        List<Map<String, Object>> results = new ArrayList<>();
        for (MultipartFile f : files) {
            results.add(one(c, f));
        }
        return Map.of("collection", c.id(), "files", results);
    }

    private Map<String, Object> one(Collection c, MultipartFile f) {
        String name = f.getOriginalFilename() == null ? "upload" : f.getOriginalFilename()
                .replaceAll(".*[/\\\\]", "").replaceAll("[^A-Za-z0-9._ -]", "_").strip();
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("file", name);
        try {
            DocumentExtractor.Extracted e = DocumentExtractor.extract(name, f.getBytes());
            if (e.markdown().isBlank()) {
                throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "NO_TEXT",
                        "No text could be extracted (a scanned PDF needs OCR first)");
            }
            String source = "upload:" + c.id() + "/" + name;
            IngestionRepository.IngestionStats s = ingestion.ingestOne(
                    new SourceDocument(c.id(), source, e.title(), null, e.markdown(), e.fileType(), f.getSize()));
            r.put("status", s.docsAdded > 0 ? "added" : s.docsUpdated > 0 ? "updated" : "unchanged");
            r.put("chunksEmbedded", s.chunksEmbedded);
            r.put("chunksReused", s.chunksReused);
            r.put("costUsd", s.costUsd);
        } catch (ApiException ex) {
            r.put("status", "failed");
            r.put("code", ex.code());
            r.put("error", ex.getMessage());
        } catch (IOException ex) {
            r.put("status", "failed");
            r.put("code", "UNREADABLE_FILE");
            r.put("error", "Couldn't read the upload");
        }
        return r;
    }
}
