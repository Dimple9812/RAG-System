package com.ragsystem.ingest;

import com.ragsystem.TestProps;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class CorpusReaderTest {

    @Test
    void mapsPathsToDocsUrls(@TempDir Path dir) throws Exception {
        Files.createDirectories(dir.resolve("concepts/pods"));
        Files.writeString(dir.resolve("concepts/pods/pod-lifecycle.md"), "---\ntitle: Pod Lifecycle\n---\nBody.");
        Files.writeString(dir.resolve("concepts/pods/_index.md"), "---\ntitle: Pods\n---\nIndex body.");
        Files.writeString(dir.resolve("concepts/empty.md"), "---\ntitle: Empty\n---\n<!-- nothing -->");
        CorpusReader r = new CorpusReader(TestProps.withCorpus(dir.toString()));
        assertThat(r.read()).extracting(SourceDocument::source, SourceDocument::url).containsExactly(
                org.assertj.core.groups.Tuple.tuple("k8s:concepts/pods/_index.md", "https://kubernetes.io/docs/concepts/pods/"),
                org.assertj.core.groups.Tuple.tuple("k8s:concepts/pods/pod-lifecycle.md", "https://kubernetes.io/docs/concepts/pods/pod-lifecycle/"));
    }
}
