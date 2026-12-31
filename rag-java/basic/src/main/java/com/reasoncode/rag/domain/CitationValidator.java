package com.reasoncode.rag.domain;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Checks model output before it is shown. The model must cite chunks in the form [cite:chunk_id],
 * and every cited id must be one that retrieval returned. Pure Java, no framework imports.
 */
public final class CitationValidator {

    private static final Pattern CITATION = Pattern.compile("\\[cite:([A-Za-z0-9._\\-]+#\\d+)]");
    private static final String NO_ANSWER_MARKER = "NO_ANSWER";

    private CitationValidator() {
    }

    public record Verdict(boolean accepted, String reason, List<String> citedChunkIds) {

        public Verdict {
            citedChunkIds = List.copyOf(citedChunkIds);
        }
    }

    public static Verdict validate(String modelOutput, Set<String> retrievedChunkIds) {
        if (modelOutput == null || modelOutput.isBlank()) {
            return reject("empty_output");
        }
        if (modelOutput.contains(NO_ANSWER_MARKER)) {
            return reject("model_declined");
        }
        Set<String> cited = new LinkedHashSet<>();
        Matcher m = CITATION.matcher(modelOutput);
        while (m.find()) {
            cited.add(m.group(1));
        }
        if (cited.isEmpty()) {
            return reject("no_citations");
        }
        for (String id : cited) {
            if (!retrievedChunkIds.contains(id)) {
                return reject("unknown_citation");
            }
        }
        if (stripCitations(modelOutput).isBlank()) {
            return reject("no_content");
        }
        return new Verdict(true, "ok", new ArrayList<>(cited));
    }

    public static String stripCitations(String text) {
        return CITATION.matcher(text).replaceAll("").strip();
    }

    private static Verdict reject(String reason) {
        return new Verdict(false, reason, List.of());
    }
}
