package com.ragsystem.eval;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Every reported number, computed only from stored per-question results (so a report can always be
 * recomputed from the database). Each metric says which questions it averages over.
 */
public final class Metrics {

    private Metrics() {
    }

    public record Metric(String name, String over, Stats.Interval value) { }

    public static Map<String, Metric> compute(List<EvalResult> rows) {
        List<EvalResult> ans = rows.stream().filter(EvalResult::answerable).toList();
        List<EvalResult> unans = rows.stream().filter(r -> !r.answerable()).toList();
        Map<String, Metric> m = new LinkedHashMap<>();
        put(m, "hit_at_1", "answerable", Stats.values(ans, r -> r.hitAt(1)));
        put(m, "recall_at_5", "answerable", Stats.values(ans, r -> r.hitAt(5)));
        put(m, "recall_at_10", "answerable", Stats.values(ans, r -> r.hitAt(10)));
        put(m, "mrr_at_10", "answerable", Stats.values(ans, EvalResult::reciprocalRank));

        if (rows.stream().anyMatch(r -> r.abstained() != null)) {
            put(m, "answer_correct", "answerable", Stats.values(ans,
                    r -> !Boolean.TRUE.equals(r.abstained()) && Boolean.TRUE.equals(r.checkPassed()) ? 1 : 0));
            put(m, "false_abstain_rate", "answerable", Stats.values(ans, r -> Boolean.TRUE.equals(r.abstained()) ? 1 : 0));
            put(m, "abstain_accuracy", "unanswerable", Stats.values(unans, r -> Boolean.TRUE.equals(r.abstained()) ? 1 : 0));
            List<EvalResult> answered = ans.stream().filter(r -> Boolean.FALSE.equals(r.abstained())).toList();
            put(m, "cited_any", "answered", Stats.values(answered, r -> r.cited() != null && !r.cited().valid().isEmpty() ? 1 : 0));
            put(m, "citation_precision", "answered with citations", Stats.values(answered,
                    r -> r.citationPrecision() == null ? Double.NaN : r.citationPrecision()));
            put(m, "invalid_citation_rate", "answered", Stats.values(answered,
                    r -> r.cited() != null && !r.cited().invalid().isEmpty() ? 1 : 0));
        }
        if (rows.stream().anyMatch(r -> r.faithfulness() != null)) {
            put(m, "faithfulness_llm_judged", "answered, judged", Stats.values(rows,
                    r -> r.faithfulness() == null ? Double.NaN : r.faithfulness()));
        }
        double[] lat = rows.stream().mapToDouble(EvalResult::latencyMs).toArray();
        m.put("latency_p50_ms", new Metric("latency_p50_ms", "all", point(Stats.percentile(lat, 50), lat.length)));
        m.put("latency_p95_ms", new Metric("latency_p95_ms", "all", point(Stats.percentile(lat, 95), lat.length)));
        double cost = rows.stream().mapToDouble(r -> r.costUsd().doubleValue()).sum();
        m.put("cost_usd_total", new Metric("cost_usd_total", "all", point(cost, rows.size())));
        m.put("cost_usd_per_question", new Metric("cost_usd_per_question", "all", point(rows.isEmpty() ? 0 : cost / rows.size(), rows.size())));
        return m;
    }

    private static void put(Map<String, Metric> m, String name, String over, double[] xs) {
        m.put(name, new Metric(name, over, Stats.mean(xs)));
    }

    private static Stats.Interval point(double v, int n) {
        return new Stats.Interval(v, Double.NaN, Double.NaN, n);
    }
}
