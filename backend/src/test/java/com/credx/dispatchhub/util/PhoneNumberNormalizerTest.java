package com.credx.dispatchhub.util;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Coverage for the H4 fix: RegisterRequest.phoneNumber now accepts common
 * human-typed formats, and this class is what normalizes them into strict
 * E.164 before persistence.
 */
class PhoneNumberNormalizerTest {

    @ParameterizedTest
    @CsvSource({
            "'(415) 555-2671', '+14155552671'",
            "'415-555-2671',   '+14155552671'",
            "'4155552671',     '+14155552671'",
            "'+14155552671',   '+14155552671'",
            "'1-415-555-2671', '+14155552671'",
            "'415.555.2671',   '+14155552671'"
    })
    void normalizesCommonHumanTypedFormats(String rawInput, String expected) {
        assertThat(PhoneNumberNormalizer.normalize(rawInput)).isEqualTo(expected);
    }

    @Test
    void preservesNonNorthAmericanNumbersWithExplicitCountryCode() {
        // UK number typed with its country code and a leading '+'.
        assertThat(PhoneNumberNormalizer.normalize("+44 20 7946 0958")).isEqualTo("+442079460958");
    }

    @Test
    void rejectsBlankInput() {
        assertThatThrownBy(() -> PhoneNumberNormalizer.normalize(""))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> PhoneNumberNormalizer.normalize(null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsInputThatCannotBeNormalizedIntoAValidNumber() {
        // Too short to be any real phone number, with no country code to help.
        assertThatThrownBy(() -> PhoneNumberNormalizer.normalize("123"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Could not parse");
    }
}
