package com.reasoncode.rag.golden;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;

import tools.jackson.databind.ObjectMapper;

/**
 * Golden eval. Calls the REAL OpenAI and PostgreSQL services, so it is excluded from ./gradlew test.
 * Run with ./gradlew goldenEval. Keys come from .env, loaded by scripts/start.sh or your shell.
 */
@Tag("golden")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class GoldenEvalTest {

    private static final Path GOLDEN = Path.of("eval/golden.jsonl");

    @LocalServerPort
    int port;

    private final ObjectMapper json = new ObjectMapper();

    private RestClient client() {
        return RestClient.create("http://localhost:" + port);
    }

    @BeforeAll
    void ingestCorpus() {
        client().post().uri("/api/ingest").retrieve().body(String.class);
    }

    static List<Map<String, Object>> cases() throws IOException {
        ObjectMapper mapper = new ObjectMapper();
        List<Map<String, Object>> out = new ArrayList<>();
        for (String line : Files.readAllLines(GOLDEN)) {
            if (!line.isBlank()) {
                out.add(mapper.readValue(line, Map.class));
            }
        }
        return out;
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("cases")
    @DisplayName("golden question gets the expected source or a refusal")
    void answersAsExpected(Map<String, Object> c) throws IOException {
        String id = String.valueOf(c.get("id"));
        String question = String.valueOf(c.get("question"));
        String body = client().get().uri("/api/ask?q={q}", question)
                .accept(MediaType.TEXT_EVENT_STREAM)
                .retrieve()
                .body(String.class);
        Map<String, Object> done = doneEvent(body);

        if (Boolean.TRUE.equals(c.get("expected_refusal"))) {
            assertThat(done.get("refused")).as("%s should be refused", id).isEqualTo(true);
            return;
        }
        assertThat(done.get("refused")).as("%s should not be refused", id).isEqualTo(false);
        String expected = String.valueOf(c.get("expected_source")).replace(".md", "");
        List<?> citations = (List<?>) done.get("citations");
        assertThat(citations).as("%s citations", id)
                .anyMatch(cite -> String.valueOf(cite).startsWith(expected + "#"));
    }

    private Map<String, Object> doneEvent(String sseBody) throws IOException {
        String[] lines = sseBody.split("\\R");
        for (int i = 0; i < lines.length - 1; i++) {
            if (lines[i].equals("event:done")) {
                String data = lines[i + 1];
                return json.readValue(data.substring("data:".length()), Map.class);
            }
        }
        throw new AssertionError("no done event in response");
    }
}
