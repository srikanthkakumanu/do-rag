package com.reasoncode.rag.infrastructure.openai;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;

import com.reasoncode.rag.application.port.AnswerGenerator;
import com.reasoncode.rag.domain.Chunk;

/**
 * Chat adapter. The system prompt is versioned in prompts/answer_v1.st. The model id comes
 * from configuration and is never hardcoded. The model has no tools.
 */
@Component
public class OpenAiAnswerGenerator implements AnswerGenerator {

    public static final String PROMPT_VERSION = "answer_v1";

    private final ChatClient chatClient;
    private final String systemPrompt;
    private final String modelId;

    public OpenAiAnswerGenerator(ChatClient.Builder builder,
                                 @Value("classpath:prompts/answer_v1.st") Resource prompt,
                                 @Value("${spring.ai.openai.chat.options.model}") String modelId) throws IOException {
        this.chatClient = builder.build();
        this.systemPrompt = prompt.getContentAsString(StandardCharsets.UTF_8);
        this.modelId = modelId;
    }

    @Override
    public GenerationResult generate(String question, List<Chunk> context) {
        String text = chatClient.prompt()
                .system(systemPrompt)
                .user(ContextPromptBuilder.userMessage(question, context))
                .call()
                .content();
        return new GenerationResult(text == null ? "" : text, modelId, PROMPT_VERSION);
    }
}
