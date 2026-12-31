package com.reasoncode.rag.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.reasoncode.rag.config.RagProperties;
import com.reasoncode.rag.domain.RawDocument;
import com.reasoncode.rag.ingestion.chunk.TokenBudgetChunker;
import com.reasoncode.rag.ingestion.load.DocumentLoader;
import com.reasoncode.rag.ingestion.scrub.SensitiveDataScrubber;
import com.reasoncode.rag.ingestion.split.MarkdownHeadingSplitter;

class IngestionPipelineTest {

    private static final RagProperties PROPS = new RagProperties(
            Path.of("unused"), new RagProperties.Retrieval(4, 0.3), new RagProperties.Chunking(500, 50));

    private static IngestionPipeline pipeline(FakeLoader loader, FakeChunkStore store) {
        return new IngestionPipeline(loader, new SensitiveDataScrubber(), new MarkdownHeadingSplitter(),
                new TokenBudgetChunker(PROPS), store);
    }

    @Test
    @DisplayName("first run stores every document; the stored text has no card number")
    void firstRunStores() {
        FakeChunkStore store = new FakeChunkStore();
        FakeLoader loader = new FakeLoader(List.of(
                new RawDocument("visa-13-1", "h1", "# Rule\nUse card 4111 1111 1111 1111 as the example.")));

        IngestionReport report = pipeline(loader, store).run();

        assertThat(report.loaded()).isEqualTo(1);
        assertThat(report.stored()).isGreaterThan(0);
        assertThat(report.skipped()).isZero();
        assertThat(store.stored).isNotEmpty();
        assertThat(store.stored.toString()).doesNotContain("4111").contains("[PAN_REDACTED]");
    }

    @Test
    @DisplayName("re-running with unchanged content stores nothing")
    void rerunIsIdempotent() {
        FakeChunkStore store = new FakeChunkStore();
        FakeLoader loader = new FakeLoader(List.of(new RawDocument("doc", "h1", "# A\nText")));
        pipeline(loader, store).run();

        IngestionReport second = pipeline(loader, store).run();

        assertThat(second.stored()).isZero();
        assertThat(second.skipped()).isEqualTo(1);
    }

    @Test
    @DisplayName("a second run that starts while one is running is rejected as busy")
    void concurrentRunIsRejected() throws Exception {
        CountDownLatch loading = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        DocumentLoader blockingLoader = () -> {
            loading.countDown();
            try {
                release.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return List.of(new RawDocument("doc", "h1", "# A\nText"));
        };
        IngestionPipeline pipeline = new IngestionPipeline(blockingLoader, new SensitiveDataScrubber(),
                new MarkdownHeadingSplitter(), new TokenBudgetChunker(PROPS), new FakeChunkStore());

        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            Future<IngestionReport> first = pool.submit(pipeline::run);
            assertThat(loading.await(10, TimeUnit.SECONDS)).isTrue();

            assertThatThrownBy(pipeline::run).isInstanceOf(IngestionBusyException.class);

            release.countDown();
            assertThat(first.get(10, TimeUnit.SECONDS).stored()).isGreaterThan(0);
        } finally {
            release.countDown();
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("a changed document replaces its old chunks")
    void changedDocumentReplaces() {
        FakeChunkStore store = new FakeChunkStore();
        pipeline(new FakeLoader(List.of(new RawDocument("doc", "h1", "# A\nOld text"))), store).run();

        IngestionReport report = pipeline(
                new FakeLoader(List.of(new RawDocument("doc", "h2", "# A\nNew text"))), store).run();

        assertThat(report.stored()).isGreaterThan(0);
        assertThat(store.stored).allSatisfy(c -> assertThat(c.contentHash()).isEqualTo("h2"));
        assertThat(store.stored.toString()).doesNotContain("Old text");
    }
}
