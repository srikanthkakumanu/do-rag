package com.reasoncode.rag.domain;

import java.util.Objects;

/**
 * A size-bounded piece of a document. chunkId is stable for unchanged content: docId + "#" + index.
 */
public record Chunk(String chunkId, String docId, String contentHash, String headingPath, String text) {

    public Chunk {
        Objects.requireNonNull(chunkId, "chunkId");
        Objects.requireNonNull(docId, "docId");
        Objects.requireNonNull(contentHash, "contentHash");
        Objects.requireNonNull(headingPath, "headingPath");
        Objects.requireNonNull(text, "text");
    }
}
