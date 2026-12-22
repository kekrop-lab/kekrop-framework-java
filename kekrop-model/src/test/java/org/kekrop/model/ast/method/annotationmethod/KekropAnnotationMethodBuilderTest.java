package org.kekrop.model.ast.method.annotationmethod;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.returntype.KekropReturnType;
import org.kekrop.model.ast.returntype.KekropReturnTypeBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

@DisplayName("KekropAnnotationMethodBuilder Tests")
class KekropAnnotationMethodBuilderTest {

    private static KekropClass<?> owner() {
        return new KekropPlainClassBuilder().withQName("com.example.Marker").build();
    }

    private static KekropReturnType intReturnType() {
        KekropSimpleType type =
                new KekropSimpleTypeBuilder().withType(KekropSimpleType.SimpleTypeEnum.INT).build();
        return new KekropReturnTypeBuilder(type).build();
    }

    @Test
    @DisplayName("Should build an annotation element with name, return type and owner")
    void shouldBuildComplete() throws KekropStructureException {
        KekropAnnotationMethod method =
                new KekropAnnotationMethodBuilder()
                        .withName("value")
                        .withReturnType(intReturnType())
                        .withOwnClass(owner())
                        .build();

        assertThat(method.getName()).isEqualTo("value");
    }

    @Test
    @DisplayName("Should reject an invalid element name")
    void shouldRejectInvalidName() {
        assertThatThrownBy(() -> new KekropAnnotationMethodBuilder().withName("bad-name"))
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("Invalid annotation element name");
    }

    @Test
    @DisplayName("Should throw when the name is never set")
    void shouldRejectMissingName() {
        assertThatThrownBy(() ->
                        new KekropAnnotationMethodBuilder()
                                .withReturnType(intReturnType())
                                .withOwnClass(owner())
                                .build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("name is not set");
    }

    @Test
    @DisplayName("Should throw when the return type is never set")
    void shouldRejectMissingReturnType() {
        assertThatThrownBy(() ->
                        new KekropAnnotationMethodBuilder()
                                .withName("value")
                                .withOwnClass(owner())
                                .build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("returnType is not set");
    }

    @Test
    @DisplayName("Should throw when the owning class is never set")
    void shouldRejectMissingOwnClass() {
        assertThatThrownBy(() ->
                        new KekropAnnotationMethodBuilder()
                                .withName("value")
                                .withReturnType(intReturnType())
                                .build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("ownClass is not set");
    }
}
