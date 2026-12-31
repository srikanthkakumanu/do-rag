package com.reasoncode.rag.application;

/** Counts from one ingestion run. The fields are named after the pipeline stages. */
public record IngestionReport(int loaded, int split, int chunked, int stored, int skipped) {
}
