package com.ragsystem.collection;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Map;
import java.util.Optional;

@Repository
public class CollectionRepository {

    private static final String SELECT = """
            SELECT c.id, c.name, c.description, c.builtin, c.created_at,
                   (SELECT count(*) FROM documents d WHERE d.collection_id = c.id) AS documents,
                   (SELECT coalesce(sum(d.chunk_count), 0) FROM documents d WHERE d.collection_id = c.id) AS chunks
            FROM collections c""";
    private static final RowMapper<Collection> MAPPER = (rs, i) -> new Collection(rs.getString("id"), rs.getString("name"),
            rs.getString("description"), rs.getBoolean("builtin"), rs.getTimestamp("created_at").toInstant().toString(),
            rs.getLong("documents"), rs.getLong("chunks"));

    private final JdbcTemplate jdbc;

    public CollectionRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<Collection> all() {
        return jdbc.query(SELECT + " ORDER BY c.builtin DESC, c.created_at", MAPPER);
    }

    public Optional<Collection> find(String id) {
        return jdbc.query(SELECT + " WHERE c.id = ?", MAPPER, id).stream().findFirst();
    }

    public void insert(String id, String name, String description) {
        jdbc.update("INSERT INTO collections (id, name, description) VALUES (?, ?, ?)", id, name, description);
    }

    public void delete(String id) {
        jdbc.update("DELETE FROM collections WHERE id = ? AND NOT builtin", id);
    }

    public record DocumentRow(long id, String source, String title, String url, String fileType, Long sizeBytes,
                              int chunkCount, String ingestedAt) { }

    public List<DocumentRow> documents(String collectionId) {
        return jdbc.query("""
                SELECT id, source, title, url, file_type, size_bytes, chunk_count, ingested_at
                FROM documents WHERE collection_id = ? ORDER BY title""",
                (rs, i) -> new DocumentRow(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5),
                        (Long) rs.getObject(6), rs.getInt(7), rs.getTimestamp(8).toInstant().toString()), collectionId);
    }

    public Optional<Map<String, Object>> document(long id) {
        return jdbc.queryForList("SELECT id, collection_id, source FROM documents WHERE id = ?", id).stream().findFirst();
    }

    public int deleteDocument(long id) {
        return jdbc.update("DELETE FROM documents WHERE id = ?", id);
    }
}
