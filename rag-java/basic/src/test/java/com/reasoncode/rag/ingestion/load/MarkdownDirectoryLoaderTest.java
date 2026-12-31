package com.reasoncode.rag.ingestion.load;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.reasoncode.rag.config.RagProperties;
import com.reasoncode.rag.domain.RawDocument;

class MarkdownDirectoryLoaderTest {

    @TempDir
    Path corpus;

    private MarkdownDirectoryLoader loaderFor(Path dir) {
        return new MarkdownDirectoryLoader(new RagProperties(
                dir, new RagProperties.Retrieval(4, 0.3), new RagProperties.Chunking(500, 50)));
    }

    @Test
    @DisplayName("loads only .md files, with docId from the file name and a SHA-256 hash")
    void loadsMarkdownOnly() throws Exception {
        Files.writeString(corpus.resolve("visa-13-1.md"), "# Rule\nText");
        Files.writeString(corpus.resolve("notes.txt"), "ignored");

        List<RawDocument> docs = loaderFor(corpus).load();

        assertThat(docs).hasSize(1);
        assertThat(docs.get(0).docId()).isEqualTo("visa-13-1");
        assertThat(docs.get(0).text()).isEqualTo("# Rule\nText");
        assertThat(docs.get(0).contentHash()).hasSize(64).matches("[0-9a-f]{64}");
    }

    @Test
    @DisplayName("the same content gives the same hash, and changed content gives a new hash")
    void hashTracksContent() throws Exception {
        Files.writeString(corpus.resolve("a.md"), "one");
        String first = loaderFor(corpus).load().get(0).contentHash();
        Files.writeString(corpus.resolve("a.md"), "one");
        assertThat(loaderFor(corpus).load().get(0).contentHash()).isEqualTo(first);
        Files.writeString(corpus.resolve("a.md"), "two");
        assertThat(loaderFor(corpus).load().get(0).contentHash()).isNotEqualTo(first);
    }

    @Test
    @DisplayName("a missing corpus directory fails with a clear message")
    void missingDirectory() {
        assertThatThrownBy(() -> loaderFor(corpus.resolve("missing")).load())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Corpus directory not found");
    }
}
