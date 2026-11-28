package com.ragsystem.retrieval;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

import java.util.Locale;

public enum RetrievalMode {
    KEYWORD, VECTOR, HYBRID, HYBRID_RERANK;

    public boolean usesEmbeddings() {
        return this != KEYWORD;
    }

    @JsonValue
    public String json() {
        return name().toLowerCase(Locale.ROOT);
    }

    @JsonCreator
    public static RetrievalMode parse(String s) {
        return valueOf(s.trim().toUpperCase(Locale.ROOT).replace('-', '_'));
    }
}
