package org.kekrop.web.core.parse;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Oracle for {@link ValueParsers}: every accepted type parses its own valid literal, and every
 * unparseable value throws {@link KekropValueParseException} naming the parameter and the expected
 * type — never a raw {@link RuntimeException} from the underlying JDK parser leaking through.
 *
 * <p>Pins {@code WEB-CORE-PARSE-1}, {@code WEB-CORE-PARSE-2}, {@code WEB-CORE-PARSE-4}.
 */
class ValueParsersTest {

    private enum Color {
        RED,
        GREEN,
        BLUE
    }

    @Test
    void parseStringReturnsTheRawValueUnchanged() {
        assertThat(ValueParsers.parseString("q", "hello world")).isEqualTo("hello world");
    }

    @Test
    void parseIntParsesAValidInt() {
        assertThat(ValueParsers.parseInt("page", "42")).isEqualTo(42);
    }

    @Test
    void parseIntRejectsANonIntWithParameterNameAndExpectedType() {
        assertThatThrownBy(() -> ValueParsers.parseInt("page", "not-a-number"))
                .isInstanceOf(KekropValueParseException.class)
                .satisfies(e -> {
                    KekropValueParseException ex = (KekropValueParseException) e;
                    assertThat(ex.parameterName()).isEqualTo("page");
                    assertThat(ex.expectedType()).isEqualTo("int");
                })
                .hasMessageContaining("page")
                .hasMessageContaining("not-a-number");
    }

    @Test
    void parseLongParsesAValidLong() {
        assertThat(ValueParsers.parseLong("id", "9000000000")).isEqualTo(9_000_000_000L);
    }

    @Test
    void parseLongRejectsANonLong() {
        assertThatThrownBy(() -> ValueParsers.parseLong("id", "abc"))
                .isInstanceOf(KekropValueParseException.class)
                .hasMessageContaining("id")
                .hasMessageContaining("abc");
    }

    @Test
    void parseBooleanAcceptsTrueAndFalseCaseInsensitively() {
        assertThat(ValueParsers.parseBoolean("active", "true")).isTrue();
        assertThat(ValueParsers.parseBoolean("active", "FALSE")).isFalse();
    }

    @Test
    void parseBooleanRejectsAnyOtherLiteral() {
        assertThatThrownBy(() -> ValueParsers.parseBoolean("active", "yes"))
                .isInstanceOf(KekropValueParseException.class)
                .hasMessageContaining("active")
                .hasMessageContaining("boolean");
    }

    @Test
    void parseBigDecimalParsesAValidLiteral() {
        assertThat(ValueParsers.parseBigDecimal("price", "19.99"))
                .isEqualByComparingTo(new BigDecimal("19.99"));
    }

    @Test
    void parseBigDecimalRejectsAnInvalidLiteral() {
        assertThatThrownBy(() -> ValueParsers.parseBigDecimal("price", "nineteen"))
                .isInstanceOf(KekropValueParseException.class)
                .hasMessageContaining("price")
                .hasMessageContaining("BigDecimal");
    }

    @Test
    void parseLocalDateParsesAnIsoDate() {
        assertThat(ValueParsers.parseLocalDate("from", "2024-01-31"))
                .isEqualTo(LocalDate.of(2024, 1, 31));
    }

    @Test
    void parseLocalDateRejectsANonIsoValue() {
        assertThatThrownBy(() -> ValueParsers.parseLocalDate("from", "31/01/2024"))
                .isInstanceOf(KekropValueParseException.class)
                .hasMessageContaining("from")
                .hasMessageContaining("LocalDate");
    }

    @Test
    void parseInstantParsesAnIsoInstant() {
        assertThat(ValueParsers.parseInstant("at", "2024-01-31T10:15:30Z"))
                .isEqualTo(Instant.parse("2024-01-31T10:15:30Z"));
    }

    @Test
    void parseInstantRejectsANonIsoValue() {
        assertThatThrownBy(() -> ValueParsers.parseInstant("at", "not-an-instant"))
                .isInstanceOf(KekropValueParseException.class)
                .hasMessageContaining("at")
                .hasMessageContaining("Instant");
    }

    @Test
    void parseEnumParsesAnExactConstantName() {
        assertThat(ValueParsers.parseEnum("color", "GREEN", Color.class)).isEqualTo(Color.GREEN);
    }

    @Test
    void parseEnumIsCaseSensitive() {
        assertThatThrownBy(() -> ValueParsers.parseEnum("color", "green", Color.class))
                .isInstanceOf(KekropValueParseException.class)
                .hasMessageContaining("color")
                .hasMessageContaining("Color");
    }

    @Test
    void parseEnumRejectsAnUnknownConstant() {
        assertThatThrownBy(() -> ValueParsers.parseEnum("color", "PURPLE", Color.class))
                .isInstanceOf(KekropValueParseException.class)
                .hasMessageContaining("color")
                .hasMessageContaining("PURPLE");
    }

    @Test
    void listVariantsParseEveryEntry() {
        assertThat(ValueParsers.parseStringList("tags", List.of("a", "b")))
                .containsExactly("a", "b");
        assertThat(ValueParsers.parseIntList("ids", List.of("1", "2", "3")))
                .containsExactly(1, 2, 3);
        assertThat(ValueParsers.parseLongList("ids", List.of("1", "2"))).containsExactly(1L, 2L);
        assertThat(ValueParsers.parseBooleanList("flags", List.of("true", "false")))
                .containsExactly(true, false);
        assertThat(ValueParsers.parseBigDecimalList("prices", List.of("1.5", "2.5")))
                .containsExactly(new BigDecimal("1.5"), new BigDecimal("2.5"));
        assertThat(ValueParsers.parseLocalDateList("dates", List.of("2024-01-01", "2024-02-01")))
                .containsExactly(LocalDate.of(2024, 1, 1), LocalDate.of(2024, 2, 1));
        assertThat(ValueParsers.parseInstantList("timestamps", List.of("2024-01-01T00:00:00Z")))
                .containsExactly(Instant.parse("2024-01-01T00:00:00Z"));
        assertThat(ValueParsers.parseEnumList("colors", List.of("RED", "BLUE"), Color.class))
                .containsExactly(Color.RED, Color.BLUE);
    }

    @Test
    void listVariantReportsWhicheverElementFailedToParse() {
        assertThatThrownBy(
                        () -> ValueParsers.parseIntList("ids", List.of("1", "not-a-number", "3")))
                .isInstanceOf(KekropValueParseException.class)
                .hasMessageContaining("ids")
                .hasMessageContaining("not-a-number");
    }

    @Test
    void parseIntRejectsANullParameterName() {
        //noinspection DataFlowIssue - intentional null argument for a fail-fast test
        assertThatThrownBy(() -> ValueParsers.parseInt(null, "1"))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("parameterName");
    }

    @Test
    void parseIntRejectsANullRawValue() {
        //noinspection DataFlowIssue - intentional null argument for a fail-fast test
        assertThatThrownBy(() -> ValueParsers.parseInt("page", null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("rawValue");
    }

    @Test
    void thePublicSurfaceIsOneEntryPointPerTypePlusItsListVariant() {
        java.util.Set<String> names = new java.util.TreeSet<>();
        for (java.lang.reflect.Method method : ValueParsers.class.getDeclaredMethods()) {
            if (java.lang.reflect.Modifier.isPublic(method.getModifiers())) {
                assertThat(java.lang.reflect.Modifier.isStatic(method.getModifiers())).isTrue();
                names.add(method.getName());
            }
        }

        assertThat(names)
                .containsExactlyInAnyOrder(
                        "parseString",
                        "parseInt",
                        "parseLong",
                        "parseBoolean",
                        "parseBigDecimal",
                        "parseLocalDate",
                        "parseInstant",
                        "parseEnum",
                        "parseStringList",
                        "parseIntList",
                        "parseLongList",
                        "parseBooleanList",
                        "parseBigDecimalList",
                        "parseLocalDateList",
                        "parseInstantList",
                        "parseEnumList",
                        "parseEnumByCode",
                        "parseEnumListByCode");
    }

    @Test
    void numbersAcceptWhatTheJdkAcceptsAndReportTheExpectedTypeName() {
        assertThat(ValueParsers.parseInt("n", "+7")).isEqualTo(7);
        assertThat(ValueParsers.parseInt("n", "-7")).isEqualTo(-7);
        assertThat(ValueParsers.parseLong("n", "-9000000000")).isEqualTo(-9_000_000_000L);
        assertThatThrownBy(() -> ValueParsers.parseInt("n", " 7"))
                .isInstanceOf(KekropValueParseException.class);
        assertThatThrownBy(() -> ValueParsers.parseInt("n", "2147483648"))
                .isInstanceOf(KekropValueParseException.class);
        assertThatThrownBy(() -> ValueParsers.parseLong("n", "x"))
                .isInstanceOfSatisfying(
                        KekropValueParseException.class,
                        e -> assertThat(e.expectedType()).isEqualTo("long"));
        assertThatThrownBy(() -> ValueParsers.parseBoolean("n", "1"))
                .isInstanceOf(KekropValueParseException.class);
        assertThatThrownBy(() -> ValueParsers.parseBoolean("n", ""))
                .isInstanceOf(KekropValueParseException.class);
    }

    @Test
    void everyMethodRejectsANullArgumentInAnyPositionWithANullPointerException() throws Exception {
        java.util.Map<String, String> validRaw =
                java.util.Map.of(
                        "String",
                        "x",
                        "Int",
                        "1",
                        "Long",
                        "1",
                        "Boolean",
                        "true",
                        "BigDecimal",
                        "1",
                        "LocalDate",
                        "2024-01-01",
                        "Instant",
                        "2024-01-01T00:00:00Z",
                        "Enum",
                        "MONDAY");
        int checked = 0;
        for (java.lang.reflect.Method method : ValueParsers.class.getDeclaredMethods()) {
            if (!java.lang.reflect.Modifier.isPublic(method.getModifiers())) {
                continue;
            }
            boolean list =
                    method.getName().endsWith("List") || method.getName().endsWith("ListByCode");
            String baseName =
                    method.getName().endsWith("ByCode")
                            ? method.getName()
                                    .substring(0, method.getName().length() - "ByCode".length())
                            : method.getName();
            String type = baseName.substring("parse".length(), baseName.length() - (list ? 4 : 0));
            Object raw = list ? List.of(validRaw.get(type)) : validRaw.get(type);
            String[] dayCodes =
                    java.util.Arrays.stream(java.time.DayOfWeek.values())
                            .map(Enum::name)
                            .toArray(String[]::new);
            Object[] valid =
                    switch (method.getParameterCount()) {
                        case 4 -> new Object[] {"p", raw, java.time.DayOfWeek.class, dayCodes};
                        case 3 -> new Object[] {"p", raw, java.time.DayOfWeek.class};
                        default -> new Object[] {"p", raw};
                    };
            for (int nulled = 0; nulled < valid.length; nulled++) {
                Object[] args = valid.clone();
                args[nulled] = null;
                assertThatThrownBy(() -> method.invoke(null, args))
                        .as("%s with argument %d null", method.getName(), nulled)
                        .isInstanceOf(java.lang.reflect.InvocationTargetException.class)
                        .hasCauseInstanceOf(NullPointerException.class);
                checked++;
            }
        }
        assertThat(checked).isEqualTo(14 * 2 + 2 * 3 + 2 * 4);
    }

    @Test
    void aListVariantReturnsAnEmptyListForEmptyInputAndStopsAtTheFirstFailingElement() {
        assertThat(ValueParsers.parseIntList("ids", List.of())).isEmpty();
        assertThatThrownBy(() -> ValueParsers.parseIntList("ids", List.of("1", "bad1", "bad2")))
                .isInstanceOf(KekropValueParseException.class)
                .hasMessageContaining("bad1")
                .hasMessageNotContaining("bad2");
        List<Integer> parsed = ValueParsers.parseIntList("ids", List.of("2", "1"));
        assertThat(parsed).containsExactly(2, 1);
    }
}
