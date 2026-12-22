package org.kekrop.web.core.json;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * An empty or blank JSON string never binds a number or a boolean, not even as {@code 0}, {@code false} or
 * {@code null}; a {@code String} still reads it as an empty string.
 *
 * <p>Pins {@code WEB-CORE-JSON-1}, {@code WEB-CORE-JSON-2}.
 */
@DisplayName("KekropJson empty-string handling for scalars")
class KekropJsonStrictEmptyStringTest {

    public record Primitive(int n, long l, boolean b, double dbl, float flt) {}

    public record Boxed(Integer n, Long l, Boolean b, Double dbl, BigDecimal d, BigInteger big) {}

    public record Text(String s) {}

    @Test
    @DisplayName("an empty or blank string is refused for every number and boolean target")
    void emptyAndBlankAreRefused() {
        for (String empty : List.of("\"\"", "\" \"")) {
            for (String member : List.of("n", "l", "b", "dbl", "flt")) {
                assertRefused("{\"" + member + "\": " + empty + "}", Primitive.class);
            }
            for (String member : List.of("n", "l", "b", "dbl", "d", "big")) {
                assertRefused("{\"" + member + "\": " + empty + "}", Boxed.class);
            }
        }
    }

    @Test
    @DisplayName("a String still reads an empty string")
    void stringReadsEmpty() {
        assertThat(KekropJson.readValue("{\"s\": \"\"}", Text.class).s()).isEmpty();
    }

    private static void assertRefused(String json, Class<?> type) {
        assertThatThrownBy(() -> KekropJson.readValue(json, type))
                .as("%s read as %s", json, type.getSimpleName())
                .isInstanceOf(KekropJsonParseException.class);
    }
}
