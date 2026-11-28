package com.ragsystem.ingest;

/** A document ready to index: already cleaned to Markdown. */
public record SourceDocument(String source, String title, String url, String markdown) { }
