package com.ragsystem.answer;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ragsystem.retrieval.RetrievalMode;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Map;

@Repository
public class QuestionLog {

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    public QuestionLog(JdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    public void record(String collectionId, String question, RetrievalMode mode, AnswerService.Answer a, String clientHash) {
        List<Map<String, Object>> retrieved = a.context().stream()
                .map(c -> Map.<String, Object>of("chunkId", c.chunkId(), "source", c.source(), "score", c.score())).toList();
        jdbc.update("""
                INSERT INTO questions (collection_id, question, mode, abstained, answer, citations, retrieved, cost_usd, latency_ms, client_hash)
                VALUES (?, ?, ?, ?, ?, ?::jsonb, ?::jsonb, ?, ?, ?)""",
                collectionId, question, mode.name(), a.abstained(), a.answer(), write(a.citations()), write(retrieved), a.costUsd(),
                a.stageMs().getOrDefault("total", 0L).intValue(), clientHash);
    }

    private String write(Object o) {
        try {
            return json.writeValueAsString(o);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }
}
