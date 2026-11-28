package com.ragsystem.retrieval;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

public class ReciprocalRankFusionTest {

    public static RetrievedChunk c(long id) {
        return new RetrievedChunk(id, "s" + id, "t", "u", "h", "c", 0, null, null, null);
    }

    @Test
    void sumsReciprocalRanksAndRecordsBoth() {
        List<RetrievedChunk> kw = List.of(c(1), c(2), c(3));
        List<RetrievedChunk> vec = List.of(c(3), c(4), c(1));
        List<RetrievedChunk> out = ReciprocalRankFusion.fuse(kw, vec, 60, 10);
        // 1: 1/61 + 1/63 ; 3: 1/63 + 1/61 (tie, broken by best single rank then id) ; 2: 1/62 ; 4: 1/62
        assertThat(out).extracting(RetrievedChunk::chunkId).containsExactly(1L, 3L, 2L, 4L);
        assertThat(out.get(0).score()).isCloseTo(1.0 / 61 + 1.0 / 63, within(1e-12));
        assertThat(out.get(0).keywordRank()).isEqualTo(1);
        assertThat(out.get(0).vectorRank()).isEqualTo(3);
        assertThat(out.get(2).vectorRank()).isNull();
    }

    @Test
    void appearsInBothBeatsTopOfOne() {
        List<RetrievedChunk> out = ReciprocalRankFusion.fuse(List.of(c(9), c(5)), List.of(c(8), c(5)), 60, 10);
        assertThat(out.getFirst().chunkId()).isEqualTo(5L);
    }

    @Test
    void respectsLimitAndEmptyInputs() {
        assertThat(ReciprocalRankFusion.fuse(List.of(c(1), c(2), c(3)), List.of(), 60, 2)).hasSize(2);
        assertThat(ReciprocalRankFusion.fuse(List.of(), List.of(), 60, 5)).isEmpty();
    }
}
