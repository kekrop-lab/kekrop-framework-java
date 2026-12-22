package org.kekrop.web.core.json;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Scalars are read strictly, never coerced: a number only from a JSON number, a string only from a JSON string,
 * a boolean only from {@code true}/{@code false}; a fraction or an out-of-range integer never binds an integer
 * type. Each refusal is a {@link KekropJsonParseException}.
 *
 * <p>Pins {@code WEB-CORE-JSON-1}, {@code WEB-CORE-JSON-2}.
 */
@DisplayName("KekropJson strict scalar reading")
class KekropJsonStrictScalarsTest {

    public record Scalars(int n, long l, String s, boolean b, BigDecimal d) {}

    public record Boxed(
            Integer n,
            Long l,
            Boolean b,
            Short sh,
            Byte by,
            Double dbl,
            Float flt,
            BigInteger big,
            Character ch) {}

    public record Primitives(short sh, byte by, double dbl, float flt, char ch) {}

    public record IntList(List<Integer> values) {}

    public record StringList(List<String> values) {}

    private static void assertRefused(String json, Class<?> type) {
        assertThatThrownBy(() -> KekropJson.readValue(json, type))
                .as("%s read as %s", json, type.getSimpleName())
                .isInstanceOf(KekropJsonParseException.class);
    }

    private static void assertRefused(String json) {
        assertRefused(json, Scalars.class);
    }

    @Test
    @DisplayName("the oracle record reads true JSON types to the expected values")
    void readsTrueTypes() {
        Scalars value =
                KekropJson.readValue(
                        "{\"n\": 5, \"l\": 3000000000, \"s\": \"x\", \"b\": true, \"d\": 1.5}",
                        Scalars.class);

        assertThat(value.n()).isEqualTo(5);
        assertThat(value.l()).isEqualTo(3_000_000_000L);
        assertThat(value.s()).isEqualTo("x");
        assertThat(value.b()).isTrue();
        assertThat(value.d()).isEqualByComparingTo("1.5");
    }

    @Test
    @DisplayName("a JSON string never binds an int")
    void stringToInt() {
        assertRefused("{\"n\": \"5\"}");
    }

    @Test
    @DisplayName("a JSON decimal never binds an int, truncating or not")
    void decimalToInt() {
        assertRefused("{\"n\": 1.7}");
        assertRefused("{\"n\": 1.0}");
    }

    @Test
    @DisplayName("a JSON integer outside the int range never binds an int")
    void outOfRangeInt() {
        assertRefused("{\"n\": 3000000000}");
        assertRefused("{\"n\": -3000000000}");
    }

    @Test
    @DisplayName("a JSON string never binds a long")
    void stringToLong() {
        assertRefused("{\"l\": \"5\"}");
    }

    @Test
    @DisplayName("a JSON decimal never binds a long")
    void decimalToLong() {
        assertRefused("{\"l\": 1.5}");
        assertRefused("{\"l\": 2.0}");
    }

    @Test
    @DisplayName("a JSON integer outside the long range never binds a long")
    void outOfRangeLong() {
        assertRefused("{\"l\": 9223372036854775808}");
    }

    @Test
    @DisplayName("a JSON number never binds a String")
    void numberToString() {
        assertRefused("{\"s\": 5}");
        assertRefused("{\"s\": 1.5}");
    }

    @Test
    @DisplayName("a JSON boolean never binds a String")
    void booleanToString() {
        assertRefused("{\"s\": true}");
    }

    @Test
    @DisplayName("a JSON string never binds a boolean")
    void stringToBoolean() {
        assertRefused("{\"b\": \"true\"}");
        assertRefused("{\"b\": \"false\"}");
    }

    @Test
    @DisplayName("a JSON number never binds a boolean")
    void numberToBoolean() {
        assertRefused("{\"b\": 1}");
        assertRefused("{\"b\": 0}");
    }

    @Test
    @DisplayName("a JSON string never binds a BigDecimal")
    void stringToBigDecimal() {
        assertRefused("{\"d\": \"1.5\"}");
    }

    @Test
    @DisplayName("a JSON integer binds a BigDecimal")
    void integerToBigDecimal() {
        Scalars value = KekropJson.readValue("{\"d\": 7}", Scalars.class);

        assertThat(value.d()).isEqualByComparingTo("7");
    }

    @Test
    @DisplayName("an array or an object never binds a scalar")
    void containersToScalars() {
        assertRefused("{\"n\": []}");
        assertRefused("{\"n\": {}}");
        assertRefused("{\"s\": []}");
        assertRefused("{\"s\": {}}");
    }

    @Test
    @DisplayName("boxed targets read true JSON types, JSON null stays null")
    void boxedReadsTrueTypes() {
        Boxed value =
                KekropJson.readValue(
                        "{\"n\": 5, \"l\": 3000000000, \"b\": false, \"sh\": 7, \"by\": 8,"
                                + " \"dbl\": 2, \"flt\": 1.5, \"big\": 12345678901234567890, \"ch\": \"c\"}",
                        Boxed.class);

        assertThat(value.n()).isEqualTo(5);
        assertThat(value.l()).isEqualTo(3_000_000_000L);
        assertThat(value.b()).isFalse();
        assertThat(value.sh()).isEqualTo((short) 7);
        assertThat(value.by()).isEqualTo((byte) 8);
        assertThat(value.dbl()).isEqualTo(2.0);
        assertThat(value.flt()).isEqualTo(1.5f);
        assertThat(value.big()).isEqualTo(new BigInteger("12345678901234567890"));
        assertThat(value.ch()).isEqualTo('c');
        assertThat(
                        KekropJson.readValue(
                                        "{\"n\": null, \"b\": null, \"ch\": null}", Boxed.class)
                                .n())
                .isNull();
    }

    @Test
    @DisplayName("every boxed target refuses a coercible value of the wrong JSON type")
    void boxedRefusesCoercion() {
        List<String> bodies =
                List.of(
                        "{\"n\": \"5\"}",
                        "{\"n\": 1.7}",
                        "{\"l\": \"5\"}",
                        "{\"l\": 1.5}",
                        "{\"b\": \"true\"}",
                        "{\"b\": 1}",
                        "{\"sh\": \"5\"}",
                        "{\"sh\": 1.5}",
                        "{\"sh\": 40000}",
                        "{\"by\": \"5\"}",
                        "{\"by\": 128}",
                        "{\"by\": 1.5}",
                        "{\"dbl\": \"1.5\"}",
                        "{\"dbl\": true}",
                        "{\"flt\": \"1.5\"}",
                        "{\"flt\": true}",
                        "{\"big\": \"5\"}",
                        "{\"big\": 1.0}",
                        "{\"big\": 1.5}",
                        "{\"ch\": 5}",
                        "{\"ch\": true}",
                        "{\"ch\": \"ab\"}");

        for (String json : bodies) {
            assertRefused(json, Boxed.class);
        }
    }

    @Test
    @DisplayName("every primitive target refuses a coercible value of the wrong JSON type")
    void primitivesRefuseCoercion() {
        List<String> bodies =
                List.of(
                        "{\"sh\": \"5\"}",
                        "{\"sh\": 1.5}",
                        "{\"sh\": 32768}",
                        "{\"sh\": -32769}",
                        "{\"by\": \"5\"}",
                        "{\"by\": 128}",
                        "{\"by\": -129}",
                        "{\"dbl\": \"1.5\"}",
                        "{\"dbl\": false}",
                        "{\"flt\": \"1.5\"}",
                        "{\"ch\": 65}",
                        "{\"ch\": false}",
                        "{\"ch\": \"\"}",
                        "{\"ch\": \"ab\"}");

        for (String json : bodies) {
            assertRefused(json, Primitives.class);
        }
    }

    @Test
    @DisplayName("primitive targets read true JSON types at their range edges")
    void primitivesReadRangeEdges() {
        Primitives value =
                KekropJson.readValue(
                        "{\"sh\": 32767, \"by\": -128, \"dbl\": 3, \"flt\": 2.5, \"ch\": \"z\"}",
                        Primitives.class);

        assertThat(value.sh()).isEqualTo((short) 32767);
        assertThat(value.by()).isEqualTo((byte) -128);
        assertThat(value.dbl()).isEqualTo(3.0);
        assertThat(value.flt()).isEqualTo(2.5f);
        assertThat(value.ch()).isEqualTo('z');
    }

    @Test
    @DisplayName("a list element is read as strictly as a member")
    void listElementsAreStrict() {
        assertThat(KekropJson.readValue("{\"values\": [1, 2]}", IntList.class).values())
                .containsExactly(1, 2);
        assertRefused("{\"values\": [1, \"2\"]}", IntList.class);
        assertRefused("{\"values\": [1.5]}", IntList.class);
        assertRefused("{\"values\": [\"a\", 2]}", StringList.class);
        assertRefused("{\"values\": [true]}", StringList.class);
    }

    @Test
    @DisplayName("a scalar read directly, outside any object, is strict too")
    void directScalarRead() {
        assertThat(KekropJson.readValue("5", Integer.class)).isEqualTo(5);
        assertRefused("\"5\"", Integer.class);
        assertRefused("5", String.class);
        assertRefused("\"true\"", Boolean.class);
    }

    @Test
    @DisplayName("unknown properties are still ignored and JSON null still binds null")
    void unchangedHandling() {
        Scalars value =
                KekropJson.readValue("{\"s\": null, \"extra\": 1, \"n\": 4}", Scalars.class);

        assertThat(value.s()).isNull();
        assertThat(value.n()).isEqualTo(4);
    }
}
