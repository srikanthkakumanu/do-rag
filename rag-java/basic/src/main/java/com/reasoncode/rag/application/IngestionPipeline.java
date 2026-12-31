package com.reasoncode.rag.application;

import java.util.List;
import java.util.concurrent.locks.ReentrantLock;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.reasoncode.rag.domain.Chunk;
import com.reasoncode.rag.domain.RawDocument;
import com.reasoncode.rag.domain.Section;
import com.reasoncode.rag.ingestion.chunk.Chunker;
import com.reasoncode.rag.ingestion.load.DocumentLoader;
import com.reasoncode.rag.ingestion.scrub.Scrubber;
import com.reasoncode.rag.ingestion.split.DocumentSplitter;
import com.reasoncode.rag.ingestion.store.ChunkStore;

/**
 * Runs the five stages in order: load, scrub, split, chunk, store.
 * Logs IDs, hashes and counts only. Never logs text.
 */
@Service
public class IngestionPipeline {

    private static final Logger log = LoggerFactory.getLogger(IngestionPipeline.class);

    private final DocumentLoader loader;
    private final Scrubber scrubber;
    private final DocumentSplitter splitter;
    private final Chunker chunker;
    private final ChunkStore store;
    private final ReentrantLock runLock = new ReentrantLock();

    public IngestionPipeline(DocumentLoader loader, Scrubber scrubber, DocumentSplitter splitter,
                             Chunker chunker, ChunkStore store) {
        this.loader = loader;
        this.scrubber = scrubber;
        this.splitter = splitter;
        this.chunker = chunker;
        this.store = store;
    }

    public IngestionReport run() {
        if (!runLock.tryLock()) {
            throw new IngestionBusyException();
        }
        try {
            // STAGE 1: load
            List<RawDocument> raws = loader.load();
            log.info("stage=load docs={}", raws.size());

            int sections = 0;
            int chunks = 0;
            int stored = 0;
            int skipped = 0;

            for (RawDocument raw : raws) {
                // STAGE 2: scrub, before any later stage sees the text
                RawDocument scrubbed = raw.withText(scrubber.scrub(raw.text()));

                // STAGE 3: split by heading
                List<Section> docSections = splitter.split(scrubbed);
                sections += docSections.size();

                // STAGE 4: chunk
                List<Chunk> docChunks = chunker.chunk(docSections);
                chunks += docChunks.size();

                // STAGE 5: store (skips documents whose content hash is already stored)
                if (store.isCurrent(raw.docId(), raw.contentHash())) {
                    skipped++;
                    log.info("stage=store doc_id={} content_hash={} result=unchanged",
                            raw.docId(), raw.contentHash());
                    continue;
                }
                int written = store.replaceDocument(raw.docId(), raw.contentHash(), docChunks);
                stored += written;
                log.info("stage=store doc_id={} content_hash={} stored={}",
                        raw.docId(), raw.contentHash(), written);
            }

            log.info("ingestion done loaded={} split={} chunked={} stored={} skipped={}",
                    raws.size(), sections, chunks, stored, skipped);
            return new IngestionReport(raws.size(), sections, chunks, stored, skipped);
        } finally {
            runLock.unlock();
        }
    }
}
