package com.reasoncode.rag.ingestion.chunk;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.reasoncode.rag.config.RagProperties;
import com.reasoncode.rag.domain.Chunk;
import com.reasoncode.rag.domain.Section;

class TokenBudgetChunkerTest {

    // 50 tokens = 200 characters, 10 tokens of overlap = 40 characters
    private final RagProperties props = new RagProperties(
            Path.of("data/corpus"),
            new RagProperties.Retrieval(4, 0.30),
            new RagProperties.Chunking(50, 10));
    private final TokenBudgetChunker chunker = new TokenBudgetChunker(props);

    @Test
    @DisplayName("no chunk is longer than the token budget")
    void respectsBudget() {
        String longText = words(1000);
        List<Chunk> chunks = chunker.chunk(List.of(new Section("doc", "h", "A", longText)));

        assertThat(chunks).isNotEmpty();
        assertThat(chunks).allSatisfy(c -> assertThat(c.text().length()).isLessThanOrEqualTo(200));
    }

    @Test
    @DisplayName("every word of the section appears in at least one chunk")
    void coversAllWords() {
        String longText = words(400);
        List<Chunk> chunks = chunker.chunk(List.of(new Section("doc", "h", "A", longText)));

        Set<String> tokens = new HashSet<>();
        for (Chunk c : chunks) {
            tokens.addAll(List.of(c.text().split("\\s+")));
        }
        assertThat(tokens).containsAll(List.of(longText.split(" ")));
    }

    @Test
    @DisplayName("chunk ids are docId plus a running index, and stable for the same input")
    void stableIds() {
        List<Section> sections = List.of(
                new Section("visa-13-1", "h", "A", words(300)),
                new Section("visa-13-1", "h", "B", "Short section."));
        List<String> first = chunker.chunk(sections).stream().map(Chunk::chunkId).toList();
        List<String> second = chunker.chunk(sections).stream().map(Chunk::chunkId).toList();

        assertThat(first).isEqualTo(second);
        assertThat(first.get(0)).isEqualTo("visa-13-1#0");
        assertThat(first.get(first.size() - 1)).isEqualTo("visa-13-1#" + (first.size() - 1));
    }

    @Test
    @DisplayName("heading path and content hash are copied onto each chunk")
    void copiesMetadata() {
        List<Chunk> chunks = chunker.chunk(List.of(new Section("doc", "abc", "Visa > Proof", "Some text.")));
        assertThat(chunks).hasSize(1);
        assertThat(chunks.get(0).headingPath()).isEqualTo("Visa > Proof");
        assertThat(chunks.get(0).contentHash()).isEqualTo("abc");
    }

    @Test
    @DisplayName("an empty section produces no chunks")
    void emptySection() {
        assertThat(chunker.chunk(List.of(new Section("doc", "h", "", "   ")))).isEmpty();
    }

    @Test
    @DisplayName("window always makes progress, even with a large overlap")
    void windowTerminates() {
        List<String> pieces = TokenBudgetChunker.window(words(200), 40, 39);
        assertThat(pieces).isNotEmpty();
    }

    private static String words(int count) {
        List<String> w = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            w.add("word" + i);
        }
        return String.join(" ", w);
    }
}
