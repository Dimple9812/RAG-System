package com.ragsystem.eval;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class StatsAndMetricsTest {

    @Test
    void bootstrapIntervalContainsMeanAndIsDeterministic() {
        double[] xs = {1, 0, 1, 1, 0, 1, 1, 1, 0, 1};
        Stats.Interval a = Stats.mean(xs);
        Stats.Interval b = Stats.mean(xs);
        assertThat(a.value()).isCloseTo(0.7, within(1e-12));
        assertThat(a.low()).isLessThan(0.7);
        assertThat(a.high()).isGreaterThan(0.7);
        assertThat(a).isEqualTo(b);
    }

    @Test
    void emptyAndConstantSamples() {
        assertThat(Stats.mean(new double[0]).value()).isNull();
        Stats.Interval c = Stats.mean(new double[] {1, 1, 1});
        assertThat(c.low()).isEqualTo(1.0);
        assertThat(c.high()).isEqualTo(1.0);
    }

    @Test
    void pairedDifferenceAndPercentile() {
        Stats.Interval d = Stats.pairedDiff(new double[] {0, 0, 1, 1}, new double[] {1, 1, 1, 1});
        assertThat(d.value()).isCloseTo(0.5, within(1e-12));
        assertThat(Stats.percentile(new double[] {5, 1, 3, 2, 4}, 50)).isEqualTo(3);
        assertThat(Stats.percentile(new double[] {5, 1, 3, 2, 4}, 95)).isEqualTo(5);
    }

    @Test
    void metricsFromResults() {
        EvalResult hitFirst = row("a", true, 1, false, true, 1.0);
        EvalResult hitThird = row("b", true, 3, false, false, 0.5);
        EvalResult miss = row("c", true, null, true, false, null);
        EvalResult unans = row("u", false, null, true, null, null);
        var m = Metrics.compute(List.of(hitFirst, hitThird, miss, unans));
        assertThat(m.get("hit_at_1").value().value()).isCloseTo(1 / 3.0, within(1e-9));
        assertThat(m.get("recall_at_5").value().value()).isCloseTo(2 / 3.0, within(1e-9));
        assertThat(m.get("mrr_at_10").value().value()).isCloseTo((1 + 1 / 3.0) / 3, within(1e-9));
        assertThat(m.get("answer_correct").value().value()).isCloseTo(1 / 3.0, within(1e-9));
        assertThat(m.get("false_abstain_rate").value().value()).isCloseTo(1 / 3.0, within(1e-9));
        assertThat(m.get("abstain_accuracy").value().value()).isEqualTo(1.0);
        assertThat(m.get("citation_precision").value().value()).isCloseTo(0.75, within(1e-9));
        assertThat(m.get("cost_usd_total").value().value()).isCloseTo(0.04, within(1e-9));
        assertThat(m).doesNotContainKey("faithfulness_llm_judged");
    }

    private static EvalResult row(String id, boolean answerable, Integer rank, boolean abstained, Boolean passed, Double precision) {
        EvalResult.Cited cited = abstained ? null : new EvalResult.Cited(List.of(1), List.of(), 1);
        return new EvalResult(id, answerable, List.of(), rank, "x", abstained, passed, "", cited, precision, null, null,
                new BigDecimal("0.01"), 100);
    }
}
