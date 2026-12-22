package org.kekrop.model.ast.class_.annotation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.method.annotationmethod.KekropAnnotationMethod;
import org.kekrop.model.ast.method.annotationmethod.KekropAnnotationMethodBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.returntype.KekropReturnType;
import org.kekrop.model.ast.returntype.KekropReturnTypeBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

@DisplayName("KekropAnnotationClassBuilder Tests")
class KekropAnnotationClassBuilderTest {

    @Test
    @DisplayName("Should build a public annotation type")
    void shouldBuildPublicAnnotation() {
        KekropAnnotationClass annotation =
                new KekropAnnotationClassBuilder("com.example.Marker")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .build();

        assertThat(annotation.getType().getName()).isEqualTo("com.example.Marker");
    }

    // Pins MODEL-MODIFIERS-1
    @Test
    @DisplayName("Should reject a non-public annotation type")
    void shouldRejectNonPublic() {
        assertThatThrownBy(() ->
                        new KekropAnnotationClassBuilder("com.example.Marker")
                                .withAccessLevel(AccessLevel.PRIVATE)
                                .build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("must have PUBLIC access level");
    }

    @Test
    @DisplayName("Should reject a disallowed modifier such as FINAL")
    void shouldRejectDisallowedModifier() {
        assertThatThrownBy(() ->
                        new KekropAnnotationClassBuilder("com.example.Marker")
                                .withAccessLevel(AccessLevel.PUBLIC)
                                .withModifier(KekropModifier.FINAL)
                                .build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("is not allowed for annotation");
    }

    @Test
    @DisplayName("Should throw when the qualified name is never set")
    void shouldRejectMissingQName() {
        assertThatThrownBy(() -> new KekropAnnotationClassBuilder().build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("Annotation class must have a qname");
    }

    // --- Mutation flag: the one mutator this class adds on top of KekropClassBuilder ----

    // Pins MODEL-MUTATION-7
    @Test
    @DisplayName(
            "The copy constructor from an existing KekropAnnotationClass does not mark mutated")
    void copyConstructorDoesNotMarkMutated() throws KekropStructureException {
        KekropAnnotationClass original =
                new KekropAnnotationClassBuilder("com.example.Marker")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .build();

        assertThat(new KekropAnnotationClassBuilder(original).isMutated()).isFalse();
    }

    // Pins MODEL-MUTATION-6
    @Test
    @DisplayName("withParameter flips the mutation flag (delegates to the inherited withMethod)")
    void withParameterFlipsMutationFlag() throws KekropStructureException {
        KekropAnnotationClassBuilder builder =
                new KekropAnnotationClassBuilder("com.example.Marker");
        assertThat(builder.isMutated()).isFalse();

        KekropClass<?> owner =
                new KekropPlainClassBuilder().withQName("com.example.Marker").build();
        KekropSimpleType intType =
                new KekropSimpleTypeBuilder().withType(KekropSimpleType.SimpleTypeEnum.INT).build();
        KekropReturnType returnType = new KekropReturnTypeBuilder(intType).build();
        KekropAnnotationMethod parameter =
                new KekropAnnotationMethodBuilder()
                        .withName("value")
                        .withReturnType(returnType)
                        .withOwnClass(owner)
                        .build();
        builder.withParameter(parameter);

        assertThat(builder.isMutated()).isTrue();
    }
}
