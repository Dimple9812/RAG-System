package com.ragsystem.ai;

import java.math.BigDecimal;
import java.util.List;

/** The only door to model providers: everything else stays provider-agnostic and testable. */
public interface ModelGateway {

    /** @param tokens as reported by the provider */
    record Embeddings(List<float[]> vectors, long tokens, BigDecimal costUsd) { }

    record Completion(String text, int inputTokens, int outputTokens, BigDecimal costUsd, String finishReason) { }

    Embeddings embed(List<String> texts);

    /** The answer/re-rank model. */
    Completion chat(String system, String user, int maxOutputTokens);

    /** The (stronger) model used only by the evaluation judge. */
    Completion judge(String system, String user, int maxOutputTokens);
}
