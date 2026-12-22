package org.kekrop.model.ast.expression.staticclassref;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;

@DisplayName("StaticClassReferenceBuilder Tests")
class StaticClassReferenceBuilderTest {

    private static KekropComplexType type() {
        return new KekropComplexTypeBuilder().withQName("java.lang.Math").build();
    }

    @Test
    @DisplayName("Should build a static class reference carrying its type")
    void shouldBuildWithType() {
        KekropComplexType type = type();

        StaticClassReference reference = new StaticClassReferenceBuilder().withType(type).build();

        assertThat(reference.getType()).isSameAs(type);
    }

    @Test
    @DisplayName("Should throw when the type is missing")
    void shouldRejectMissingType() {
        assertThatThrownBy(() -> new StaticClassReferenceBuilder().build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("type must be set");
    }
}
