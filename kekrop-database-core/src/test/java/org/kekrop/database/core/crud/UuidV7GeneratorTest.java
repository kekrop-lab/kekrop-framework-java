package org.kekrop.database.core.crud;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

// Pins DATABASE-CORE-EXTERNALID-4.
/**
 * Bucket-A contract oracle for {@link UuidV7Generator}: RFC 9562 §5.7's fixed nibble
 * positions (version {@code 7}, variant {@code 8|9|a|b}), the canonical lowercase hyphenated 36-char
 * string form, uniqueness across a real batch, and the RFC 9562 §6.2 "Monotonic Random" ordering
 * guarantee within a burst small enough to plausibly collide on the same millisecond.
 */
@DisplayName("UuidV7Generator contract")
class UuidV7GeneratorTest {

    private static final String UUID_V7_PATTERN =
            "^[0-9a-f]{8}-[0-9a-f]{4}-7[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$";

    @Test
    @DisplayName(
            "next() returns the canonical 36-char lowercase hyphenated form, with the version nibble "
                    + "fixed to 7 and the variant nibble one of 8/9/a/b (RFC 9562 §5.7)")
    void nextReturnsCanonicalFormWithFixedVersionAndVariantNibbles() {
        UuidV7Generator generator = new UuidV7Generator();

        String value = generator.next();

        assertThat(value).hasSize(36).matches(UUID_V7_PATTERN);
    }

    @Test
    @DisplayName("a burst of generated values are all distinct")
    void burstOfGeneratedValuesAreAllDistinct() {
        UuidV7Generator generator = new UuidV7Generator();
        Set<String> values = new HashSet<>();

        for (int i = 0; i < 10_000; i++) {
            values.add(generator.next());
        }

        assertThat(values).hasSize(10_000);
    }

    @Test
    @DisplayName(
            "a burst of generated values are all in strictly increasing lexicographic order — the "
                    + "RFC 9562 §6.2 \"Monotonic Random\" guarantee, exercised across whatever mix of "
                    + "same-millisecond and cross-millisecond calls a tight loop actually produces")
    void burstOfGeneratedValuesIsStrictlyIncreasing() {
        UuidV7Generator generator = new UuidV7Generator();
        List<String> values = new ArrayList<>();

        for (int i = 0; i < 10_000; i++) {
            values.add(generator.next());
        }

        for (int i = 1; i < values.size(); i++) {
            assertThat(values.get(i)).isGreaterThan(values.get(i - 1));
        }
    }

    @Test
    @DisplayName(
            "every value's canonical form matches the pattern across a real batch, not merely the "
                    + "first call")
    void everyValueInABatchMatchesTheCanonicalPattern() {
        UuidV7Generator generator = new UuidV7Generator();

        for (int i = 0; i < 500; i++) {
            assertThat(generator.next()).matches(UUID_V7_PATTERN);
        }
    }
}
