package com.ragsystem.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

import java.math.BigDecimal;

/** Everything tunable. Model names and prices come from configuration only. */
@Validated
@ConfigurationProperties(prefix = "rag")
public record RagProperties(
        String adminToken,
        @NotBlank String corpusDir,
        @NotBlank String corpusBaseUrl,
        @NotBlank String evalQuestions,
        @Min(1) @DefaultValue("3") int evalConcurrency,
        boolean ingestOnStartup,
        @NotNull @Valid Models models,
        @NotNull @Valid Chunking chunking,
        @NotNull @Valid Retrieval retrieval,
        @NotNull @Valid Limits limits) {

    public record Models(
            @NotBlank String chat,
            @NotNull @DecimalMin("0") BigDecimal chatInputPricePer1m,
            @NotNull @DecimalMin("0") BigDecimal chatOutputPricePer1m,
            @Min(256) int chatMaxOutputTokens,
            @NotBlank String judge,
            @NotNull @DecimalMin("0") BigDecimal judgeInputPricePer1m,
            @NotNull @DecimalMin("0") BigDecimal judgeOutputPricePer1m,
            @NotBlank String embedding,
            @NotNull @DecimalMin("0") BigDecimal embeddingPricePer1m,
            @Min(64) int embeddingDimensions) {
    }

    /** Sizes in characters (~4 per token for English). */
    public record Chunking(@Min(200) int targetChars, @Min(300) int maxChars, @Min(0) int overlapChars) {
        @AssertTrue(message = "rag.chunking: target-chars must be <= max-chars and overlap smaller than target")
        public boolean isConsistent() {
            return targetChars <= maxChars && overlapChars < targetChars;
        }
    }

    public record Retrieval(@Min(1) int candidates, @Min(1) int contextChunks, @Min(1) int rerankCandidates,
                            @Min(1) int rrfK, @Min(10) int hnswEfSearch) {
    }

    public record Limits(@Min(1) int asksPerMinute, @Min(1) int asksPerDay,
                         @NotNull @DecimalMin("0") BigDecimal dailyBudgetUsd,
                         @Min(10) @DefaultValue("500") int maxQuestionChars) {
    }

    public boolean adminEnabled() {
        return adminToken != null && !adminToken.isBlank();
    }

    @AssertTrue(message = "rag.admin-token must be blank (admin API disabled) or at least 32 characters")
    public boolean isAdminTokenStrong() {
        return !adminEnabled() || adminToken.length() >= 32;
    }
}
