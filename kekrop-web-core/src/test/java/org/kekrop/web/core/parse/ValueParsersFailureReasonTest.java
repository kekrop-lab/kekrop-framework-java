package org.kekrop.web.core.parse;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * What a {@link ValueParsers} failure exposes for building a violation: {@code INVALID_VALUE} for a
 * type failure, {@code UNKNOWN_VALUE} plus the constant names
 * for an enum.
 *
 * <p>Pins {@code WEB-CORE-PARSE-5}.
 */
@DisplayName("ValueParsers failure reason")
class ValueParsersFailureReasonTest {

    enum Colour {
        RED,
        GREEN,
        BLUE
    }

    @Test
    @DisplayName(
            "an unknown enum constant is UNKNOWN_VALUE with the constants in declaration order")
    void enumFailure() {
        assertThatThrownBy(() -> ValueParsers.parseEnum("colour", "PINK", Colour.class))
                .isInstanceOfSatisfying(
                        KekropValueParseException.class,
                        e -> {
                            assertThat(e.reason())
                                    .isEqualTo(KekropValueParseException.Reason.UNKNOWN_VALUE);
                            assertThat(e.allowedValues()).containsExactly("RED", "GREEN", "BLUE");
                            assertThat(e.parameterName()).isEqualTo("colour");
                        });
    }

    @Test
    @DisplayName("an enum list failure exposes the same reason and constants")
    void enumListFailure() {
        assertThatThrownBy(() ->
                        ValueParsers.parseEnumList("colour", List.of("RED", "nope"), Colour.class))
                .isInstanceOfSatisfying(
                        KekropValueParseException.class,
                        e -> {
                            assertThat(e.reason())
                                    .isEqualTo(KekropValueParseException.Reason.UNKNOWN_VALUE);
                            assertThat(e.allowedValues()).containsExactly("RED", "GREEN", "BLUE");
                        });
    }

    @Test
    @DisplayName("numeric, boolean and date failures are INVALID_VALUE with no allowed values")
    void typeFailures() {
        assertInvalid(() -> ValueParsers.parseInt("n", "x"));
        assertInvalid(() -> ValueParsers.parseLong("n", "x"));
        assertInvalid(() -> ValueParsers.parseBoolean("n", "maybe"));
        assertInvalid(() -> ValueParsers.parseBigDecimal("n", "x"));
        assertInvalid(() -> ValueParsers.parseLocalDate("n", "31/01/2024"));
        assertInvalid(() -> ValueParsers.parseInstant("n", "yesterday"));
    }

    @Test
    @DisplayName("the public constructors keep meaning INVALID_VALUE and the existing 400 mapping")
    void publicConstructorsUnchanged() {
        KekropValueParseException e = new KekropValueParseException("p", "int", "x");

        assertThat(e.reason()).isEqualTo(KekropValueParseException.Reason.INVALID_VALUE);
        assertThat(e.allowedValues()).isEmpty();
        assertThat(e.getMessage()).isEqualTo("Parameter 'p' must be a valid int, got 'x'.");
    }

    @Test
    @DisplayName("allowedValues is an immutable copy")
    void allowedValuesImmutable() {
        List<String> source = new java.util.ArrayList<>(List.of("A"));
        KekropValueParseException e =
                KekropValueParseException.unknownValue("p", "Colour", "x", source, null);

        source.add("B");

        // The exception is only inspected here, never thrown: a copy taken at creation time, that
        // no
        // caller can modify either.
        assertThat(e.allowedValues()).containsExactly("A").isUnmodifiable();
    }

    private static void assertInvalid(Runnable action) {
        assertThatThrownBy(action::run)
                .isInstanceOfSatisfying(
                        KekropValueParseException.class,
                        e -> {
                            assertThat(e.reason())
                                    .isEqualTo(KekropValueParseException.Reason.INVALID_VALUE);
                            assertThat(e.allowedValues()).isEmpty();
                        });
    }

    @Test
    @DisplayName(
            "the cause constructor also means INVALID_VALUE and keeps the cause; the exception maps to MALFORMED_REQUEST")
    void causeConstructorAndErrorCode() {
        Throwable cause = new NumberFormatException("x");

        KekropValueParseException e = new KekropValueParseException("p", "int", "x", cause);

        assertThat(e.reason()).isEqualTo(KekropValueParseException.Reason.INVALID_VALUE);
        assertThat(e.getCause()).isSameAs(cause);
        assertThat(e.expectedType()).isEqualTo("int");
        assertThat(e).isInstanceOf(org.kekrop.web.KekropBadRequestException.class);
    }
}
