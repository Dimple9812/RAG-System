package com.ragsystem.eval;

import com.ragsystem.retrieval.RetrievalMode;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.ToDoubleFunction;

/** Comparison of the latest finished run of each mode, as Markdown and as data. Numbers come only from stored results. */
@Component
public class EvalReport {

    private final EvalRepository repo;

    public EvalReport(EvalRepository repo) {
        this.repo = repo;
    }

    static final List<String[]> ROWS = List.of(
            new String[] {"hit_at_1", "Hit@1", "pct"}, new String[] {"recall_at_5", "Recall@5", "pct"},
            new String[] {"recall_at_10", "Recall@10", "pct"}, new String[] {"mrr_at_10", "MRR@10", "num"},
            new String[] {"answer_correct", "Answer correct (key facts)", "pct"},
            new String[] {"false_abstain_rate", "False abstentions", "pct"},
            new String[] {"abstain_accuracy", "Abstained when unanswerable", "pct"},
            new String[] {"citation_precision", "Citation precision", "pct"},
            new String[] {"invalid_citation_rate", "Answers with invalid citations", "pct"},
            new String[] {"faithfulness_llm_judged", "Faithfulness (LLM-judged)", "pct"},
            new String[] {"latency_p50_ms", "Latency p50 (ms)", "int"}, new String[] {"latency_p95_ms", "Latency p95 (ms)", "int"},
            new String[] {"cost_usd_per_question", "Cost per question (USD)", "usd"});

    public record Comparison(String metric, String baseline, String candidate, Stats.Interval diff, int n) { }

    /** Complete runs before partial ones (budget-stopped or limited), runs with answers before retrieval-only, then newest. */
    static final java.util.Comparator<EvalRepository.Run> PREFERENCE = java.util.Comparator
            .comparing((EvalRepository.Run r) -> !(r.status().equals("SUCCEEDED") && !r.questionSet().contains("/first")))
            .thenComparing(r -> !r.answers())
            .thenComparing(r -> -r.id());

    /** Latest finished run per mode, preferring runs that generated answers. Optional filter on the question set. */
    public Map<RetrievalMode, EvalRepository.Run> latest() {
        Map<RetrievalMode, EvalRepository.Run> out = new LinkedHashMap<>();
        for (RetrievalMode m : RetrievalMode.values()) {
            repo.runs(200).stream()
                    .filter(r -> r.mode().equals(m.name()) && !r.status().equals("RUNNING") && !r.status().equals("FAILED") && r.metrics() != null)
                    .min(PREFERENCE)
                    .ifPresent(r -> out.put(m, r));
        }
        return out;
    }

    /** Paired difference candidate - baseline over questions both runs answered. */
    public List<Comparison> compare(long baselineId, long candidateId) {
        Map<String, EvalResult> a = byId(repo.results(baselineId));
        Map<String, EvalResult> b = byId(repo.results(candidateId));
        List<String> common = a.keySet().stream().filter(b::containsKey).sorted().toList();
        List<Comparison> out = new ArrayList<>();
        add(out, "recall_at_5", common, a, b, r -> r.answerable() ? r.hitAt(5) : Double.NaN);
        add(out, "mrr_at_10", common, a, b, r -> r.answerable() ? r.reciprocalRank() : Double.NaN);
        if (common.stream().allMatch(id -> a.get(id).abstained() != null && b.get(id).abstained() != null)) {
            add(out, "answer_correct", common, a, b, r -> r.answerable()
                    ? (!Boolean.TRUE.equals(r.abstained()) && Boolean.TRUE.equals(r.checkPassed()) ? 1 : 0) : Double.NaN);
        }
        return out.stream().map(c -> new Comparison(c.metric(), "run " + baselineId, "run " + candidateId, c.diff(), c.n())).toList();
    }

    private static void add(List<Comparison> out, String metric, List<String> ids, Map<String, EvalResult> a, Map<String, EvalResult> b,
                            ToDoubleFunction<EvalResult> f) {
        List<double[]> pairs = new ArrayList<>();
        for (String id : ids) {
            double x = f.applyAsDouble(a.get(id));
            double y = f.applyAsDouble(b.get(id));
            if (!Double.isNaN(x) && !Double.isNaN(y)) {
                pairs.add(new double[] {x, y});
            }
        }
        double[] xs = pairs.stream().mapToDouble(p -> p[0]).toArray();
        double[] ys = pairs.stream().mapToDouble(p -> p[1]).toArray();
        out.add(new Comparison(metric, null, null, Stats.pairedDiff(xs, ys), pairs.size()));
    }

    private static Map<String, EvalResult> byId(List<EvalResult> rows) {
        Map<String, EvalResult> m = new LinkedHashMap<>();
        rows.forEach(r -> m.put(r.questionId(), r));
        return m;
    }

    @SuppressWarnings("unchecked")
    public String markdown() {
        Map<RetrievalMode, EvalRepository.Run> runs = latest();
        StringBuilder sb = new StringBuilder("# Retrieval and answer evaluation\n\n");
        if (runs.isEmpty()) {
            return sb.append("No finished evaluation runs yet.\n").toString();
        }
        sb.append("Latest finished run per retrieval mode. 95% intervals are percentile bootstrap over questions ")
                .append("(2,000 resamples, fixed seed). Faithfulness is judged by a language model and is not ground truth.\n\n");
        sb.append("| Metric |");
        runs.forEach((m, r) -> sb.append(' ').append(m.json()).append(" (run ").append(r.id()).append(") |"));
        sb.append("\n|---|").append("---|".repeat(runs.size())).append('\n');
        for (String[] row : ROWS) {
            if (runs.values().stream().noneMatch(r -> r.metrics().containsKey(row[0]))) {
                continue;
            }
            sb.append("| ").append(row[1]).append(" |");
            for (EvalRepository.Run r : runs.values()) {
                Object v = r.metrics().get(row[0]);
                sb.append(' ').append(v == null ? "–" : format((Map<String, Object>) ((Map<String, Object>) v).get("value"), row[2])).append(" |");
            }
            sb.append('\n');
        }
        sb.append("\n| Run | Mode | Status | Questions | Answers | Judge | Chat model | Embedding model | Total cost (USD) |\n|---|---|---|---|---|---|---|---|---|\n");
        for (EvalRepository.Run r : runs.values()) {
            Map<String, Object> n = (Map<String, Object>) ((Map<String, Object>) r.metrics().get("latency_p50_ms")).get("value");
            sb.append(String.format(Locale.ROOT, "| %d | %s | %s | %s | %s | %s | %s | %s | %.4f |%n", r.id(), r.mode().toLowerCase(Locale.ROOT),
                    r.status(), n.get("n"), r.answers() ? "yes" : "no", r.judge() ? "yes" : "no", r.config().get("chatModel"),
                    r.config().get("embeddingModel"), r.costUsd()));
        }
        EvalRepository.Run base = runs.get(RetrievalMode.KEYWORD);
        if (base != null && runs.size() > 1) {
            sb.append("\n## Paired differences against keyword search\n\nPositive = better than keyword on the same questions.\n\n")
                    .append("| Mode | Metric | Difference | 95% interval | Questions |\n|---|---|---|---|---|\n");
            for (Map.Entry<RetrievalMode, EvalRepository.Run> e : runs.entrySet()) {
                if (e.getKey() == RetrievalMode.KEYWORD) {
                    continue;
                }
                for (Comparison c : compare(base.id(), e.getValue().id())) {
                    if (c.diff().value() == null) {
                        continue;
                    }
                    boolean pts = !c.metric().startsWith("mrr");
                    double f = pts ? 100 : 1;
                    String fmt = pts ? "| %s | %s | %+.1f pts | %+.1f to %+.1f | %d |%n" : "| %s | %s | %+.3f | %+.3f to %+.3f | %d |%n";
                    sb.append(String.format(Locale.ROOT, fmt, e.getKey().json(), c.metric(),
                            f * c.diff().value(), f * c.diff().low(), f * c.diff().high(), c.n()));
                }
            }
        }
        return sb.toString();
    }

    static String format(Map<String, Object> v, String kind) {
        if (!(v.get("value") instanceof Number num)) {
            return "–";
        }
        double x = num.doubleValue();
        Object lo = v.get("low");
        Object hi = v.get("high");
        boolean ci = lo instanceof Number l && hi instanceof Number h && !Double.isNaN(l.doubleValue()) && !Double.isNaN(h.doubleValue());
        if (Double.isNaN(x)) {
            return "–";
        }
        return switch (kind) {
            case "pct" -> String.format(Locale.ROOT, "%.1f%%", 100 * x)
                    + (ci ? String.format(Locale.ROOT, " (%.0f–%.0f)", 100 * ((Number) lo).doubleValue(), 100 * ((Number) hi).doubleValue()) : "")
                    + " n=" + Objects.toString(v.get("n"));
            case "num" -> String.format(Locale.ROOT, "%.3f", x)
                    + (ci ? String.format(Locale.ROOT, " (%.3f–%.3f)", ((Number) lo).doubleValue(), ((Number) hi).doubleValue()) : "");
            case "usd" -> String.format(Locale.ROOT, "%.6f", x);
            default -> String.format(Locale.ROOT, "%.0f", x);
        };
    }
}
