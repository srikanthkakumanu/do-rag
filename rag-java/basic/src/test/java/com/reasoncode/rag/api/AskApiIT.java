package com.reasoncode.rag.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

/**
 * Full HTTP stack with OpenAI and PostgreSQL/pgvector replaced by stubs. No network calls, no keys, no database.
 * The autoconfigurations that need real keys or a database are excluded, and the ChatModel and VectorStore beans are mocked.
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.autoconfigure.exclude="
                        + "org.springframework.ai.model.openai.autoconfigure.OpenAiChatAutoConfiguration,"
                        + "org.springframework.ai.model.openai.autoconfigure.OpenAiEmbeddingAutoConfiguration,"
                        + "org.springframework.ai.vectorstore.pgvector.autoconfigure.PgVectorStoreAutoConfiguration,"
                        + "org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration,"
                        + "org.springframework.boot.jdbc.autoconfigure.DataSourceInitializationAutoConfiguration,"
                        + "org.springframework.boot.jdbc.autoconfigure.DataSourceTransactionManagerAutoConfiguration,"
                        + "org.springframework.boot.jdbc.autoconfigure.JdbcClientAutoConfiguration,"
                        + "org.springframework.boot.jdbc.autoconfigure.JdbcTemplateAutoConfiguration,"
                        + "org.springframework.boot.jdbc.autoconfigure.health.DataSourceHealthContributorAutoConfiguration,"
                        + "org.springframework.boot.jdbc.autoconfigure.metrics.DataSourcePoolMetricsAutoConfiguration",
                "spring.ai.openai.chat.options.model=stub-chat-model"
        })
class AskApiIT {

    private static final String CHUNK_ID = "visa-13-1#0";

    @LocalServerPort
    int port;

    @MockitoBean
    ChatModel chatModel;

    @MockitoBean
    VectorStore vectorStore;

    // The store reads its idempotency state through JDBC. A bare mock returns null, which the store treats as "not stored".
    @MockitoBean
    JdbcTemplate jdbcTemplate;

    @BeforeEach
    void modelDefaults() {
        // ChatClient reads default options when it is built. A bare mock returns null for them.
        when(chatModel.getDefaultOptions()).thenReturn(ChatOptions.builder().build());
        when(chatModel.getOptions()).thenReturn(ChatOptions.builder().build());
    }

    private RestClient client() {
        return RestClient.create("http://localhost:" + port);
    }

    private void retrieves(String chunkText) {
        Document hit = new Document(CHUNK_ID, chunkText, Map.of(
                "chunk_id", CHUNK_ID, "doc_id", "visa-13-1", "content_hash", "h", "heading_path", "Visa 13.1"));
        when(vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of(hit));
    }

    private void modelSays(String text) {
        ChatResponse response = new ChatResponse(List.of(new Generation(new AssistantMessage(text))));
        when(chatModel.call(any(org.springframework.ai.chat.prompt.Prompt.class))).thenReturn(response);
    }

    @Test
    @DisplayName("a cited answer streams token events, then a done event with citations and the verify notice")
    void citedAnswerStreams() {
        retrieves("Provide proof of delivery and tracking.");
        modelSays("Provide proof of delivery [cite:" + CHUNK_ID + "].");

        String body = client().get().uri("/api/ask?q={q}", "What evidence for Visa 13.1?")
                .accept(MediaType.TEXT_EVENT_STREAM)
                .retrieve()
                .body(String.class);

        assertThat(body).contains("event:token").contains("event:done");
        assertThat(body).contains("\"citations\":[\"" + CHUNK_ID + "\"]");
        assertThat(body).contains("\"refused\":false");
        assertThat(body).contains("Verify against the source");
    }

    @Test
    @DisplayName("when nothing is retrieved the answer is refused and the model is not called")
    void noContextRefuses() {
        when(vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of());

        String body = client().get().uri("/api/ask?q={q}", "What is the weather in Paris?")
                .accept(MediaType.TEXT_EVENT_STREAM)
                .retrieve()
                .body(String.class);

        assertThat(body).contains("\"refused\":true").contains("\"reason\":\"no_context\"");
    }

    @Test
    @DisplayName("an uncited model answer is refused, and its text is not streamed")
    void uncitedAnswerRefused() {
        retrieves("Provide proof of delivery.");
        modelSays("Provide proof of delivery with no citation.");

        String body = client().get().uri("/api/ask?q={q}", "What evidence?")
                .accept(MediaType.TEXT_EVENT_STREAM)
                .retrieve()
                .body(String.class);

        assertThat(body).contains("\"reason\":\"no_citations\"");
        assertThat(body).doesNotContain("Provide proof of delivery with no citation");
    }

    @Test
    @DisplayName("when the model call fails the stream ends with an error event, and no answer text is sent")
    void modelFailureStreamsErrorEvent() {
        retrieves("Provide proof of delivery.");
        when(chatModel.call(any(org.springframework.ai.chat.prompt.Prompt.class)))
                .thenThrow(new IllegalStateException("model unavailable"));

        String body = client().get().uri("/api/ask?q={q}", "What evidence for Visa 13.1?")
                .accept(MediaType.TEXT_EVENT_STREAM)
                .retrieve()
                .body(String.class);

        assertThat(body).contains("event:error").doesNotContain("event:done");
        assertThat(body).contains("Verify against the source");
    }

    @Test
    @DisplayName("a missing question is rejected with 400")
    void missingQuestionIs400() {
        assertThatStatus("/api/ask", HttpStatus.BAD_REQUEST);
    }

    @Test
    @DisplayName("a question over 1000 characters is rejected with 400")
    void tooLongQuestionIs400() {
        assertThatStatus("/api/ask?q=" + "a".repeat(1001), HttpStatus.BAD_REQUEST);
    }

    @Test
    @DisplayName("ingest runs the pipeline over the corpus and reports counts")
    void ingestReportsCounts() {
        String body = client().post().uri("/api/ingest").retrieve().body(String.class);

        assertThat(body).contains("\"loaded\":");
        assertThat(body).contains("\"stored\":");
    }

    private void assertThatStatus(String uri, HttpStatus expected) {
        try {
            client().get().uri(uri).accept(MediaType.TEXT_EVENT_STREAM).retrieve().body(String.class);
            throw new AssertionError("expected " + expected);
        } catch (HttpClientErrorException e) {
            assertThat(e.getStatusCode().value()).isEqualTo(expected.value());
        }
    }
}
