package com.reasoncode.rag.ingestion.split;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.stereotype.Component;

import com.reasoncode.rag.domain.RawDocument;
import com.reasoncode.rag.domain.Section;

// =====================================================================
// STAGE 3 of 5: SPLIT (adapter)
// Starts a new section at every heading. The heading path ("H1 > H2") is kept
// as metadata. Text before the first heading gets an empty heading path.
// Empty sections are dropped.
// =====================================================================
@Component
public class MarkdownHeadingSplitter implements DocumentSplitter {

    private static final Pattern HEADING = Pattern.compile("^(#{1,6})\\s+(.+?)\\s*#*\\s*$");
    private static final int MAX_LEVEL = 6;

    @Override
    public List<Section> split(RawDocument document) {
        List<Section> sections = new ArrayList<>();
        String[] titles = new String[MAX_LEVEL + 1];
        StringBuilder body = new StringBuilder();
        String path = "";

        for (String line : document.text().split("\\R", -1)) {
            Matcher m = HEADING.matcher(line);
            if (m.matches()) {
                flush(sections, document, path, body);
                int level = m.group(1).length();
                titles[level] = m.group(2).strip();
                for (int i = level + 1; i <= MAX_LEVEL; i++) {
                    titles[i] = null;
                }
                path = buildPath(titles);
            } else {
                body.append(line).append('\n');
            }
        }
        flush(sections, document, path, body);
        return sections;
    }

    private static void flush(List<Section> sections, RawDocument doc, String path, StringBuilder body) {
        String text = body.toString().strip();
        body.setLength(0);
        if (!text.isEmpty()) {
            sections.add(new Section(doc.docId(), doc.contentHash(), path, text));
        }
    }

    private static String buildPath(String[] titles) {
        List<String> parts = new ArrayList<>();
        for (int i = 1; i <= MAX_LEVEL; i++) {
            if (titles[i] != null) {
                parts.add(titles[i]);
            }
        }
        return parts.stream().filter(Objects::nonNull).reduce((a, b) -> a + " > " + b).orElse("");
    }
}
