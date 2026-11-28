package com.ragsystem;

import com.ragsystem.config.RagProperties;

import java.math.BigDecimal;

public final class TestProps {
    private TestProps() {
    }

    public static RagProperties withCorpus(String dir) {
        return new RagProperties("", dir, "https://kubernetes.io/docs/", "eval/questions.json", 2, false,
                new RagProperties.Models("chat", new BigDecimal("0.75"), new BigDecimal("4.50"), 1024, "judge", new BigDecimal("2.50"),
                        new BigDecimal("15"), "embed", new BigDecimal("0.02"), 8),
                new RagProperties.Chunking(1400, 2000, 200),
                new RagProperties.Retrieval(30, 6, 20, 60, 80),
                new RagProperties.Limits(6, 60, new BigDecimal("1.00"), 500));
    }

    public static RagProperties defaults() {
        return withCorpus("corpus");
    }
}
