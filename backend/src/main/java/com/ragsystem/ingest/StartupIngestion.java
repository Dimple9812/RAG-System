package com.ragsystem.ingest;

import com.ragsystem.config.RagProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** With rag.ingest-on-startup, indexes the corpus in the background once if the index is empty. */
@Component
public class StartupIngestion {

    private static final Logger log = LoggerFactory.getLogger(StartupIngestion.class);

    private final RagProperties props;
    private final IngestionRepository repo;
    private final IngestionService ingestion;

    public StartupIngestion(RagProperties props, IngestionRepository repo, IngestionService ingestion) {
        this.props = props;
        this.repo = repo;
        this.ingestion = ingestion;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onReady() {
        if (!props.ingestOnStartup()) {
            return;
        }
        if (repo.countDocuments() > 0) {
            log.info("Index has {} documents; skipping startup ingestion", repo.countDocuments());
            return;
        }
        Thread.ofVirtual().name("startup-ingest").start(() -> {
            try {
                ingestion.ingestCorpus("STARTUP");
            } catch (RuntimeException e) {
                log.error("Startup ingestion failed: {}", e.getMessage());
            }
        });
    }
}
