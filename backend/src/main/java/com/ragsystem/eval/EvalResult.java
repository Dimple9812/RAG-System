package com.ragsystem.eval;

import java.math.BigDecimal;
import java.util.List;

/**
 * One question in one evaluation run. Retrieval fields are always set; answer fields only when the
 * run generated answers; faithfulness only when the judge ran and the answer did not abstain.
 */
public record EvalResult(String questionId, boolean answerable, List<Hit> retrieved, Integer firstGoldRank,
                         String answer, Boolean abstained, Boolean checkPassed, String checkDetail,
                         Cited cited, Double citationPrecision, Double faithfulness, String judgeNotes,
                         BigDecimal costUsd, int latencyMs) {

    public record Hit(int rank, long chunkId, String source, boolean gold) { }

    /** valid = passage numbers that exist; goldCited = how many of those come from a gold document. */
    public record Cited(List<Integer> valid, List<Integer> invalid, int goldCited) { }

    public double hitAt(int k) {
        return firstGoldRank != null && firstGoldRank <= k ? 1 : 0;
    }

    public double reciprocalRank() {
        return firstGoldRank == null ? 0 : 1.0 / firstGoldRank;
    }
}
