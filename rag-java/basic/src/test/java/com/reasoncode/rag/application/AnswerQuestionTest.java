package com.reasoncode.rag.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

import com.reasoncode.rag.application.audit.AuditLogger;
import com.reasoncode.rag.application.port.AnswerGenerator;
import com.reasoncode.rag.application.port.ChunkSearch;
import com.reasoncode.rag.config.RagProperties;
import com.reasoncode.rag.domain.Answer;
import com.reasoncode.rag.domain.Chunk;
import com.reasoncode.rag.ingestion.scrub.SensitiveDataScrubber;

class AnswerQuestionTest {

    private static final RagProperties PROPS = new RagProperties(
            Path.of("unused"), new RagProperties.Retrieval(4, 0.3), new RagProperties.Chunking(500, 50));
    private static final Chunk PROOF = new Chunk("visa-13-1#0", "visa-13-1", "h", "Visa 13.1",
            "Provide proof of delivery.");

    private final List<String> searchedQueries = new ArrayList<>();
    private final List<String> generatorQuestions = new ArrayList<>();
    private List<Chunk> searchResult = List.of(PROOF);
    private String modelOutput = "Provide proof of delivery [cite:visa-13-1#0].";

    private ListAppender<ILoggingEvent> logs;
    private Logger root;

    @BeforeEach
    void attachLogCapture() {
        root = (Logger) LoggerFactory.getLogger(Logger.ROOT_LOGGER_NAME);
        logs = new ListAppender<>();
        logs.start();
        root.addAppender(logs);
    }

    @AfterEach
    void detachLogCapture() {
        root.detachAppender(logs);
    }

    private AnswerQuestion useCase() {
        ChunkSearch search = (query, topK, threshold) -> {
            searchedQueries.add(query);
            return searchResult;
        };
        AnswerGenerator generator = (question, context) -> {
            generatorQuestions.add(question);
            return new AnswerGenerator.GenerationResult(modelOutput, "test-model", "answer_v1");
        };
        return new AnswerQuestion(new SensitiveDataScrubber(), search, generator, new AuditLogger(), PROPS);
    }

    @Test
    @DisplayName("a question with a card number never reaches retrieval, the model, or the logs")
    void cardNumberNeverLeaves() {
        AnswerResult result = useCase().answer("Dispute for card 4111 1111 1111 1111, what evidence?", "analyst");

        assertThat(searchedQueries).allSatisfy(q -> assertThat(q).doesNotContain("4111"));
        assertThat(generatorQuestions).allSatisfy(q -> assertThat(q).doesNotContain("4111").contains("[PAN_REDACTED]"));
        String allLogs = logText();
        assertThat(allLogs).doesNotContain("4111").doesNotContain("what evidence");
        assertThat(result.answer().refused()).isFalse();
    }

    @Test
    @DisplayName("the audit event carries IDs and metadata, and no question text")
    void auditEventHasIdsOnly() {
        useCase().answer("What evidence for Visa 13.1?", "analyst");

        String audit = logs.list.stream()
                .filter(e -> e.getLoggerName().equals("AUDIT"))
                .map(ILoggingEvent::getFormattedMessage)
                .findFirst().orElseThrow();
        assertThat(audit).contains("role=analyst", "chunk_ids=visa-13-1#0", "model_id=test-model",
                "prompt_version=answer_v1", "refusal=false");
        assertThat(audit).doesNotContain("What evidence");
    }

    @Test
    @DisplayName("no retrieved chunks means a refusal, and the model is not called")
    void noContextRefuses() {
        searchResult = List.of();
        AnswerResult result = useCase().answer("What is the weather in Paris?", "analyst");

        assertThat(result.answer().refused()).isTrue();
        assertThat(result.answer().refusalReason()).isEqualTo("no_context");
        assertThat(result.answer().text()).isEqualTo(Answer.REFUSAL_NO_CONTEXT);
        assertThat(generatorQuestions).isEmpty();
    }

    @Test
    @DisplayName("an answer without valid citations is refused")
    void uncitedAnswerRefused() {
        modelOutput = "Provide proof of delivery.";
        AnswerResult result = useCase().answer("What evidence for Visa 13.1?", "analyst");

        assertThat(result.answer().refused()).isTrue();
        assertThat(result.answer().refusalReason()).isEqualTo("no_citations");
        assertThat(result.answer().text()).isEqualTo(Answer.REFUSAL_GENERIC);
    }

    @Test
    @DisplayName("a valid answer keeps its citations, and any card number the model echoes is redacted")
    void validAnswerScrubbedOutput() {
        modelOutput = "Use card 4111 1111 1111 1111 for proof [cite:visa-13-1#0].";
        AnswerResult result = useCase().answer("What evidence for Visa 13.1?", "analyst");

        assertThat(result.answer().refused()).isFalse();
        assertThat(result.answer().citedChunkIds()).containsExactly("visa-13-1#0");
        assertThat(result.answer().text()).doesNotContain("4111").contains("[PAN_REDACTED]");
        assertThat(result.queryId()).isNotBlank();
    }

    @Test
    @DisplayName("a failing model call is audited with reason error, and the exception is rethrown")
    void failureIsAudited() {
        AnswerGenerator failing = (question, context) -> {
            throw new IllegalStateException("model unavailable");
        };
        AnswerQuestion useCase = new AnswerQuestion(new SensitiveDataScrubber(),
                (query, topK, threshold) -> searchResult, failing, new AuditLogger(), PROPS);

        assertThatThrownBy(() -> useCase.answer("What evidence for Visa 13.1?", "analyst"))
                .isInstanceOf(IllegalStateException.class);

        String audit = logs.list.stream()
                .filter(e -> e.getLoggerName().equals("AUDIT"))
                .map(ILoggingEvent::getFormattedMessage)
                .findFirst().orElseThrow();
        assertThat(audit).contains("refusal=true", "refusal_reason=error", "model_id=none");
        assertThat(audit).doesNotContain("What evidence");
    }

    private String logText() {
        StringBuilder sb = new StringBuilder();
        for (ILoggingEvent e : logs.list) {
            sb.append(e.getFormattedMessage()).append('\n');
        }
        return sb.toString();
    }
}
