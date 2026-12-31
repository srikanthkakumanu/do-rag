package com.reasoncode.rag.infrastructure.pgvector;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.ai.document.Document;
import org.springframework.jdbc.core.JdbcTemplate;

import com.reasoncode.rag.domain.Chunk;

class PgVectorChunkStoreTest {

    private final RecordingVectorStore vectors = new RecordingVectorStore();
    // JdbcTemplate is a class, so it is mocked. The store only calls queryForObject on it.
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final PgVectorChunkStore store = new PgVectorChunkStore(vectors, jdbc, "rag_chunks");

    @Nested
    @DisplayName("isCurrent")
    class IsCurrent {

        @Test
        @DisplayName("is true when a row with the same doc_id and content_hash exists")
        void trueWhenRowExists() {
            when(jdbc.queryForObject(anyString(), eq(Boolean.class), eq("visa-13-1"), eq("h1"))).thenReturn(true);

            assertThat(store.isCurrent("visa-13-1", "h1")).isTrue();
        }

        @Test
        @DisplayName("is false when no row matches, or the query returns nothing")
        void falseWhenNoRow() {
            when(jdbc.queryForObject(anyString(), eq(Boolean.class), anyString(), anyString())).thenReturn(false);
            assertThat(store.isCurrent("visa-13-1", "h1")).isFalse();

            when(jdbc.queryForObject(anyString(), eq(Boolean.class), anyString(), anyString())).thenReturn(null);
            assertThat(store.isCurrent("visa-13-1", "h1")).isFalse();
        }

        @Test
        @DisplayName("queries the configured table and makes no embedding call")
        void usesConfiguredTableAndNoSearch() {
            when(jdbc.queryForObject(anyString(), eq(Boolean.class), anyString(), anyString())).thenReturn(false);

            store.isCurrent("doc", "hash");

            verify(jdbc).queryForObject(
                    eq("SELECT EXISTS (SELECT 1 FROM rag_chunks WHERE metadata->>'doc_id' = ? "
                            + "AND metadata->>'content_hash' = ?)"),
                    eq(Boolean.class), eq("doc"), eq("hash"));
            assertThat(vectors.requests).isEmpty();
        }
    }

    @Nested
    @DisplayName("replaceDocument")
    class ReplaceDocument {

        @Test
        @DisplayName("removes the old chunks by doc_id filter, then adds the new ones with metadata")
        void deleteThenAdd() {
            List<Chunk> chunks = List.of(
                    new Chunk("visa-13-1#0", "visa-13-1", "h2", "Visa 13.1", "Provide proof."),
                    new Chunk("visa-13-1#1", "visa-13-1", "h2", "Visa 13.1 > Proof", "Keep tracking."));

            int stored = store.replaceDocument("visa-13-1", "h2", chunks);

            assertThat(stored).isEqualTo(2);
            assertThat(vectors.filterDeletes).hasSize(1);
            assertThat(vectors.idDeletes).isEmpty();
            assertThat(vectors.added).extracting(Document::getId).containsExactly("visa-13-1#0", "visa-13-1#1");
            Document first = vectors.added.get(0);
            assertThat(first.getText()).isEqualTo("Provide proof.");
            assertThat(first.getMetadata()).containsEntry("chunk_id", "visa-13-1#0")
                    .containsEntry("doc_id", "visa-13-1")
                    .containsEntry("content_hash", "h2")
                    .containsEntry("heading_path", "Visa 13.1");
        }

        @Test
        @DisplayName("with no chunks it still removes the old ones and adds nothing")
        void emptyDocument() {
            int stored = store.replaceDocument("empty-doc", "h3", List.of());

            assertThat(stored).isZero();
            assertThat(vectors.filterDeletes).hasSize(1);
            assertThat(vectors.added).isEmpty();
        }
    }

    @Test
    @DisplayName("a table name that is not a plain identifier is rejected before any SQL is built")
    void rejectsUnsafeTableName() {
        assertThatThrownBy(() -> new PgVectorChunkStore(vectors, jdbc, "rag_chunks; DROP TABLE users"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("plain identifier");
    }

    @Test
    @DisplayName("the store never runs a similarity search, so ingestion makes no embedding call for checks")
    void noEmbeddingForChecks() {
        when(jdbc.queryForObject(anyString(), eq(Boolean.class), anyString(), anyString())).thenReturn(true);
        store.isCurrent("doc", "hash");
        assertThat(vectors.requests).isEmpty();
    }
}
