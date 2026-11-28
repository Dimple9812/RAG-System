package com.ragsystem.retrieval;

import com.ragsystem.common.Vectors;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;

@Repository
public class SearchRepository {

    private static final String COLS = "c.id, d.source, d.title, d.url, c.heading_path, c.content";

    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;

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
    public List<RetrievedChunk> keyword(String query, int limit) {
        return jdbc.query("""
                WITH q AS (SELECT NULLIF(replace(plainto_tsquery('english', ?)::text, ' & ', ' | '), '')::tsquery AS tsq)
                SELECT %s, ts_rank_cd(c.tsv, q.tsq, 1) AS score
                FROM chunks c JOIN documents d ON d.id = c.document_id, q
                WHERE q.tsq IS NOT NULL AND c.tsv @@ q.tsq
                ORDER BY score DESC, c.id
                LIMIT ?""".formatted(COLS), mapper(), query, limit);
    }

    /** Nearest neighbours by cosine distance through the HNSW index; score = cosine similarity. */
    public List<RetrievedChunk> vector(float[] embedding, int limit, int efSearch) {
        String v = Vectors.toLiteral(embedding);
        return tx.execute(s -> {
            // SET LOCAL lasts only for this transaction; it can't take a bind parameter, the value is an int
            jdbc.execute("SET LOCAL hnsw.ef_search = " + Math.max(limit, efSearch));
            return jdbc.query("""
                    SELECT %s, 1 - (c.embedding <=> ?::vector) AS score
                    FROM chunks c JOIN documents d ON d.id = c.document_id
                    ORDER BY c.embedding <=> ?::vector
                    LIMIT ?""".formatted(COLS), mapper(), v, v, limit);
        });
    }
}
