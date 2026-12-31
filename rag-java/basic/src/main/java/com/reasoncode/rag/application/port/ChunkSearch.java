package com.reasoncode.rag.application.port;

import java.util.List;

import com.reasoncode.rag.domain.Chunk;

/** Retrieval port. The adapter embeds the query and returns the closest stored chunks. */
public interface ChunkSearch {

    List<Chunk> search(String query, int topK, double similarityThreshold);
}
