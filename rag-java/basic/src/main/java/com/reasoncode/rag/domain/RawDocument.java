package com.reasoncode.rag.domain;

import java.util.Objects;

/** A corpus file as loaded from disk. contentHash is SHA-256 of the original text (hex). */
public record RawDocument(String docId, String contentHash, String text) {

    public RawDocument {
        Objects.requireNonNull(docId, "docId");
        Objects.requireNonNull(contentHash, "contentHash");
        Objects.requireNonNull(text, "text");
    }

    public RawDocument withText(String newText) {
        return new RawDocument(docId, contentHash, newText);
    }
}
