package com.reasoncode.rag.ingestion.store;

import java.util.List;

import com.reasoncode.rag.domain.Chunk;

// =====================================================================
// STAGE 5 of 5: STORE (port)
// Keeps the vector index in step with the corpus. Re-ingesting unchanged
// content must store nothing.
// =====================================================================
public interface ChunkStore {

    /** True when chunks for this docId with this contentHash are already stored. */
    boolean isCurrent(String docId, String contentHash);

    /** Removes the old chunks for docId, then embeds and stores the new ones. Returns how many were stored. */
    int replaceDocument(String docId, String contentHash, List<Chunk> chunks);
}
