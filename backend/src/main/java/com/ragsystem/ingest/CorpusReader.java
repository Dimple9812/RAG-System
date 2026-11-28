package com.ragsystem.ingest;

import com.ragsystem.config.RagProperties;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/** Reads the bundled Kubernetes docs: every .md file becomes one source document. */
@Component
public class CorpusReader {

    public static final String PREFIX = "k8s:";

    private final Path root;
    private final String baseUrl;

    public CorpusReader(RagProperties props) {
        this.root = Path.of(props.corpusDir()).toAbsolutePath().normalize();
        this.baseUrl = props.corpusBaseUrl().endsWith("/") ? props.corpusBaseUrl() : props.corpusBaseUrl() + "/";
    }

    public Path root() {
        return root;
    }

    public List<SourceDocument> read() {
        if (!Files.isDirectory(root)) {
            throw new IllegalStateException("Corpus directory not found: " + root);
        }
        List<SourceDocument> out = new ArrayList<>();
        try (Stream<Path> files = Files.walk(root)) {
            for (Path f : files.filter(p -> p.toString().endsWith(".md")).sorted().toList()) {
                String rel = root.relativize(f).toString().replace('\\', '/');
                String raw = Files.readString(f, StandardCharsets.UTF_8);
                MarkdownCleaner.Cleaned c = MarkdownCleaner.clean(raw, titleFromPath(rel));
                if (!c.body().isBlank()) {
                    out.add(new SourceDocument(com.ragsystem.collection.CollectionService.KUBERNETES, PREFIX + rel, c.title(), url(rel),
                            c.body(), "md", Files.size(f)));
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return out;
    }

    /** concepts/workloads/pods/pod-lifecycle.md -> https://kubernetes.io/docs/concepts/workloads/pods/pod-lifecycle/ */
    String url(String rel) {
        String p = rel.substring(0, rel.length() - 3);
        if (p.endsWith("_index")) {
            p = p.substring(0, p.length() - "_index".length());
        } else {
            p = p + "/";
        }
        return baseUrl + p;
    }

    private static String titleFromPath(String rel) {
        String name = Path.of(rel).getFileName().toString().replace(".md", "");
        return name.replace('-', ' ');
    }
}
