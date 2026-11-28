package com.ragsystem.eval;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Repository
public class EvalRepository {

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    public EvalRepository(JdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    public record Run(long id, String createdAt, String finishedAt, String status, String mode, boolean answers, boolean judge,
                      String questionSet, Map<String, Object> config, Map<String, Object> metrics, BigDecimal costUsd, String error) { }

    public long create(String mode, boolean answers, boolean judge, String questionSet, Map<String, Object> config) {
        return jdbc.queryForObject("""
                INSERT INTO eval_runs (status, mode, answers, judge, question_set, config)
                VALUES ('RUNNING', ?, ?, ?, ?, ?::jsonb) RETURNING id""", Long.class, mode, answers, judge, questionSet, write(config));
    }

    public void insert(long runId, EvalResult r) {
        jdbc.update("""
                INSERT INTO eval_results (run_id, question_id, answerable, retrieved, first_gold_rank, answer, abstained, check_passed,
                    check_detail, cited, citation_precision, faithfulness, judge_notes, cost_usd, latency_ms)
                VALUES (?, ?, ?, ?::jsonb, ?, ?, ?, ?, ?, ?::jsonb, ?, ?, ?, ?, ?)""",
                runId, r.questionId(), r.answerable(), write(r.retrieved()), r.firstGoldRank(), r.answer(), r.abstained(),
                r.checkPassed(), r.checkDetail(), r.cited() == null ? null : write(r.cited()), r.citationPrecision(),
                r.faithfulness(), r.judgeNotes(), r.costUsd(), r.latencyMs());
    }

    public void finish(long runId, String status, Map<String, ?> metrics, BigDecimal cost, String error) {
        jdbc.update("UPDATE eval_runs SET status = ?, finished_at = now(), metrics = ?::jsonb, cost_usd = ?, error = ? WHERE id = ?",
                status, metrics == null ? null : write(metrics), cost, error, runId);
    }

    /** Runs left RUNNING by a restart can never finish. */
    public int failStale() {
        return jdbc.update("UPDATE eval_runs SET status = 'FAILED', finished_at = now(), error = 'interrupted by a restart' WHERE status = 'RUNNING'");
    }

    public List<Run> runs(int limit) {
        return jdbc.query("SELECT * FROM eval_runs ORDER BY id DESC LIMIT ?", (rs, i) -> run(rs), limit);
    }

    public Optional<Run> run(long id) {
        return jdbc.query("SELECT * FROM eval_runs WHERE id = ?", (rs, i) -> run(rs), id).stream().findFirst();
    }

    public List<EvalResult> results(long runId) {
        return jdbc.query("SELECT * FROM eval_results WHERE run_id = ? ORDER BY question_id", (rs, i) -> new EvalResult(
                rs.getString("question_id"), rs.getBoolean("answerable"),
                read(rs.getString("retrieved"), new TypeReference<List<EvalResult.Hit>>() { }),
                (Integer) rs.getObject("first_gold_rank"), rs.getString("answer"), (Boolean) rs.getObject("abstained"),
                (Boolean) rs.getObject("check_passed"), rs.getString("check_detail"),
                rs.getString("cited") == null ? null : read(rs.getString("cited"), new TypeReference<EvalResult.Cited>() { }),
                (Double) rs.getObject("citation_precision"), (Double) rs.getObject("faithfulness"), rs.getString("judge_notes"),
                rs.getBigDecimal("cost_usd"), rs.getInt("latency_ms")), runId);
    }

    private Run run(ResultSet rs) throws SQLException {
        return new Run(rs.getLong("id"), str(rs, "created_at"), str(rs, "finished_at"), rs.getString("status"), rs.getString("mode"),
                rs.getBoolean("answers"), rs.getBoolean("judge"), rs.getString("question_set"),
                read(rs.getString("config"), new TypeReference<Map<String, Object>>() { }),
                rs.getString("metrics") == null ? null : read(rs.getString("metrics"), new TypeReference<Map<String, Object>>() { }),
                rs.getBigDecimal("cost_usd"), rs.getString("error"));
    }

    private static String str(ResultSet rs, String col) throws SQLException {
        java.sql.Timestamp t = rs.getTimestamp(col);
        return t == null ? null : t.toInstant().toString();
    }

    private String write(Object o) {
        try {
            return json.writeValueAsString(o);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private <T> T read(String s, TypeReference<T> t) {
        try {
            return json.readValue(s, t);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
