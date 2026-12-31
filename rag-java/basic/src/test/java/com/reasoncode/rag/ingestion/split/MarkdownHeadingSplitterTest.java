package com.reasoncode.rag.ingestion.split;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.reasoncode.rag.domain.RawDocument;
import com.reasoncode.rag.domain.Section;

class MarkdownHeadingSplitterTest {

    private final MarkdownHeadingSplitter splitter = new MarkdownHeadingSplitter();

    @Test
    @DisplayName("each heading starts a section with its full heading path")
    void splitsByHeadingWithPath() {
        String text = """
                Intro line.

                # Visa 13.1

                Evidence text.

                ## Proof

                Proof details.

                # Mastercard
                Other rule.
                """;
        List<Section> sections = splitter.split(new RawDocument("doc", "hash", text));

        assertThat(sections).extracting(Section::headingPath)
                .containsExactly("", "Visa 13.1", "Visa 13.1 > Proof", "Mastercard");
        assertThat(sections.get(2).text()).isEqualTo("Proof details.");
        assertThat(sections.get(3).text()).isEqualTo("Other rule.");
    }

    @Test
    @DisplayName("sections carry the document id and content hash")
    void carriesDocIdAndHash() {
        List<Section> sections = splitter.split(new RawDocument("visa-13-1", "abc123", "# Title\nBody"));
        assertThat(sections).hasSize(1);
        assertThat(sections.get(0).docId()).isEqualTo("visa-13-1");
        assertThat(sections.get(0).contentHash()).isEqualTo("abc123");
    }

    @Test
    @DisplayName("headings with no body are dropped")
    void dropsEmptySections() {
        List<Section> sections = splitter.split(new RawDocument("doc", "h", "# A\n\n## B\nText"));
        assertThat(sections).extracting(Section::headingPath).containsExactly("A > B");
    }

    @Test
    @DisplayName("a deeper heading is reset when a shallower heading follows")
    void resetsDeeperLevels() {
        String text = "# A\n## B\n### C\nText C\n## D\nText D\n";
        List<Section> sections = splitter.split(new RawDocument("doc", "h", text));
        assertThat(sections).extracting(Section::headingPath).containsExactly("A > B > C", "A > D");
    }
}
