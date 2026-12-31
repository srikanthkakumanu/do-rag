package com.reasoncode.rag.infrastructure.pgvector;

import java.util.List;
import java.util.Map;

import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.stereotype.Component;

import com.reasoncode.rag.application.port.ChunkSearch;
import com.reasoncode.rag.domain.Chunk;

/** Retrieval adapter: the query is embedded by Spring AI, then matched by cosine distance in PostgreSQL (pgvector). */
@Component
public class PgVectorChunkSearch implements ChunkSearch {

    private final VectorStore vectorStore;

    public PgVectorChunkSearch(VectorStore vectorStore) {
        this.vectorStore = vectorStore;
    }

    @Override
    public List<Chunk> search(String query, int topK, double similarityThreshold) {
        SearchRequest request = SearchRequest.builder()
                .query(query)
                .topK(topK)
                .similarityThreshold(similarityThreshold)
                .build();
        return vectorStore.similaritySearch(request).stream()
                .map(PgVectorChunkSearch::toChunk)
                .toList();
    }

    static Chunk toChunk(Document d) {
        Map<String, Object> m = d.getMetadata();
        return new Chunk(
                String.valueOf(m.get("chunk_id")),
                String.valueOf(m.get("doc_id")),
                String.valueOf(m.get("content_hash")),
                String.valueOf(m.get("heading_path")),
                d.getText());
    }
}
