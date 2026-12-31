package com.reasoncode.rag.ingestion.scrub;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class LuhnCheckTest {

    @Test
    @DisplayName("network test PAN passes the Luhn check")
    void testPanIsValid() {
        assertThat(LuhnCheck.isValid("4111111111111111")).isTrue();
    }

    @Test
    @DisplayName("a digit changed from the test PAN fails the Luhn check")
    void changedDigitIsInvalid() {
        assertThat(LuhnCheck.isValid("4111111111111112")).isFalse();
    }

    @Test
    @DisplayName("runs outside 13 to 19 digits are never card numbers")
    void lengthBounds() {
        assertThat(LuhnCheck.isValid("411111111111")).isFalse();
        assertThat(LuhnCheck.isValid("41111111111111111111")).isFalse();
    }

    @Test
    @DisplayName("null and non-digit input are rejected")
    void nullAndNonDigits() {
        assertThat(LuhnCheck.isValid(null)).isFalse();
        assertThat(LuhnCheck.isValid("4111x11111111111")).isFalse();
    }
}
