package com.ragsystem.ingest;

import com.ragsystem.common.Vectors;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Repository
public class IngestionRepository {

    private final JdbcTemplate jdbc;

    public IngestionRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record DocRow(long id, String source, String contentHash) { }

    public Map<String, DocRow> documentsWithPrefix(String prefix) {
        Map<String, DocRow> out = new HashMap<>();
        jdbc.query("SELECT id, source, content_hash FROM documents WHERE source LIKE ?",
                rs -> {
                    out.put(rs.getString(2), new DocRow(rs.getLong(1), rs.getString(2), rs.getString(3)));
                }, prefix.replace("%", "\\%") + "%");
        return out;
    }

    public Optional<DocRow> document(String source) {
        return jdbc.query("SELECT id, source, content_hash FROM documents WHERE source = ?",
                (rs, i) -> new DocRow(rs.getLong(1), rs.getString(2), rs.getString(3)), source).stream().findFirst();
    }

    /** Embeddings already stored for these exact texts (any document), so re-chunked text that didn't change is not paid for twice. */
    public Map<String, String> embeddingsByHash(List<String> hashes) {
        Map<String, String> out = new HashMap<>();
        if (hashes.isEmpty()) {
            return out;
        }
        jdbc.query("SELECT DISTINCT ON (embed_hash) embed_hash, embedding::text FROM chunks WHERE embed_hash = ANY (?)",
                rs -> {
                    out.put(rs.getString(1), rs.getString(2));
                }, (Object) hashes.toArray(String[]::new));
        return out;
    }

    public long upsertDocument(SourceDocument d, String hash, int chunkCount) {
        return jdbc.queryForObject("""
                INSERT INTO documents (collection_id, source, title, url, content_hash, chunk_count, file_type, size_bytes, ingested_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, now())
                ON CONFLICT (source) DO UPDATE SET title = EXCLUDED.title, url = EXCLUDED.url, content_hash = EXCLUDED.content_hash,
                    chunk_count = EXCLUDED.chunk_count, file_type = EXCLUDED.file_type, size_bytes = EXCLUDED.size_bytes, ingested_at = now()
                RETURNING id""", Long.class, d.collectionId(), d.source(), d.title(), d.url(), hash, chunkCount, d.fileType(), d.sizeBytes());
    }

    public record NewChunk(int ordinal, String headingPath, String content, String embedHash, String vectorLiteral) {
        public static NewChunk of(int ordinal, String headingPath, String content, String embedHash, float[] v) {
            return new NewChunk(ordinal, headingPath, content, embedHash, Vectors.toLiteral(v));
        }
    }

    public void replaceChunks(long documentId, List<NewChunk> chunks) {
        jdbc.update("DELETE FROM chunks WHERE document_id = ?", documentId);
        jdbc.batchUpdate("INSERT INTO chunks (document_id, ordinal, heading_path, content, embed_hash, embedding) VALUES (?, ?, ?, ?, ?, ?::vector)",
                chunks, 200, (ps, c) -> {
                    ps.setLong(1, documentId);
                    ps.setInt(2, c.ordinal());
                    ps.setString(3, c.headingPath());
                    ps.setString(4, c.content());
                    ps.setString(5, c.embedHash());
                    ps.setString(6, c.vectorLiteral());
                });
    }

    public int deleteDocuments(List<Long> ids) {
        if (ids.isEmpty()) {
            return 0;
        }
        return jdbc.update("DELETE FROM documents WHERE id = ANY (?)", (Object) ids.toArray(Long[]::new));
    }

    public long collectionChunks(String collectionId) {
        return jdbc.queryForObject("SELECT coalesce(sum(chunk_count), 0) FROM documents WHERE collection_id = ?", Long.class, collectionId);
    }

    public long countChunks() {
        return jdbc.queryForObject("SELECT count(*) FROM chunks", Long.class);
    }

    public long countDocuments() {
        return jdbc.queryForObject("SELECT count(*) FROM documents", Long.class);
    }

    // --- ingestion runs ---

    public long startRun(String trigger) {
        return jdbc.queryForObject("INSERT INTO ingestion_runs (status, trigger) VALUES ('RUNNING', ?) RETURNING id", Long.class, trigger);
    }

    public boolean anyRunning() {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM ingestion_runs WHERE status = 'RUNNING' AND started_at > now() - interval '2 hours')", Boolean.class));
    }

    public void finishRun(long id, IngestionStats s, String error) {
        jdbc.update("""
                UPDATE ingestion_runs SET finished_at = now(), status = ?, docs_seen = ?, docs_added = ?, docs_updated = ?,
                    docs_unchanged = ?, docs_deleted = ?, chunks_embedded = ?, chunks_reused = ?, embedding_tokens = ?, cost_usd = ?, error = ?
                WHERE id = ?""",
                error == null ? "SUCCEEDED" : "FAILED", s.docsSeen, s.docsAdded, s.docsUpdated, s.docsUnchanged, s.docsDeleted,
                s.chunksEmbedded, s.chunksReused, s.embeddingTokens, s.costUsd, error, id);
    }

    public List<Map<String, Object>> recentRuns(int limit) {
        return jdbc.queryForList("SELECT * FROM ingestion_runs ORDER BY id DESC LIMIT ?", limit);
    }

    /** Mutable counters for one run. */
    public static final class IngestionStats {
        public int docsSeen;
        public int docsAdded;
        public int docsUpdated;
        public int docsUnchanged;
        public int docsDeleted;
        public int chunksEmbedded;
        public int chunksReused;
        public long embeddingTokens;
        public BigDecimal costUsd = BigDecimal.ZERO;
    }
}
