package com.ragsystem.ingest;

/** A document ready to index: already cleaned to Markdown. */
public record SourceDocument(String collectionId, String source, String title, String url, String markdown,
                             String fileType, Long sizeBytes) {

    public SourceDocument(String collectionId, String source, String title, String url, String markdown) {
        this(collectionId, source, title, url, markdown, null, null);
    }
}
