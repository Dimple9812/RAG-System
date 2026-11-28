package com.ragsystem.retrieval;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

public class SearchRepositoryVersionTest {
    @Test
    void iterativeScanNeedsPgvector08() {
        assertThat(SearchRepository.atLeast("0.8.0", 0, 8)).isTrue();
        assertThat(SearchRepository.atLeast("0.10.1", 0, 8)).isTrue();
        assertThat(SearchRepository.atLeast("1.0", 0, 8)).isTrue();
        assertThat(SearchRepository.atLeast("0.7.4", 0, 8)).isFalse();
        assertThat(SearchRepository.atLeast("0.6.0", 0, 8)).isFalse();
        assertThat(SearchRepository.atLeast("junk", 0, 8)).isFalse();
    }
}
