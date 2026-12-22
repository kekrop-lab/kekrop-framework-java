package org.kekrop.model.ast.annotation.parameter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

@DisplayName("KekropAnnotationParameterBuilder Tests")
class KekropAnnotationParameterBuilderTest {

    private static KekropSimpleType simpleType(KekropSimpleType.SimpleTypeEnum kind) {
        return new KekropSimpleTypeBuilder().withType(kind).build();
    }

    private static KekropComplexType complexType(String qName) {
        return new KekropComplexTypeBuilder().withQName(qName).build();
    }

    @Test
    @DisplayName("Should build a parameter whose value matches a primitive value type")
    void shouldBuildCompatiblePrimitiveValue() {
        KekropSimpleType intType = simpleType(KekropSimpleType.SimpleTypeEnum.INT);

        KekropAnnotationParameter parameter =
                new KekropAnnotationParameterBuilder(intType).withValue(42).build();

        assertThat(parameter.getValueType()).isEqualTo(intType);
        assertThat(parameter.getValues().get(0)).isEqualTo(42);
    }

    @Test
    @DisplayName("Should build a parameter whose value matches the String type")
    void shouldBuildCompatibleStringValue() {
        KekropComplexType stringType = complexType("java.lang.String");

        KekropAnnotationParameter parameter =
                new KekropAnnotationParameterBuilder(stringType).withValue("hello").build();

        assertThat(parameter.getValues().get(0)).isEqualTo("hello");
    }

    @Test
    @DisplayName("Should throw KekropStructureException when the value type is never set")
    void shouldRejectMissingValueType() {
        assertThatThrownBy(() -> new KekropAnnotationParameterBuilder().withValue(42).build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("value type cannot be null");
    }

    @Test
    @DisplayName("Should reject a value incompatible with the declared primitive type")
    void shouldRejectIncompatiblePrimitiveValue() {
        KekropSimpleType intType = simpleType(KekropSimpleType.SimpleTypeEnum.INT);

        assertThatThrownBy(() ->
                        new KekropAnnotationParameterBuilder(intType)
                                .withValue("not-an-int")
                                .build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("is not compatible with type int");
    }

    @Test
    @DisplayName("Should reject the void type as an annotation parameter value type")
    void shouldRejectVoidValueType() {
        KekropSimpleType voidType = simpleType(KekropSimpleType.SimpleTypeEnum.VOID);

        assertThatThrownBy(
                        () -> new KekropAnnotationParameterBuilder(voidType).withValue(0).build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("is not compatible with type void");
    }

    @Test
    @DisplayName("Should reject a non-String value declared as String type")
    void shouldRejectNonStringForStringType() {
        KekropComplexType stringType = complexType("java.lang.String");

        assertThatThrownBy(() ->
                        new KekropAnnotationParameterBuilder(stringType).withValue(42).build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("Expected String value");
    }

    @Test
    @DisplayName("Should reject a Class-typed value that is not a KekropType reference")
    void shouldRejectNonTypeForClassType() {
        KekropComplexType classType = complexType("java.lang.Class");

        assertThatThrownBy(() ->
                        new KekropAnnotationParameterBuilder(classType)
                                .withValue("java.lang.String")
                                .build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("Expected KekropType");
    }
}
