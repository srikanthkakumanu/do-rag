package com.reasoncode.rag.api;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import com.reasoncode.rag.application.IngestionBusyException;
import com.reasoncode.rag.application.IngestionPipeline;
import com.reasoncode.rag.application.IngestionReport;

@RestController
public class IngestController {

    private final IngestionPipeline pipeline;

    public IngestController(IngestionPipeline pipeline) {
        this.pipeline = pipeline;
    }

    @PostMapping("/api/ingest")
    public IngestionReport ingest() {
        try {
            return pipeline.run();
        } catch (IngestionBusyException e) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Ingestion is already running.");
        }
    }
}
