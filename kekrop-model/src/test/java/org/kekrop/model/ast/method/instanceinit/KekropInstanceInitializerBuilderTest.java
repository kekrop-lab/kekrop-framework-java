package org.kekrop.model.ast.method.instanceinit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.modifier.KekropModifier;

@DisplayName("KekropInstanceInitializerBuilder Tests")
class KekropInstanceInitializerBuilderTest {

    private static KekropClass<?> owner() {
        return new KekropPlainClassBuilder().withQName("com.example.Owner").build();
    }

    @Test
    @DisplayName("Should build an instance initializer")
    void shouldBuild() throws KekropStructureException {
        KekropInstanceInitializer initializer =
                new KekropInstanceInitializerBuilder().withOwnClass(owner()).build();

        assertThat(initializer.getOwnClass()).isNotNull();
    }

    @Test
    @DisplayName("Should throw when the owning class is missing")
    void shouldRejectMissingOwnClass() {
        assertThatThrownBy(() -> new KekropInstanceInitializerBuilder().build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("ownClass is not set");
    }

    @Test
    @DisplayName("Should reject a STATIC instance initializer")
    void shouldRejectStatic() {
        assertThatThrownBy(() ->
                        new KekropInstanceInitializerBuilder()
                                .withOwnClass(owner())
                                .withModifier(KekropModifier.STATIC)
                                .build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("Instance initializer cannot be static");
    }
}
