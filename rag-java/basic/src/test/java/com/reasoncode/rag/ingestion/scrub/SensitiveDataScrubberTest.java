package com.reasoncode.rag.ingestion.scrub;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class SensitiveDataScrubberTest {

    private final SensitiveDataScrubber scrubber = new SensitiveDataScrubber();

    @Test
    @DisplayName("network test PAN with spaces is redacted")
    void redactsPanWithSpaces() {
        assertThat(scrubber.scrub("Card 4111 1111 1111 1111 disputed"))
                .isEqualTo("Card [PAN_REDACTED] disputed");
    }

    @Test
    @DisplayName("network test PAN with dashes is redacted")
    void redactsPanWithDashes() {
        assertThat(scrubber.scrub("pan 4111-1111-1111-1111")).isEqualTo("pan [PAN_REDACTED]");
    }

    @Test
    @DisplayName("a 16-digit run that fails Luhn is not treated as a card number")
    void keepsNonLuhnDigits() {
        String text = "reference 4111111111111112 noted";
        assertThat(scrubber.scrub(text)).doesNotContain("[PAN_REDACTED]");
        assertThat(scrubber.scrub(text)).contains("4111111111111112");
    }

    @Test
    @DisplayName("CVV is redacted only next to a card keyword")
    void redactsCvvNearKeyword() {
        assertThat(scrubber.scrub("CVV 123 on the card")).isEqualTo("CVV [CVV_REDACTED] on the card");
        assertThat(scrubber.scrub("security code: 4567 entered")).isEqualTo("security code: [CVV_REDACTED] entered");
    }

    @Test
    @DisplayName("a three-digit number without a card keyword is kept")
    void keepsNumbersWithoutKeyword() {
        assertThat(scrubber.scrub("order 123 shipped")).isEqualTo("order 123 shipped");
    }

    @Test
    @DisplayName("labelled account numbers are redacted")
    void redactsLabelledAccount() {
        assertThat(scrubber.scrub("account number 12345678 is closed"))
                .isEqualTo("account number [ACCOUNT_REDACTED] is closed");
    }

    @Test
    @DisplayName("email addresses are redacted")
    void redactsEmail() {
        assertThat(scrubber.scrub("contact jane.doe@example.com today"))
                .isEqualTo("contact [EMAIL_REDACTED] today");
    }

    @Test
    @DisplayName("phone numbers are redacted")
    void redactsPhone() {
        assertThat(scrubber.scrub("call 555-123-4567 now")).isEqualTo("call [PHONE_REDACTED] now");
    }

    @Test
    @DisplayName("null and empty input return an empty string")
    void nullAndEmpty() {
        assertThat(scrubber.scrub(null)).isEmpty();
        assertThat(scrubber.scrub("")).isEmpty();
    }

    @Test
    @DisplayName("plain rule text is unchanged")
    void plainTextUnchanged() {
        String text = "Visa 13.1: provide proof of delivery within 20 days.";
        assertThat(scrubber.scrub(text)).isEqualTo(text);
    }
}
