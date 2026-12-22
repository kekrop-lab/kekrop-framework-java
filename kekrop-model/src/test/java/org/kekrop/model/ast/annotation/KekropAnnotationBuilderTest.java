package org.kekrop.model.ast.annotation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.model.ast.annotation.parameter.KekropAnnotationParameter;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

@DisplayName("KekropAnnotationBuilder Tests")
class KekropAnnotationBuilderTest {

    @Test
    @DisplayName("Should build annotation with correct type and visibility")
    void shouldBuildWithCorrectProperties() throws KekropStructureException {
        KekropComplexType annotationType =
                new KekropComplexTypeBuilder().withQName("test.MyAnnotation").build();
        KekropAnnotation annotation =
                new KekropAnnotationBuilder(annotationType).withVisible(false).build();

        assertThat(annotation.getType()).isEqualTo(annotationType);
        assertThat(annotation.isVisible()).isFalse();
    }

    @Test
    @DisplayName("Should add parameters correctly")
    void shouldAddParameters() throws KekropStructureException {
        KekropComplexType annotationType =
                new KekropComplexTypeBuilder().withQName("test.MyAnnotation").build();
        KekropSimpleType intType =
                new KekropSimpleTypeBuilder().withType(KekropSimpleType.SimpleTypeEnum.INT).build();

        KekropAnnotation annotation =
                new KekropAnnotationBuilder(annotationType)
                        .withParameter("value", intType, 42)
                        .build();

        assertThat(annotation.getValues().containsKey("value")).isTrue();
        KekropAnnotationParameter parameter = annotation.getValues().get("value");
        assertThat(parameter).isNotNull();
        assertThat(parameter.getValueType()).isEqualTo(intType);
        assertThat(parameter.getValues().get(0)).isEqualTo(42);
    }

    @Test
    @DisplayName("Should throw KekropStructureException when type is missing")
    void shouldThrowExceptionWhenTypeIsMissing() {
        assertThatThrownBy(() -> new KekropAnnotationBuilder().build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("annotation type cannot be null");
    }

    @Test
    @DisplayName("Should throw KekropStructureException for invalid parameter name")
    void shouldThrowExceptionForInvalidParameterName() {
        KekropComplexType annotationType =
                new KekropComplexTypeBuilder().withQName("test.MyAnnotation").build();
        KekropSimpleType intType =
                new KekropSimpleTypeBuilder().withType(KekropSimpleType.SimpleTypeEnum.INT).build();

        assertThatThrownBy(() ->
                        new KekropAnnotationBuilder(annotationType)
                                .withParameter("invalid-name", intType, 42))
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("Invalid annotation parameter name");
    }

    @Test
    @DisplayName("Should ensure immutability of parameters")
    void shouldEnsureImmutability() throws KekropStructureException {
        KekropComplexType annotationType =
                new KekropComplexTypeBuilder().withQName("test.MyAnnotation").build();
        KekropSimpleType intType =
                new KekropSimpleTypeBuilder().withType(KekropSimpleType.SimpleTypeEnum.INT).build();

        KekropAnnotationBuilder builder = new KekropAnnotationBuilder(annotationType);
        KekropAnnotation annotation1 = builder.build();

        builder.withParameter("value", intType, 42);
        KekropAnnotation annotation2 = builder.build();
        assertThat(annotation1.getValues().isEmpty()).isTrue();
        assertThat(annotation2.getValues().isEmpty()).isFalse();
    }
}
