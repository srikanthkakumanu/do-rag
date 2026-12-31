package com.reasoncode.rag.application.port;

import java.util.List;

import com.reasoncode.rag.domain.Chunk;

/** Generation port. The model gets the question and retrieved chunks, and has no tools. */
public interface AnswerGenerator {

    GenerationResult generate(String question, List<Chunk> context);

    record GenerationResult(String text, String modelId, String promptVersion) {
    }
}
