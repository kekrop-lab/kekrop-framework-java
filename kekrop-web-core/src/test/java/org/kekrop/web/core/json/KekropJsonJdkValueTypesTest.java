package org.kekrop.web.core.json;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Currency;
import java.util.Date;
import java.util.Locale;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** Task #1070: the JDK value types {@link KekropJson} binds from text. */
class KekropJsonJdkValueTypesTest {

    private static final String ID = "123e4567-e89b-12d3-a456-426614174000";

    // Pins WEB-CORE-JSON-26.
    @Test
    @DisplayName(
            "UUID, URI, Locale, Currency and Date are read from a JSON string and written as one")
    void boundFromAndWrittenAsAString() {
        assertThat(read("\"" + ID + "\"", UUID.class)).isEqualTo(UUID.fromString(ID));
        assertThat(read("\"a/b\"", URI.class)).isEqualTo(URI.create("a/b"));
        assertThat(read("\"fr_FR\"", Locale.class)).isEqualTo(Locale.FRANCE);
        assertThat(read("\"EUR\"", Currency.class)).isEqualTo(Currency.getInstance("EUR"));
        assertThat(read("\"1970-01-01T00:00:01Z\"", Date.class)).isEqualTo(new Date(1000));
        for (Object value :
                new Object[] {
                    UUID.fromString(ID),
                    URI.create("a/b"),
                    Locale.FRANCE,
                    Currency.getInstance("EUR"),
                    new Date(1000)
                }) {
            assertThat(new String(KekropJson.writeValueAsBytes(value), StandardCharsets.UTF_8))
                    .startsWith("\"");
        }
    }

    // Pins WEB-CORE-JSON-26.
    @Test
    @DisplayName("URI and Locale are bound from a number or boolean too, and Date from an integer")
    void otherScalarSources() {
        assertThat(read("5", URI.class)).isEqualTo(URI.create("5"));
        assertThat(read("true", URI.class)).isEqualTo(URI.create("true"));
        assertThat(read("5", Locale.class)).isNotNull();
        assertThat(read("true", Locale.class)).isNotNull();
        assertThat(read("1000", Date.class)).isEqualTo(new Date(1000));
    }

    // Pins WEB-CORE-JSON-26, WEB-CORE-JSON-1.
    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            value = {
                "java.util.UUID|\"\"",
                "java.util.UUID|\"  \"",
                "java.util.UUID|\"abc\"",
                "java.util.Currency|\"\"",
                "java.util.Currency|\"  \"",
                "java.util.Currency|\"abc\"",
                "java.util.Date|\"\"",
                "java.util.Date|\"  \"",
                "java.util.Date|\"abc\""
            })
    @DisplayName(
            "an empty, blank or unreadable string never binds a UUID, Currency or Date, not even to null")
    void unreadableStringFails(@NotNull String type, @NotNull String json) throws Exception {
        Class<?> target = Class.forName(type);

        assertThatThrownBy(() -> read(json, target)).isInstanceOf(KekropJsonParseException.class);
    }

    private static <T> T read(@NotNull String json, @NotNull Class<T> type) {
        return KekropJson.readValue(json.getBytes(StandardCharsets.UTF_8), type);
    }
}
