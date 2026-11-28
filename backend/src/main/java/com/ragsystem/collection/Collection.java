package com.ragsystem.collection;

public record Collection(String id, String name, String description, boolean builtin, String createdAt,
                         long documents, long chunks) {
}
