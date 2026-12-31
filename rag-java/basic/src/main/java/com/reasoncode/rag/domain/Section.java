package com.reasoncode.rag.domain;

import java.util.Objects;

/** A part of a document under one heading path, for example "Visa 13.1 > Evidence". */
public record Section(String docId, String contentHash, String headingPath, String text) {

    public Section {
        Objects.requireNonNull(docId, "docId");
        Objects.requireNonNull(contentHash, "contentHash");
        Objects.requireNonNull(headingPath, "headingPath");
        Objects.requireNonNull(text, "text");
    }
}
