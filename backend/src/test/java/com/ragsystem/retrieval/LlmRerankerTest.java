package com.ragsystem.retrieval;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.ragsystem.retrieval.ReciprocalRankFusionTest.c;
import static org.assertj.core.api.Assertions.assertThat;

class LlmRerankerTest {

    private final LlmReranker r = new LlmReranker(null, new ObjectMapper());

    @Test
    void parsesArraysAndIgnoresJunk() {
        assertThat(r.parse("Here you go: [3, 1, 3, 9, 0, 2]", 4)).containsExactly(3, 1, 2);
        assertThat(r.parse("```json\n[2]\n```", 3)).containsExactly(2);
        assertThat(r.parse("none of them", 3)).isEmpty();
        assertThat(r.parse(null, 3)).isEmpty();
    }

    @Test
    void leftOutCandidatesKeepFusedOrderAfterPicked() {
        List<RetrievedChunk> out = LlmReranker.apply(List.of(c(10), c(20), c(30), c(40)), List.of(3, 1));
        assertThat(out).extracting(RetrievedChunk::chunkId).containsExactly(30L, 10L, 20L, 40L);
        assertThat(out).extracting(RetrievedChunk::rerankRank).containsExactly(1, 2, 3, 4);
    }

    @Test
    void emptyRankingKeepsOrder() {
        assertThat(LlmReranker.apply(List.of(c(1), c(2)), List.of())).extracting(RetrievedChunk::chunkId).containsExactly(1L, 2L);
    }
}
