package com.reasoncode.rag.application;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;

import com.reasoncode.rag.application.audit.AuditEvent;
import com.reasoncode.rag.application.audit.AuditLogger;
import com.reasoncode.rag.application.port.AnswerGenerator;
import com.reasoncode.rag.application.port.AnswerGenerator.GenerationResult;
import com.reasoncode.rag.application.port.ChunkSearch;
import com.reasoncode.rag.config.RagProperties;
import com.reasoncode.rag.domain.Answer;
import com.reasoncode.rag.domain.Chunk;
import com.reasoncode.rag.domain.CitationValidator;
import com.reasoncode.rag.domain.CitationValidator.Verdict;
import com.reasoncode.rag.ingestion.scrub.Scrubber;

/**
 * Question flow: scrub, retrieve, generate, validate citations, scrub output, audit.
 * The question is scrubbed before retrieval and before the LLM call. Only IDs reach the logs.
 */
@Service
public class AnswerQuestion {

    static final String NO_MODEL = "none";
    private static final Logger log = LoggerFactory.getLogger(AnswerQuestion.class);

    private final Scrubber scrubber;
    private final ChunkSearch search;
    private final AnswerGenerator generator;
    private final AuditLogger audit;
    private final RagProperties properties;

    public AnswerQuestion(Scrubber scrubber, ChunkSearch search, AnswerGenerator generator,
                          AuditLogger audit, RagProperties properties) {
        this.scrubber = scrubber;
        this.search = search;
        this.generator = generator;
        this.audit = audit;
        this.properties = properties;
    }

    public AnswerResult answer(String rawQuestion, String role) {
        String queryId = UUID.randomUUID().toString();
        long started = System.nanoTime();
        MDC.put("query_id", queryId);
        try {
            String question = scrubber.scrub(rawQuestion == null ? "" : rawQuestion.strip());

            List<Chunk> chunks = search.search(question,
                    properties.retrieval().topK(), properties.retrieval().similarityThreshold());
            if (chunks.isEmpty()) {
                return finish(queryId, role, started, Answer.refusal(Answer.REFUSAL_NO_CONTEXT, "no_context"),
                        List.of(), NO_MODEL, NO_MODEL);
            }

            GenerationResult generated = generator.generate(question, chunks);
            Set<String> retrievedIds = chunks.stream().map(Chunk::chunkId).collect(Collectors.toSet());
            Verdict verdict = CitationValidator.validate(generated.text(), retrievedIds);

            Answer answer = verdict.accepted()
                    ? new Answer(scrubber.scrub(generated.text()), verdict.citedChunkIds(), false, null)
                    : Answer.refusal(Answer.REFUSAL_GENERIC, verdict.reason());

            return finish(queryId, role, started, answer, chunks.stream().map(Chunk::chunkId).toList(),
                    generated.modelId(), generated.promptVersion());
        } catch (RuntimeException e) {
            // Every question gets one audit event, including questions that fail. Only the exception type is logged.
            log.warn("answer failed query_id={} exception={}", queryId, e.getClass().getSimpleName());
            audit.record(new AuditEvent(queryId, role, List.of(), NO_MODEL, NO_MODEL,
                    (System.nanoTime() - started) / 1_000_000L, true, "error"));
            throw e;
        } finally {
            MDC.remove("query_id");
        }
    }

    private AnswerResult finish(String queryId, String role, long started, Answer answer,
                                List<String> retrievedIds, String modelId, String promptVersion) {
        long latencyMs = (System.nanoTime() - started) / 1_000_000L;
        audit.record(new AuditEvent(queryId, role, retrievedIds, modelId, promptVersion, latencyMs,
                answer.refused(), answer.refusalReason()));
        return new AnswerResult(queryId, answer);
    }
}
