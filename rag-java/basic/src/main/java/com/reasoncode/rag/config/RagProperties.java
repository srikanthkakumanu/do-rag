package com.reasoncode.rag.config;

import java.nio.file.Path;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Non-secret settings for the RAG pipeline. API keys are never bound here:
 * Spring AI reads them from the environment through its own properties.
 */
@ConfigurationProperties(prefix = "rag")
public record RagProperties(
        @DefaultValue("data/corpus") Path corpusPath,
        @DefaultValue Retrieval retrieval,
        @DefaultValue Chunking chunking) {

    public RagProperties {
        if (corpusPath == null) {
            throw new IllegalArgumentException("rag.corpus-path must be set");
        }
        if (retrieval == null || chunking == null) {
            throw new IllegalArgumentException("rag.retrieval and rag.chunking must be set");
        }
    }

    public record Retrieval(@DefaultValue("4") int topK,
                            @DefaultValue("0.30") double similarityThreshold) {

        public Retrieval {
            if (topK < 1 || topK > 20) {
                throw new IllegalArgumentException("rag.retrieval.top-k must be between 1 and 20");
            }
            if (similarityThreshold < 0.0 || similarityThreshold > 1.0) {
                throw new IllegalArgumentException("rag.retrieval.similarity-threshold must be between 0 and 1");
            }
        }
    }

    public record Chunking(@DefaultValue("500") int maxTokens,
                           @DefaultValue("50") int overlapTokens) {

        public Chunking {
            if (maxTokens < 50) {
                throw new IllegalArgumentException("rag.chunking.max-tokens must be at least 50");
            }
            if (overlapTokens < 0 || overlapTokens >= maxTokens) {
                throw new IllegalArgumentException("rag.chunking.overlap-tokens must be >= 0 and below max-tokens");
            }
        }
    }
}
