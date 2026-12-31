package com.reasoncode.rag.api;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import com.reasoncode.rag.application.AnswerQuestion;
import com.reasoncode.rag.application.AnswerResult;
import com.reasoncode.rag.domain.Answer;

/**
 * GET /api/ask?q=... streams the validated answer as SSE: "token" events, then one "done" event.
 * The answer is validated in full before the first token is sent, so unvalidated text is never streamed.
 */
@RestController
public class AskController {

    static final int MAX_QUESTION_CHARS = 1000;
    private static final long SSE_TIMEOUT_MS = 60_000L;
    private static final Pattern WHITESPACE = Pattern.compile("\\s+");
    private static final Pattern SAFE_ROLE = Pattern.compile("[^A-Za-z0-9_-]");
    private static final Logger log = LoggerFactory.getLogger(AskController.class);

    private final AnswerQuestion answerQuestion;

    public AskController(AnswerQuestion answerQuestion) {
        this.answerQuestion = answerQuestion;
    }

    public record DoneEvent(String queryId, boolean refused, String reason, List<String> citations, String notice) {
    }

    @GetMapping(path = "/api/ask", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter ask(@RequestParam(name = "q", required = false) String q,
                          @RequestHeader(name = "X-User-Role", required = false) String role) {
        if (q == null || q.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Query parameter q is required.");
        }
        if (q.length() > MAX_QUESTION_CHARS) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Query parameter q must be at most " + MAX_QUESTION_CHARS + " characters.");
        }
        String safeRole = sanitizeRole(role);
        SseEmitter emitter = new SseEmitter(SSE_TIMEOUT_MS);
        Thread.startVirtualThread(() -> stream(q, safeRole, emitter));
        return emitter;
    }

    private void stream(String q, String role, SseEmitter emitter) {
        try {
            AnswerResult result = answerQuestion.answer(q, role);
            Answer answer = result.answer();
            for (String token : tokens(answer.text())) {
                emitter.send(SseEmitter.event().name("token").data(token));
            }
            emitter.send(SseEmitter.event().name("done").data(new DoneEvent(
                    result.queryId(), answer.refused(), answer.refusalReason(),
                    answer.citedChunkIds(), Answer.VERIFY_NOTICE)));
            emitter.complete();
        } catch (IOException | RuntimeException e) {
            // Log the exception type only: messages can echo input.
            log.warn("ask failed exception={}", e.getClass().getSimpleName());
            try {
                emitter.send(SseEmitter.event().name("error")
                        .data("The request could not be completed. " + Answer.VERIFY_NOTICE));
            } catch (IOException ignored) {
                // client already disconnected
            }
            emitter.complete();
        }
    }

    /** Word tokens with trailing spaces. Whitespace is normalised so each SSE data line is a single line. */
    static List<String> tokens(String text) {
        List<String> out = new ArrayList<>();
        String[] words = WHITESPACE.split(text.strip());
        for (int i = 0; i < words.length; i++) {
            out.add(i == words.length - 1 ? words[i] : words[i] + " ");
        }
        return out;
    }

    static String sanitizeRole(String role) {
        if (role == null || role.isBlank()) {
            return "anonymous";
        }
        String cleaned = SAFE_ROLE.matcher(role.strip()).replaceAll("");
        if (cleaned.isEmpty()) {
            return "anonymous";
        }
        return cleaned.length() > 32 ? cleaned.substring(0, 32) : cleaned;
    }
}
