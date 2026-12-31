package com.reasoncode.rag.application;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.reasoncode.rag.domain.Chunk;
import com.reasoncode.rag.ingestion.store.ChunkStore;

/** Hand-written stand-in for the PostgreSQL (pgvector) store. It keeps chunks in memory. */
final class FakeChunkStore implements ChunkStore {

    final Map<String, String> hashByDoc = new HashMap<>();
    final List<Chunk> stored = new ArrayList<>();

    @Override
    public boolean isCurrent(String docId, String contentHash) {
        return contentHash.equals(hashByDoc.get(docId));
    }

    @Override
    public int replaceDocument(String docId, String contentHash, List<Chunk> chunks) {
        stored.removeIf(c -> c.docId().equals(docId));
        stored.addAll(chunks);
        hashByDoc.put(docId, contentHash);
        return chunks.size();
    }
}
