package org.kekrop.model.ast.throwable;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;

@DisplayName("KekropThrowableBuilder Tests")
class KekropThrowableBuilderTest {

    private static KekropComplexType ioException() {
        return new KekropComplexTypeBuilder().withQName("java.io.IOException").build();
    }

    @Test
    @DisplayName("Should build a throwable from the convenience constructor")
    void shouldBuildFromConstructor() {
        KekropComplexType type = ioException();

        KekropThrowable throwable = new KekropThrowableBuilder(type).build();

        assertThat(throwable.getType()).isSameAs(type);
    }

    @Test
    @DisplayName("Should build a throwable via the fluent setter")
    void shouldBuildViaSetter() {
        KekropComplexType type = ioException();

        KekropThrowable throwable = new KekropThrowableBuilder().withType(type).build();

        assertThat(throwable.getType()).isSameAs(type);
    }
}
