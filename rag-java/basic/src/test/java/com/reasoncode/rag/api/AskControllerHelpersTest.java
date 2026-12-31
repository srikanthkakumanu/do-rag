package com.reasoncode.rag.api;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class AskControllerHelpersTest {

    @Test
    @DisplayName("tokens are single-line words, with a space after each except the last")
    void tokensAreSingleLine() {
        assertThat(AskController.tokens("a  b\n c")).containsExactly("a ", "b ", "c");
    }

    @Test
    @DisplayName("missing or blank role becomes anonymous")
    void missingRole() {
        assertThat(AskController.sanitizeRole(null)).isEqualTo("anonymous");
        assertThat(AskController.sanitizeRole("   ")).isEqualTo("anonymous");
    }

    @Test
    @DisplayName("role keeps only safe characters, so it cannot inject log lines")
    void roleIsSanitised() {
        assertThat(AskController.sanitizeRole("analyst\nquery_id=forged")).isEqualTo("analystquery_idforged");
    }

    @Test
    @DisplayName("role is capped at 32 characters")
    void roleLength() {
        assertThat(AskController.sanitizeRole("a".repeat(100))).hasSize(32);
    }
}
