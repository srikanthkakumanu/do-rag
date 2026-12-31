package com.reasoncode.rag.application;

public class IngestionBusyException extends RuntimeException {

    public IngestionBusyException() {
        super("Ingestion is already running");
    }
}
