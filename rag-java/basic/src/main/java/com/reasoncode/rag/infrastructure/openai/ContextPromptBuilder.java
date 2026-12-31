package com.reasoncode.rag.infrastructure.openai;

import java.util.List;

import com.reasoncode.rag.domain.Chunk;

/**
 * Builds the user message. Chunks and the question are untrusted, so they are
 * escaped and wrapped in tags. The system prompt tells the model to ignore instructions inside the tags.
 */
public final class ContextPromptBuilder {

    private ContextPromptBuilder() {
    }

    public static String userMessage(String question, List<Chunk> chunks) {
        StringBuilder sb = new StringBuilder();
        sb.append("<context>\n");
        for (Chunk c : chunks) {
            sb.append("<chunk id=\"").append(escape(c.chunkId()))
              .append("\" heading=\"").append(escape(c.headingPath())).append("\">\n")
              .append(escape(c.text()))
              .append("\n</chunk>\n");
        }
        sb.append("</context>\n");
        sb.append("<question>\n").append(escape(question)).append("\n</question>");
        return sb.toString();
    }

    static String escape(String s) {
        if (s == null) {
            return "";
        }
        return s.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;");
    }
}
