package com.reasoncode.rag.application.audit;

import java.util.List;

/** One event per answer. Holds IDs and metadata only, never question or chunk text. */
public record AuditEvent(
        String queryId,
        String role,
        List<String> chunkIds,
        String modelId,
        String promptVersion,
        long latencyMs,
        boolean refused,
        String refusalReason) {

    public AuditEvent {
        chunkIds = List.copyOf(chunkIds);
    }
}
