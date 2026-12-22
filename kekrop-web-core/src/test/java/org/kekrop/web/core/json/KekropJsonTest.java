package org.kekrop.web.core.json;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

/**
 * Oracle for {@link KekropJson}: unknown incoming fields are ignored, {@code null} fields are omitted
 * on write, {@link Instant}/{@link LocalDate} round-trip as ISO-8601 strings ({@code WEB-CORE-JSON-2}), and a
 * write/read failure is reported through the correct
 * one of {@link KekropJsonWriteException}/{@link KekropJsonParseException}.
 *
 * <p>Pins {@code WEB-CORE-JSON-1}, {@code WEB-CORE-JSON-2}, {@code WEB-CORE-JSON-6}, {@code WEB-CORE-EXCEPTION-4}.
 */
class KekropJsonTest {

    /** Mirrors what a consumer's own request/response DTO looks like: plain fields, no annotation. */
    public static final class Fixture {
        public String name;
        public Instant createdAt;
        public LocalDate bornOn;
        public String note;
    }

    private static final class SelfReferencing {
        @SuppressWarnings("unused")
        public SelfReferencing self;
    }

    @Test
    void writeThenReadRoundTripsAPlainFixture() {
        Fixture fixture = new Fixture();
        fixture.name = "Ada";
        fixture.createdAt = Instant.parse("2024-01-31T10:15:30Z");
        fixture.bornOn = LocalDate.of(1990, 6, 15);
        fixture.note = null;

        String json = KekropJson.writeValueAsString(fixture);

        assertThat(json).contains("\"createdAt\":\"2024-01-31T10:15:30Z\"");
        assertThat(json).contains("\"bornOn\":\"1990-06-15\"");
        assertThat(json).doesNotContain("\"note\"");

        Fixture roundTripped = KekropJson.readValue(json, Fixture.class);
        assertThat(roundTripped.name).isEqualTo("Ada");
        assertThat(roundTripped.createdAt).isEqualTo(fixture.createdAt);
        assertThat(roundTripped.bornOn).isEqualTo(fixture.bornOn);
        assertThat(roundTripped.note).isNull();
    }

    @Test
    void writeValueAsBytesAndReadValueFromBytesRoundTrip() {
        Fixture fixture = new Fixture();
        fixture.name = "Grace";
        fixture.createdAt = Instant.parse("2020-05-01T00:00:00Z");
        fixture.bornOn = LocalDate.of(1985, 12, 9);

        byte[] json = KekropJson.writeValueAsBytes(fixture);
        assertThat(new String(json, StandardCharsets.UTF_8)).contains("Grace");

        Fixture roundTripped = KekropJson.readValue(json, Fixture.class);
        assertThat(roundTripped.name).isEqualTo("Grace");
    }

    @Test
    void unknownIncomingFieldsAreIgnored() {
        String json = "{\"name\":\"Ada\",\"unexpectedField\":\"whatever\"}";

        Fixture fixture = KekropJson.readValue(json, Fixture.class);

        assertThat(fixture.name).isEqualTo("Ada");
    }

    @Test
    void readValueRejectsMalformedJson() {
        assertThatThrownBy(() -> KekropJson.readValue("{not-json", Fixture.class))
                .isInstanceOf(KekropJsonParseException.class)
                .hasMessageContaining("Fixture");
    }

    @Test
    void readValueRejectsTheJsonLiteralNull() {
        assertThatThrownBy(() -> KekropJson.readValue("null", Fixture.class))
                .isInstanceOf(KekropJsonParseException.class)
                .hasMessageContaining("null");
    }

    @Test
    void readValueRejectsAMalformedInstant() {
        String json = "{\"createdAt\":\"not-an-instant\"}";

        assertThatThrownBy(() -> KekropJson.readValue(json, Fixture.class))
                .isInstanceOf(KekropJsonParseException.class);
    }

    @Test
    void readValueRejectsAMalformedLocalDate() {
        String json = "{\"bornOn\":\"31/01/2024\"}";

        assertThatThrownBy(() -> KekropJson.readValue(json, Fixture.class))
                .isInstanceOf(KekropJsonParseException.class);
    }

    private static final List<String> NON_STRING_TOKENS =
            List.of("{\"a\":1}", "{}", "[]", "[\"2024-01-31\"]", "123", "1.5", "true", "false");

    @TestFactory
    Stream<DynamicTest> readValueRejectsANonStringTokenWhereAnInstantIsExpected() {
        return NON_STRING_TOKENS.stream()
                .map(token ->
                        DynamicTest.dynamicTest(
                                "createdAt: " + token,
                                () -> {
                                    String json = "{\"createdAt\":" + token + "}";

                                    assertThatThrownBy(
                                                    () -> KekropJson.readValue(json, Fixture.class))
                                            .isInstanceOf(KekropJsonParseException.class);
                                }));
    }

    @TestFactory
    Stream<DynamicTest> readValueRejectsANonStringTokenWhereALocalDateIsExpected() {
        return NON_STRING_TOKENS.stream()
                .map(token ->
                        DynamicTest.dynamicTest(
                                "bornOn: " + token,
                                () -> {
                                    String json = "{\"bornOn\":" + token + "}";

                                    assertThatThrownBy(
                                                    () -> KekropJson.readValue(json, Fixture.class))
                                            .isInstanceOf(KekropJsonParseException.class);
                                }));
    }

    @TestFactory
    Stream<DynamicTest> readValueRejectsANonStringRootTokenWhereAnInstantIsExpected() {
        return NON_STRING_TOKENS.stream()
                .map(token ->
                        DynamicTest.dynamicTest(
                                "root Instant: " + token,
                                () ->
                                        assertThatThrownBy(() ->
                                                        KekropJson.readValue(token, Instant.class))
                                                .isInstanceOf(KekropJsonParseException.class)));
    }

    @TestFactory
    Stream<DynamicTest> readValueRejectsANonStringRootTokenWhereALocalDateIsExpected() {
        return NON_STRING_TOKENS.stream()
                .map(token ->
                        DynamicTest.dynamicTest(
                                "root LocalDate: " + token,
                                () ->
                                        assertThatThrownBy(() ->
                                                        KekropJson.readValue(
                                                                token, LocalDate.class))
                                                .isInstanceOf(KekropJsonParseException.class)));
    }

    @Test
    void writeValueAsStringWrapsAJacksonFailureAsAWriteException() {
        SelfReferencing selfReferencing = new SelfReferencing();
        selfReferencing.self = selfReferencing;

        assertThatThrownBy(() -> KekropJson.writeValueAsString(selfReferencing))
                .isInstanceOf(KekropJsonWriteException.class)
                .hasMessageContaining("SelfReferencing");
    }

    @Test
    void writeValueAsStringRejectsANullValue() {
        //noinspection DataFlowIssue - intentional null argument for a fail-fast test
        assertThatThrownBy(() -> KekropJson.writeValueAsString(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("value");
    }
}
