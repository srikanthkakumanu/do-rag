package com.reasoncode.rag.domain;

import java.util.List;
import java.util.Objects;

/** The validated result of a question. Refused answers carry a fixed refusal text and a reason code. */
public record Answer(String text, List<String> citedChunkIds, boolean refused, String refusalReason) {

    public static final String VERIFY_NOTICE =
            "Decision support only, not policy. Verify against the source before acting.";

    public static final String REFUSAL_NO_CONTEXT =
            "The corpus does not cover this question. Ask about a card-network dispute rule or reason code.";

    public static final String REFUSAL_GENERIC =
            "I could not give a source-backed answer to this question.";

    public Answer {
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(citedChunkIds, "citedChunkIds");
        citedChunkIds = List.copyOf(citedChunkIds);
    }

    public static Answer refusal(String text, String reason) {
        return new Answer(text, List.of(), true, Objects.requireNonNull(reason, "reason"));
    }
}
