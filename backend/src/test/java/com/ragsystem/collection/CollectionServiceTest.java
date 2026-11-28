package com.ragsystem.collection;

import com.ragsystem.retrieval.SearchRepositoryVersionTest;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class CollectionServiceTest {
    @Test
    void slugs() {
        assertThat(CollectionService.slug("Company Handbook 2026")).isEqualTo("company-handbook-2026");
        assertThat(CollectionService.slug("  Café — Menü!! ")).isEqualTo("cafe-menu");
        assertThat(CollectionService.slug("日本語")).startsWith("collection-");
        assertThat(CollectionService.slug("x".repeat(60))).hasSize(40);
        assertThat(SearchRepositoryVersionTest.class).isNotNull();
    }
}
