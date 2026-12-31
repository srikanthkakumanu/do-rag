package com.reasoncode.rag.application.audit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** Writes audit events to the AUDIT logger, which can be routed separately downstream. */
@Component
public class AuditLogger {

    private static final Logger AUDIT = LoggerFactory.getLogger("AUDIT");

    public void record(AuditEvent e) {
        AUDIT.info("query_id={} role={} chunk_ids={} model_id={} prompt_version={} latency_ms={} refusal={} refusal_reason={}",
                e.queryId(), e.role(), String.join(",", e.chunkIds()), e.modelId(), e.promptVersion(),
                e.latencyMs(), e.refused(), e.refusalReason());
    }
}
