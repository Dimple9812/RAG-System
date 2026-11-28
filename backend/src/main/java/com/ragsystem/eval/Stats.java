package com.ragsystem.eval;

import java.util.Arrays;
import java.util.List;
import java.util.SplittableRandom;
import java.util.function.ToDoubleFunction;

/** Means with percentile-bootstrap 95% intervals. Fixed seed, so a report recomputes identically. */
public final class Stats {

    static final int RESAMPLES = 2000;
    static final long SEED = 20261128L;

    private Stats() {
    }

    /** null (not NaN) when there is nothing to average or no interval, so it serialises as JSON null. */
    public record Interval(Double value, Double low, Double high, int n) {
        public Interval(double value, double low, double high, int n) {
            this(nanToNull(value), nanToNull(low), nanToNull(high), n);
        }

        private static Double nanToNull(double d) {
            return Double.isNaN(d) ? null : d;
        }
    }

    public static Interval mean(double[] xs) {
        if (xs.length == 0) {
            return new Interval(Double.NaN, Double.NaN, Double.NaN, 0);
        }
        SplittableRandom rnd = new SplittableRandom(SEED);
        double[] means = new double[RESAMPLES];
        for (int b = 0; b < RESAMPLES; b++) {
            double s = 0;
            for (int i = 0; i < xs.length; i++) {
                s += xs[rnd.nextInt(xs.length)];
            }
            means[b] = s / xs.length;
        }
        Arrays.sort(means);
        return new Interval(Arrays.stream(xs).average().orElse(Double.NaN), means[(int) (RESAMPLES * 0.025)],
                means[(int) (RESAMPLES * 0.975) - 1], xs.length);
    }

    /** Paired difference (b - a) over the same questions, resampling questions. */
    public static Interval pairedDiff(double[] a, double[] b) {
        if (a.length != b.length) {
            throw new IllegalArgumentException("paired samples differ in length");
        }
        double[] d = new double[a.length];
        for (int i = 0; i < a.length; i++) {
            d[i] = b[i] - a[i];
        }
        return mean(d);
    }

    public static <T> double[] values(List<T> rows, ToDoubleFunction<T> f) {
        return rows.stream().mapToDouble(f).filter(v -> !Double.isNaN(v)).toArray();
    }

    public static double percentile(double[] xs, double p) {
        if (xs.length == 0) {
            return Double.NaN;
        }
        double[] s = xs.clone();
        Arrays.sort(s);
        int idx = (int) Math.ceil(p / 100.0 * s.length) - 1;
        return s[Math.max(0, Math.min(s.length - 1, idx))];
    }
}
