package org.kekrop.model.ast.method.staticinit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;

@DisplayName("KekropStaticInitializerBuilder Tests")
class KekropStaticInitializerBuilderTest {

    private static KekropClass<?> owner() {
        return new KekropPlainClassBuilder().withQName("com.example.Owner").build();
    }

    @Test
    @DisplayName("Should build a static initializer carrying the implicit STATIC modifier")
    void shouldBuildComplete() throws KekropStructureException {
        KekropStaticInitializer initializer =
                new KekropStaticInitializerBuilder()
                        .withOwnClass(owner())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .build();

        assertThat(initializer.getModifierList().contains(KekropModifier.STATIC)).isTrue();
    }

    @Test
    @DisplayName("Should throw when the owning class is missing")
    void shouldRejectMissingOwnClass() {
        assertThatThrownBy(() -> new KekropStaticInitializerBuilder().build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("ownClass is not set");
    }

    @Test
    @DisplayName("Should reject a non-public static initializer")
    void shouldRejectNonPublic() {
        assertThatThrownBy(() ->
                        new KekropStaticInitializerBuilder()
                                .withOwnClass(owner())
                                .withAccessLevel(AccessLevel.PRIVATE)
                                .build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("must have PUBLIC access level");
    }
}
