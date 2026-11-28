package com.ragsystem.ingest;

import com.ragsystem.ai.ModelGateway;
import com.ragsystem.common.ApiException;
import com.ragsystem.common.Hashing;
import com.ragsystem.config.RagProperties;
import com.ragsystem.ingest.IngestionRepository.IngestionStats;
import com.ragsystem.ingest.IngestionRepository.NewChunk;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Incremental indexing. A document whose cleaned text hash is unchanged is skipped; a changed one is
 * re-chunked, and any chunk whose exact embedding input already exists reuses that vector. Corpus
 * documents that disappeared from disk are deleted. Each document is written in its own transaction,
 * so a failure part-way leaves every finished document consistent and the next run resumes cheaply.
 */
@Service
public class IngestionService {

    private static final Logger log = LoggerFactory.getLogger(IngestionService.class);
    static final int EMBED_BATCH = 64;

    private final CorpusReader corpus;
    private final IngestionRepository repo;
    private final ModelGateway models;
    private final TransactionTemplate tx;
    private final Chunker chunker;
    private final ReentrantLock lock = new ReentrantLock();

    public IngestionService(CorpusReader corpus, IngestionRepository repo, ModelGateway models,
                            TransactionTemplate tx, RagProperties props) {
        this.corpus = corpus;
        this.repo = repo;
        this.models = models;
        this.tx = tx;
        RagProperties.Chunking c = props.chunking();
        this.chunker = new Chunker(c.targetChars(), c.maxChars(), c.overlapChars());
    }

    public boolean running() {
        return lock.isLocked();
    }

    /** Index the bundled corpus. */
    public IngestionStats ingestCorpus(String trigger) {
        return locked(trigger, stats -> {
            List<SourceDocument> docs = corpus.read();
            Map<String, IngestionRepository.DocRow> existing = repo.documentsWithPrefix(CorpusReader.PREFIX);
            for (SourceDocument d : docs) {
                indexOne(d, existing.remove(d.source()), stats);
            }
            stats.docsDeleted = repo.deleteDocuments(existing.values().stream().map(IngestionRepository.DocRow::id).toList());
        });
    }

    /** Upload limits: they keep one large file from filling the shared free-tier database. */
    static final int MAX_CHUNKS_PER_DOCUMENT = 3_000;
    static final int MAX_CHUNKS_PER_COLLECTION = 15_000;

    /** Index (or re-index) one uploaded document. */
    public IngestionStats ingestOne(SourceDocument doc) {
        int chunks = chunker.split(doc.title(), doc.markdown()).size();
        if (chunks > MAX_CHUNKS_PER_DOCUMENT) {
            throw new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "DOCUMENT_TOO_LARGE",
                    "This document makes " + chunks + " passages; the limit is " + MAX_CHUNKS_PER_DOCUMENT + ". Split it into smaller files.");
        }
        IngestionRepository.DocRow existing = repo.document(doc.source()).orElse(null);
        long already = repo.collectionChunks(doc.collectionId());
        if (already + chunks > MAX_CHUNKS_PER_COLLECTION) {
            throw new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "COLLECTION_FULL",
                    "The collection would exceed " + MAX_CHUNKS_PER_COLLECTION + " passages. Delete documents or use another collection.");
        }
        return locked("UPLOAD", stats -> indexOne(doc, existing, stats));
    }

    private IngestionStats locked(String trigger, java.util.function.Consumer<IngestionStats> work) {
        if (!lock.tryLock()) {
            throw new ApiException(HttpStatus.CONFLICT, "INGESTION_RUNNING", "An ingestion run is already in progress");
        }
        IngestionStats stats = new IngestionStats();
        long runId = repo.startRun(trigger);
        try {
            work.accept(stats);
            repo.finishRun(runId, stats, null);
            log.info("Ingestion {} done: seen={} added={} updated={} unchanged={} deleted={} embedded={} reused={} cost=${}",
                    runId, stats.docsSeen, stats.docsAdded, stats.docsUpdated, stats.docsUnchanged, stats.docsDeleted,
                    stats.chunksEmbedded, stats.chunksReused, stats.costUsd);
            return stats;
        } catch (RuntimeException e) {
            repo.finishRun(runId, stats, e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
            throw e;
        } finally {
            lock.unlock();
        }
    }

    private void indexOne(SourceDocument d, IngestionRepository.DocRow existing, IngestionStats stats) {
        stats.docsSeen++;
        String hash = Hashing.sha256(d.title() + "\n" + d.markdown());
        if (existing != null && existing.contentHash().equals(hash)) {
            stats.docsUnchanged++;
            return;
        }
        List<Chunker.Chunk> chunks = chunker.split(d.title(), d.markdown());
        List<String> inputs = chunks.stream().map(c -> embeddingInput(d.title(), c)).toList();
        List<String> hashes = inputs.stream().map(Hashing::sha256).toList();

        Map<String, String> reused = repo.embeddingsByHash(hashes);
        Map<String, String> vectors = new HashMap<>(reused);
        List<Integer> missing = new ArrayList<>();
        for (int i = 0; i < chunks.size(); i++) {
            if (!vectors.containsKey(hashes.get(i))) {
                missing.add(i);
            }
        }
        for (int from = 0; from < missing.size(); from += EMBED_BATCH) {
            List<Integer> batch = missing.subList(from, Math.min(missing.size(), from + EMBED_BATCH));
            ModelGateway.Embeddings e = models.embed(batch.stream().map(inputs::get).toList());
            for (int k = 0; k < batch.size(); k++) {
                vectors.put(hashes.get(batch.get(k)), com.ragsystem.common.Vectors.toLiteral(e.vectors().get(k)));
            }
            stats.embeddingTokens += e.tokens();
            stats.costUsd = stats.costUsd.add(e.costUsd());
        }
        stats.chunksEmbedded += (int) missing.stream().map(hashes::get).distinct().count();
        stats.chunksReused += chunks.size() - missing.size();

        List<NewChunk> rows = new ArrayList<>(chunks.size());
        for (int i = 0; i < chunks.size(); i++) {
            Chunker.Chunk c = chunks.get(i);
            rows.add(new NewChunk(c.ordinal(), c.headingPath(), c.content(), hashes.get(i), vectors.get(hashes.get(i))));
        }
        tx.executeWithoutResult(s -> {
            long id = repo.upsertDocument(d, hash, rows.size());
            repo.replaceChunks(id, rows);
        });
        if (existing == null) {
            stats.docsAdded++;
        } else {
            stats.docsUpdated++;
        }
    }

    /** What gets embedded: the heading path gives a chunk the context its body text often lacks. */
    static String embeddingInput(String title, Chunker.Chunk c) {
        return "Title: " + title + "\nSection: " + c.headingPath() + "\n\n" + c.content();
    }
}
