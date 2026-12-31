package com.reasoncode.rag.application;

import java.util.List;

import com.reasoncode.rag.domain.RawDocument;
import com.reasoncode.rag.ingestion.load.DocumentLoader;

final class FakeLoader implements DocumentLoader {

    private final List<RawDocument> docs;

    FakeLoader(List<RawDocument> docs) {
        this.docs = docs;
    }

    @Override
    public List<RawDocument> load() {
        return docs;
    }
}
