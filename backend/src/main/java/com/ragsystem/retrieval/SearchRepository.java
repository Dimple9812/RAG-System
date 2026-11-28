package com.ragsystem.retrieval;

import com.ragsystem.common.Vectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;

/** Search within one collection. */
@Repository
public class SearchRepository {

    private static final Logger log = LoggerFactory.getLogger(SearchRepository.class);
    private static final String COLS = "c.id, d.source, d.title, d.url, c.heading_path, c.content";

    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private volatile Boolean iterativeScan;

    public SearchRepository(JdbcTemplate jdbc, TransactionTemplate tx) {
        this.jdbc = jdbc;
        this.tx = tx;
    }

    private static RowMapper<RetrievedChunk> mapper() {
        return (rs, i) -> new RetrievedChunk(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4),
                rs.getString(5), rs.getString(6), rs.getDouble(7), null, null, null);
    }

    /**
     * Full-text search. plainto_tsquery ANDs every word, which almost never matches a natural question,
     * so the terms are OR-ed and ts_rank_cd (cover density) rewards chunks where they appear close together.
     */
    public List<RetrievedChunk> keyword(String collectionId, String query, int limit) {
        return jdbc.query("""
                WITH q AS (SELECT NULLIF(replace(plainto_tsquery('english', ?)::text, ' & ', ' | '), '')::tsquery AS tsq)
                SELECT %s, ts_rank_cd(c.tsv, q.tsq, 1) AS score
                FROM chunks c JOIN documents d ON d.id = c.document_id, q
                WHERE d.collection_id = ? AND q.tsq IS NOT NULL AND c.tsv @@ q.tsq
                ORDER BY score DESC, c.id
                LIMIT ?""".formatted(COLS), mapper(), query, collectionId, limit);
    }

    /**
     * Nearest neighbours by cosine distance within a collection; score = cosine similarity.
     * An HNSW index filtered afterwards can return fewer than `limit` rows when the collection is a small
     * part of the table. With pgvector >= 0.8 iterative scans keep searching the index until enough rows
     * pass the filter; on older versions the query uses an exact scan instead, so no results are lost.
     */
    public List<RetrievedChunk> vector(String collectionId, float[] embedding, int limit, int efSearch) {
        String v = Vectors.toLiteral(embedding);
        boolean iterative = iterativeScanSupported();
        String order = iterative ? "c.embedding <=> ?::vector" : "(c.embedding <=> ?::vector) + 0"; // "+ 0" keeps the planner off the index
        return tx.execute(s -> {
            // SET LOCAL lasts only for this transaction; values are ints/constants, not user input
            jdbc.execute("SET LOCAL hnsw.ef_search = " + Math.max(limit, efSearch));
            if (iterative) {
                jdbc.execute("SET LOCAL hnsw.iterative_scan = relaxed_order");
            }
            List<RetrievedChunk> rows = jdbc.query("""
                    SELECT %s, 1 - (c.embedding <=> ?::vector) AS score
                    FROM chunks c JOIN documents d ON d.id = c.document_id
                    WHERE d.collection_id = ?
                    ORDER BY %s
                    LIMIT ?""".formatted(COLS, order), mapper(), v, collectionId, v, limit);
            // relaxed_order may return rows slightly out of order: restore exact order by similarity
            return rows.stream().sorted((a, b) -> Double.compare(b.score(), a.score())).toList();
        });
    }

    boolean iterativeScanSupported() {
        Boolean b = iterativeScan;
        if (b == null) {
            String ver = jdbc.query("SELECT extversion FROM pg_extension WHERE extname = 'vector'",
                    rs -> rs.next() ? rs.getString(1) : "0");
            b = atLeast(ver, 0, 8);
            iterativeScan = b;
            log.info("pgvector {}: {}", ver, b ? "HNSW with iterative scans for filtered search" : "exact scan for filtered search");
        }
        return b;
    }

    static boolean atLeast(String version, int major, int minor) {
        String[] p = version.split("\\.");
        try {
            int ma = Integer.parseInt(p[0]);
            int mi = p.length > 1 ? Integer.parseInt(p[1]) : 0;
            return ma > major || ma == major && mi >= minor;
        } catch (NumberFormatException e) {
            return false;
        }
    }
}
