package com.reasoncode.rag.infrastructure.pgvector;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.ai.document.Document;

import com.reasoncode.rag.domain.Chunk;

class PgVectorChunkSearchTest {

    private final RecordingVectorStore vectors = new RecordingVectorStore();
    private final PgVectorChunkSearch search = new PgVectorChunkSearch(vectors);

    @Test
    @DisplayName("maps each stored document back to a chunk with its metadata and text")
    void mapsDocumentsToChunks() {
        vectors.results = List.of(new Document("visa-13-1#0", "Provide proof.", Map.of(
                "chunk_id", "visa-13-1#0", "doc_id", "visa-13-1",
                "content_hash", "h2", "heading_path", "Visa 13.1")));

        List<Chunk> chunks = search.search("evidence", 4, 0.30);

        assertThat(chunks).containsExactly(
                new Chunk("visa-13-1#0", "visa-13-1", "h2", "Visa 13.1", "Provide proof."));
    }

    @Test
    @DisplayName("passes topK and the similarity threshold to the store")
    void passesSearchSettings() {
        search.search("evidence", 4, 0.30);

        assertThat(vectors.requests).hasSize(1);
        assertThat(vectors.requests.get(0).getTopK()).isEqualTo(4);
        assertThat(vectors.requests.get(0).getSimilarityThreshold()).isEqualTo(0.30);
        assertThat(vectors.requests.get(0).getQuery()).isEqualTo("evidence");
    }

    @Test
    @DisplayName("no matches gives an empty list")
    void noMatches() {
        assertThat(search.search("weather in Paris", 4, 0.30)).isEmpty();
    }
}
