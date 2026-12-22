package org.kekrop.database;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.concurrent.atomic.AtomicReference;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

// Pins DATABASE-PATTERN-1, DATABASE-PATTERN-2, DATABASE-PATTERN-3.
/**
 * Bucket-A coverage for {@link LikePattern}: the wildcard escape and the "contains" pattern builder
 * ({@code DATABASE-PATTERN-1}, {@code DATABASE-PATTERN-2}) and the null refusal ({@code
 * DATABASE-PATTERN-3}). That the produced pattern matches literally on PostgreSQL is proven in {@code
 * LikeIgnoreCaseIT}.
 */
@DisplayName("LikePattern")
class LikePatternTest {

    // Pins DATABASE-PATTERN-1.
    @Test
    @DisplayName("escape prefixes a percent sign with a backslash")
    void escapePrefixesPercent() {
        assertThat(LikePattern.escape("50%")).isEqualTo("50\\%");
    }

    // Pins DATABASE-PATTERN-1.
    @Test
    @DisplayName("escape prefixes an underscore with a backslash")
    void escapePrefixesUnderscore() {
        assertThat(LikePattern.escape("a_b")).isEqualTo("a\\_b");
    }

    // Pins DATABASE-PATTERN-1.
    @Test
    @DisplayName("escape prefixes a backslash with a backslash")
    void escapePrefixesBackslash() {
        assertThat(LikePattern.escape("a\\b")).isEqualTo("a\\\\b");
    }

    // Pins DATABASE-PATTERN-1.
    @Test
    @DisplayName("escape prefixes every occurrence and leaves other characters unchanged")
    void escapeHandlesEveryOccurrenceAndLeavesOthers() {
        assertThat(LikePattern.escape("\\%_ Elf-1")).isEqualTo("\\\\\\%\\_ Elf-1");
    }

    // Pins DATABASE-PATTERN-1.
    @Test
    @DisplayName("escape of an empty string is an empty string")
    void escapeOfEmptyIsEmpty() {
        assertThat(LikePattern.escape("")).isEmpty();
    }

    // Pins DATABASE-PATTERN-1.
    @Test
    @DisplayName("escape of text with no wildcard returns it unchanged")
    void escapeLeavesPlainTextUnchanged() {
        assertThat(LikePattern.escape("elf")).isEqualTo("elf");
    }

    // Pins DATABASE-PATTERN-2.
    @Test
    @DisplayName("contains wraps the escaped text in percent signs")
    void containsWrapsEscapedText() {
        assertThat(LikePattern.contains("elf")).isEqualTo("%elf%");
        assertThat(LikePattern.contains("a%_\\")).isEqualTo("%a\\%\\_\\\\%");
    }

    // Pins DATABASE-PATTERN-2.
    @Test
    @DisplayName("contains of an empty string is %%")
    void containsOfEmptyIsTwoPercents() {
        assertThat(LikePattern.contains("")).isEqualTo("%%");
    }

    // Pins DATABASE-PATTERN-3.
    @Test
    @DisplayName("escape(null) is refused with KekropDatabaseException")
    void escapeNullIsRefused() {
        assertThatThrownBy(() -> LikePattern.escape(absentString()))
                .isInstanceOf(KekropDatabaseException.class);
    }

    // Pins DATABASE-PATTERN-3.
    @Test
    @DisplayName("contains(null) is refused with KekropDatabaseException")
    void containsNullIsRefused() {
        assertThatThrownBy(() -> LikePattern.contains(absentString()))
                .isInstanceOf(KekropDatabaseException.class);
    }

    // A null the data-flow inference cannot see as a literal: a literal null makes the inspection
    // report the
    // call as "always fails" (the contract this test pins), while the runtime value is still null.
    private static @Nullable String absentString() {
        return new AtomicReference<String>().get();
    }
}
