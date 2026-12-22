package org.kekrop.database;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

// Pins DATABASE-TYPE-1, DATABASE-TYPE-3, DATABASE-TYPE-4, DATABASE-TYPE-5, DATABASE-TYPE-6,
// DATABASE-TYPE-7,
// DATABASE-TYPE-8, DATABASE-TYPE-15, DATABASE-TYPE-18, DATABASE-TYPE-21, DATABASE-TYPE-22.
/**
 * Pins the {@link ColumnType} contract table from the contract, widened by
 * with the {@link ColumnType#ENUM} constant: the closed 9-type set, its parameter
 * applicability, the framework's own parameter defaults, and the strict 1:1 Java-type correspondence —
 * with {@code ENUM}'s own deliberate exception to that correspondence (its own section below).
 */
class ColumnTypeTest {

    @Test
    void closedSetHasExactlyTwelveTypes() {
        assertThat(ColumnType.values())
                .containsExactly(
                        ColumnType.STRING,
                        ColumnType.TEXT,
                        ColumnType.INT,
                        ColumnType.LONG,
                        ColumnType.BOOL,
                        ColumnType.DECIMAL,
                        ColumnType.TIMESTAMP,
                        ColumnType.DATE,
                        ColumnType.ENUM,
                        ColumnType.JSONB,
                        ColumnType.UUID,
                        ColumnType.BYTES);
    }

    // Pins DATABASE-TYPE-3, DATABASE-TYPE-4, DATABASE-TYPE-6, DATABASE-TYPE-21, DATABASE-TYPE-22.
    @Test
    void bytesAcceptsALengthWithDefaultMinusOneAndMapsToByteArrayAlone() {
        assertThat(ColumnType.BYTES.parameterKind()).isEqualTo(ColumnType.ParameterKind.LENGTH);
        assertThat(ColumnType.BYTES.supportsLength()).isTrue();
        assertThat(ColumnType.BYTES.supportsPrecisionScale()).isFalse();
        assertThat(ColumnType.BYTES.defaultLength()).isEqualTo(-1);
        assertThat(ColumnType.BYTES.javaTypes()).containsExactly(byte[].class);
        assertThat(ColumnType.BYTES.accepts(byte[].class)).isTrue();
        assertThat(ColumnType.BYTES.accepts(Byte[].class)).isFalse();
        assertThat(ColumnType.BYTES.accepts(String.class)).isFalse();
        assertThat(ColumnType.BYTES.accepts(Object.class)).isFalse();
        assertThat(ColumnType.STRING.accepts(byte[].class)).isFalse();
        assertThat(ColumnType.TEXT.accepts(byte[].class)).isFalse();
        assertThat(ColumnType.JSONB.accepts(byte[].class)).isFalse();
    }

    // Pins DATABASE-TYPE-3, DATABASE-TYPE-5, DATABASE-TYPE-21.
    @Test
    void bytesRefusesPrecisionAndScaleDefaults() {
        assertThatThrownBy(ColumnType.BYTES::defaultPrecision)
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("BYTES");
        assertThatThrownBy(ColumnType.BYTES::defaultScale)
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("BYTES");
    }

    // Pins DATABASE-TYPE-3, DATABASE-TYPE-6, DATABASE-TYPE-18.
    @Test
    void uuidAcceptsNoParametersAndMapsToJavaUtilUuidAlone() {
        assertThat(ColumnType.UUID.parameterKind()).isEqualTo(ColumnType.ParameterKind.NONE);
        assertThat(ColumnType.UUID.supportsLength()).isFalse();
        assertThat(ColumnType.UUID.supportsPrecisionScale()).isFalse();
        assertThat(ColumnType.UUID.javaTypes()).containsExactly(java.util.UUID.class);
        assertThat(ColumnType.UUID.accepts(java.util.UUID.class)).isTrue();
        assertThat(ColumnType.UUID.accepts(String.class)).isFalse();
        assertThat(ColumnType.UUID.accepts(Object.class)).isFalse();
        assertThat(ColumnType.STRING.accepts(java.util.UUID.class)).isFalse();
        assertThat(ColumnType.TEXT.accepts(java.util.UUID.class)).isFalse();
    }

    // Pins DATABASE-TYPE-15.
    @Test
    void jsonbAcceptsNoParametersAndMapsToStringAlone() {
        assertThat(ColumnType.JSONB.parameterKind()).isEqualTo(ColumnType.ParameterKind.NONE);
        assertThat(ColumnType.JSONB.supportsLength()).isFalse();
        assertThat(ColumnType.JSONB.supportsPrecisionScale()).isFalse();
        assertThat(ColumnType.JSONB.javaTypes()).containsExactly(String.class);
        assertThat(ColumnType.JSONB.accepts(String.class)).isTrue();
        assertThat(ColumnType.JSONB.accepts(Integer.class)).isFalse();
        assertThat(ColumnType.JSONB.accepts(Object.class)).isFalse();
        assertThat(ColumnType.JSONB.accepts(java.util.Map.class)).isFalse();
    }

    @Test
    void stringSupportsLengthWithFrameworkDefault255() {
        assertThat(ColumnType.STRING.parameterKind()).isEqualTo(ColumnType.ParameterKind.LENGTH);
        assertThat(ColumnType.STRING.supportsLength()).isTrue();
        assertThat(ColumnType.STRING.supportsPrecisionScale()).isFalse();
        assertThat(ColumnType.STRING.defaultLength()).isEqualTo(255);
        assertThat(ColumnType.STRING.javaTypes()).containsExactly(String.class);
        assertThat(ColumnType.STRING.accepts(String.class)).isTrue();
        assertThat(ColumnType.STRING.accepts(Integer.class)).isFalse();
    }

    @Test
    void textAcceptsNoParametersAndMapsToString() {
        assertThat(ColumnType.TEXT.parameterKind()).isEqualTo(ColumnType.ParameterKind.NONE);
        assertThat(ColumnType.TEXT.supportsLength()).isFalse();
        assertThat(ColumnType.TEXT.supportsPrecisionScale()).isFalse();
        assertThat(ColumnType.TEXT.javaTypes()).containsExactly(String.class);
        assertThat(ColumnType.TEXT.accepts(String.class)).isTrue();
    }

    @Test
    void intMapsToPrimitiveAndBoxedInteger() {
        assertThat(ColumnType.INT.parameterKind()).isEqualTo(ColumnType.ParameterKind.NONE);
        assertThat(ColumnType.INT.javaTypes()).containsExactly(int.class, Integer.class);
        assertThat(ColumnType.INT.accepts(int.class)).isTrue();
        assertThat(ColumnType.INT.accepts(Integer.class)).isTrue();
        assertThat(ColumnType.INT.accepts(long.class)).isFalse();
    }

    @Test
    void longMapsToPrimitiveAndBoxedLong() {
        assertThat(ColumnType.LONG.parameterKind()).isEqualTo(ColumnType.ParameterKind.NONE);
        assertThat(ColumnType.LONG.javaTypes()).containsExactly(long.class, Long.class);
        assertThat(ColumnType.LONG.accepts(long.class)).isTrue();
        assertThat(ColumnType.LONG.accepts(Long.class)).isTrue();
        assertThat(ColumnType.LONG.accepts(int.class)).isFalse();
    }

    @Test
    void boolMapsToPrimitiveAndBoxedBoolean() {
        assertThat(ColumnType.BOOL.parameterKind()).isEqualTo(ColumnType.ParameterKind.NONE);
        assertThat(ColumnType.BOOL.javaTypes()).containsExactly(boolean.class, Boolean.class);
        assertThat(ColumnType.BOOL.accepts(boolean.class)).isTrue();
        assertThat(ColumnType.BOOL.accepts(Boolean.class)).isTrue();
        assertThat(ColumnType.BOOL.accepts(int.class)).isFalse();
    }

    @Test
    void decimalSupportsPrecisionScaleWithFrameworkDefaults19And4() {
        assertThat(ColumnType.DECIMAL.parameterKind())
                .isEqualTo(ColumnType.ParameterKind.PRECISION_SCALE);
        assertThat(ColumnType.DECIMAL.supportsLength()).isFalse();
        assertThat(ColumnType.DECIMAL.supportsPrecisionScale()).isTrue();
        assertThat(ColumnType.DECIMAL.defaultPrecision()).isEqualTo(19);
        assertThat(ColumnType.DECIMAL.defaultScale()).isEqualTo(4);
        assertThat(ColumnType.DECIMAL.javaTypes()).containsExactly(BigDecimal.class);
        assertThat(ColumnType.DECIMAL.accepts(BigDecimal.class)).isTrue();
        assertThat(ColumnType.DECIMAL.accepts(Double.class)).isFalse();
    }

    @Test
    void timestampMapsToInstantOnly() {
        assertThat(ColumnType.TIMESTAMP.parameterKind()).isEqualTo(ColumnType.ParameterKind.NONE);
        assertThat(ColumnType.TIMESTAMP.javaTypes()).containsExactly(Instant.class);
        assertThat(ColumnType.TIMESTAMP.accepts(Instant.class)).isTrue();
        assertThat(ColumnType.TIMESTAMP.accepts(LocalDate.class)).isFalse();
    }

    @Test
    void dateMapsToLocalDateOnly() {
        assertThat(ColumnType.DATE.parameterKind()).isEqualTo(ColumnType.ParameterKind.NONE);
        assertThat(ColumnType.DATE.javaTypes()).containsExactly(LocalDate.class);
        assertThat(ColumnType.DATE.accepts(LocalDate.class)).isTrue();
        assertThat(ColumnType.DATE.accepts(Instant.class)).isFalse();
    }

    @Test
    void enumSupportsLengthWithTheSameFrameworkDefault255AsString() {
        assertThat(ColumnType.ENUM.parameterKind()).isEqualTo(ColumnType.ParameterKind.LENGTH);
        assertThat(ColumnType.ENUM.supportsLength()).isTrue();
        assertThat(ColumnType.ENUM.supportsPrecisionScale()).isFalse();
        assertThat(ColumnType.ENUM.defaultLength()).isEqualTo(255);
    }

    private enum SampleEnum {
        A,
        B
    }

    private enum AnotherSampleEnum {
        X,
        Y,
        Z
    }

    @Test
    @DisplayName(
            "ENUM.javaTypes() is deliberately empty — its accepted set is open and "
                    + "not enumerable as a fixed list, unlike every other constant's strict 1:1 correspondence")
    void enumJavaTypesIsDeliberatelyEmpty() {
        assertThat(ColumnType.ENUM.javaTypes()).isEmpty();
    }

    @Test
    @DisplayName(
            "ENUM.accepts(Class) accepts any enum type — special-cased instead of "
                    + "consulting the (empty) javaTypes() list")
    void enumAcceptsAnyEnumType() {
        assertThat(ColumnType.ENUM.accepts(SampleEnum.class)).isTrue();
        assertThat(ColumnType.ENUM.accepts(AnotherSampleEnum.class)).isTrue();
    }

    @Test
    @DisplayName("ENUM.accepts(Class) rejects a non-enum type")
    void enumRejectsNonEnumTypes() {
        assertThat(ColumnType.ENUM.accepts(String.class)).isFalse();
        assertThat(ColumnType.ENUM.accepts(Integer.class)).isFalse();
    }

    /** A constant carrying a constant-specific class body (an overridden method) — a legitimate,
     * common Java shape whose own {@code getClass()} is a compiler-synthesized anonymous subclass of
     * this enum, not this enum class itself. */
    private enum EnumWithConstantSpecificBody {
        PLAIN,
        WITH_BODY {
            @Override
            String describe() {
                return "custom";
            }
        };

        String describe() {
            return "default";
        }
    }

    @Test
    @DisplayName(
            "ENUM.accepts(Class) accepts a constant-specific class body's own anonymous subclass "
                    + " — Class#isEnum() is false for it by that method's own contract, "
                    + "even though the value genuinely instanceof Enum")
    void enumAcceptsAConstantSpecificClassBodySubclass() {
        Class<?> plainClass = EnumWithConstantSpecificBody.PLAIN.getClass();
        Class<?> withBodyClass = EnumWithConstantSpecificBody.WITH_BODY.getClass();

        // Sanity on the fixture itself: WITH_BODY's own class must genuinely differ from the plain
        // enum
        // class and must genuinely fail isEnum(), or this test would not exercise the gap at all.
        assertThat(plainClass).isEqualTo(EnumWithConstantSpecificBody.class);
        assertThat(withBodyClass).isNotEqualTo(EnumWithConstantSpecificBody.class);
        assertThat(withBodyClass.isEnum()).isFalse();

        assertThat(ColumnType.ENUM.accepts(plainClass)).isTrue();
        assertThat(ColumnType.ENUM.accepts(withBodyClass)).isTrue();

        // describe() is itself part of what makes this a constant-specific class body, not a
        // leftover:
        // WITH_BODY's own anonymous override must actually run, proving the polymorphism is real
        // and not
        // merely a class shape the compiler happened to accept.
        assertThat(EnumWithConstantSpecificBody.WITH_BODY.describe()).isEqualTo("custom");
    }

    @Test
    void defaultLengthRejectsTypesWithoutLengthParameter() {
        assertThatThrownBy(ColumnType.INT::defaultLength)
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("INT")
                .hasMessageContaining("length");
        assertThatThrownBy(ColumnType.DECIMAL::defaultLength)
                .isInstanceOf(KekropDatabaseException.class);
    }

    @Test
    void defaultPrecisionAndScaleRejectTypesWithoutPrecisionScaleParameters() {
        assertThatThrownBy(ColumnType.STRING::defaultPrecision)
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("STRING")
                .hasMessageContaining("precision");
        assertThatThrownBy(ColumnType.STRING::defaultScale)
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("STRING")
                .hasMessageContaining("scale");
    }

    @Test
    void defaultPrecisionAndScaleRejectParameterlessTypes() {
        assertThatThrownBy(ColumnType.INT::defaultPrecision)
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("INT")
                .hasMessageContaining("precision");
        assertThatThrownBy(ColumnType.INT::defaultScale)
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("INT")
                .hasMessageContaining("scale");
    }

    @Test
    @SuppressWarnings("DataFlowIssue") // intentional null to a @NotNull param, asserting fail-fast
    // (INFRA-SUPPRESS-9)
    void acceptsRejectsNullJavaType() {
        assertThatThrownBy(() -> ColumnType.STRING.accepts(null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @SuppressWarnings(
            "DataFlowIssue") // intentional mutation of an immutable list, asserting the guard
    // (INFRA-SUPPRESS-9)
    void javaTypesListIsImmutable() {
        assertThatThrownBy(() -> ColumnType.STRING.javaTypes().add(Integer.class))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @SuppressWarnings("DataFlowIssue") // intentional null to a @NotNull param, asserting fail-fast
    // (INFRA-SUPPRESS-9)
    void acceptsRejectsNullJavaTypeForEveryConstant() {
        for (ColumnType type : ColumnType.values()) {
            assertThatThrownBy(() -> type.accepts(null))
                    .as(type.name())
                    .isInstanceOf(NullPointerException.class);
        }
    }

    @Test
    @SuppressWarnings(
            "DataFlowIssue") // intentional mutation of an immutable list, asserting the guard
    // (INFRA-SUPPRESS-9)
    void javaTypesListIsImmutableForEveryConstant() {
        for (ColumnType type : ColumnType.values()) {
            assertThatThrownBy(() -> type.javaTypes().add(Integer.class))
                    .as(type.name())
                    .isInstanceOf(UnsupportedOperationException.class);
        }
    }
}
