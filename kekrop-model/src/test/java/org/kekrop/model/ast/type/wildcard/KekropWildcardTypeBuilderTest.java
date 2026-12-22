package org.kekrop.model.ast.type.wildcard;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.ast.typearg.KekropTypeArgument;
import org.kekrop.model.ast.typearg.KekropTypeArgumentBuilder;

@DisplayName("KekropWildcardTypeBuilder Tests")
class KekropWildcardTypeBuilderTest {

    @Test
    @DisplayName("Should default to an unbounded wildcard")
    void shouldDefaultToUnbounded() {
        KekropWildcardType wildcard = new KekropWildcardTypeBuilder().build();

        assertThat(wildcard.getBoundType()).isEqualTo(KekropWildcardType.BoundType.UNBOUNDED);
    }

    @Test
    @DisplayName("Should build an upper-bounded wildcard with its bound")
    void shouldBuildExtendsBound() {
        KekropTypeArgument bound =
                new KekropTypeArgumentBuilder(
                                new KekropComplexTypeBuilder()
                                        .withQName("java.lang.Number")
                                        .build())
                        .build();

        KekropWildcardType wildcard =
                new KekropWildcardTypeBuilder()
                        .withBoundType(KekropWildcardType.BoundType.EXTENDS)
                        .withBound(bound)
                        .build();

        assertThat(wildcard.getBoundType()).isEqualTo(KekropWildcardType.BoundType.EXTENDS);
        assertThat(wildcard.getBound()).isSameAs(bound);
    }
}
