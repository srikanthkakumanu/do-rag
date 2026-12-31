package com.reasoncode.rag.ingestion.chunk;

import java.util.ArrayList;
import java.util.List;

import org.springframework.stereotype.Component;

import com.reasoncode.rag.config.RagProperties;
import com.reasoncode.rag.domain.Chunk;
import com.reasoncode.rag.domain.Section;

// =====================================================================
// STAGE 4 of 5: CHUNK (adapter)
// Approximates tokens as 4 characters. Windows never cross a section
// boundary. Each cut prefers whitespace. Chunk IDs are docId + "#" + index,
// so they are stable while the document text is unchanged.
// =====================================================================
@Component
public class TokenBudgetChunker implements Chunker {

    static final int CHARS_PER_TOKEN = 4;

    private final int maxChars;
    private final int overlapChars;

    public TokenBudgetChunker(RagProperties properties) {
        this.maxChars = properties.chunking().maxTokens() * CHARS_PER_TOKEN;
        this.overlapChars = properties.chunking().overlapTokens() * CHARS_PER_TOKEN;
    }

    @Override
    public List<Chunk> chunk(List<Section> sections) {
        List<Chunk> out = new ArrayList<>();
        int index = 0;
        for (Section section : sections) {
            for (String piece : window(section.text(), maxChars, overlapChars)) {
                String docId = section.docId();
                out.add(new Chunk(docId + "#" + index, docId, section.contentHash(), section.headingPath(), piece));
                index++;
            }
        }
        return out;
    }

    /** Splits text into windows of at most maxChars, overlapping by overlapChars. Always makes progress. */
    static List<String> window(String input, int maxChars, int overlapChars) {
        List<String> out = new ArrayList<>();
        String text = input.strip();
        int n = text.length();
        int start = 0;
        while (start < n) {
            int end = Math.min(start + maxChars, n);
            if (end < n) {
                int cut = Math.max(text.lastIndexOf(' ', end), text.lastIndexOf('\n', end));
                if (cut > start + maxChars / 2) {
                    end = cut;
                }
            }
            String piece = text.substring(start, end).strip();
            if (!piece.isEmpty()) {
                out.add(piece);
            }
            if (end >= n) {
                break;
            }
            int next = end - overlapChars;
            if (next <= start) {
                next = end;
            }
            int space = text.indexOf(' ', next);
            start = (space >= 0 && space < end) ? space + 1 : next;
        }
        return out;
    }
}
