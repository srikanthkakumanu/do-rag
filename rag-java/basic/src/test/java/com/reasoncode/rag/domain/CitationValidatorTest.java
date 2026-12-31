package com.reasoncode.rag.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Set;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.reasoncode.rag.domain.CitationValidator.Verdict;

class CitationValidatorTest {

    private static final Set<String> RETRIEVED = Set.of("visa-13-1#0", "visa-13-1#1");

    @Test
    @DisplayName("accepts an answer whose citations were all retrieved")
    void acceptsValidCitations() {
        Verdict v = CitationValidator.validate("Provide proof of delivery [cite:visa-13-1#0].", RETRIEVED);
        assertThat(v.accepted()).isTrue();
        assertThat(v.citedChunkIds()).containsExactly("visa-13-1#0");
    }

    @Test
    @DisplayName("rejects a citation to a chunk that was not retrieved")
    void rejectsUnknownCitation() {
        Verdict v = CitationValidator.validate("Claim [cite:other-rule#3].", RETRIEVED);
        assertThat(v.accepted()).isFalse();
        assertThat(v.reason()).isEqualTo("unknown_citation");
    }

    @Test
    @DisplayName("rejects an answer with no citations")
    void rejectsNoCitations() {
        Verdict v = CitationValidator.validate("Provide proof of delivery.", RETRIEVED);
        assertThat(v.accepted()).isFalse();
        assertThat(v.reason()).isEqualTo("no_citations");
    }

    @Test
    @DisplayName("rejects the model's NO_ANSWER reply")
    void rejectsModelDecline() {
        assertThat(CitationValidator.validate("NO_ANSWER", RETRIEVED).reason()).isEqualTo("model_declined");
    }

    @Test
    @DisplayName("rejects blank output")
    void rejectsBlank() {
        assertThat(CitationValidator.validate("   ", RETRIEVED).reason()).isEqualTo("empty_output");
        assertThat(CitationValidator.validate(null, RETRIEVED).reason()).isEqualTo("empty_output");
    }

    @Test
    @DisplayName("rejects output that is only citations, with no content")
    void rejectsOnlyCitations() {
        assertThat(CitationValidator.validate("[cite:visa-13-1#0]", RETRIEVED).reason()).isEqualTo("no_content");
    }
}
