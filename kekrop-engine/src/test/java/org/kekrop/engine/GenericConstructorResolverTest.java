package org.kekrop.engine;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.engine.ctor.GenericConsumer;
import org.kekrop.model.ast.expression.new_.NewExpressionBuilder;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;

/**
 * Task #1079: the resolver matches the erased parameter types of a constructor, whatever generic types the
 * read model carries for it.
 */
class GenericConstructorResolverTest {

    private static final String OWNER = GenericConsumer.class.getName().replace('.', '/');

    private final ClasspathConstructorResolver resolver =
            new ClasspathConstructorResolver(getClass().getClassLoader());

    // Pins ENGINE-CONSTRUCTOR-9, BYTECODE-CREATION-10.
    @Test
    @DisplayName(
            "guard: a class variable, an array of it and a generic argument match their erasure")
    void classVariableParametersMatchTheirErasure() {
        String descriptor = "(Ljava/lang/Number;Ljava/util/List;[Ljava/lang/Number;)V";

        assertThat(exists(descriptor)).isTrue();
        assertThat(exists("(Ljava/lang/Object;Ljava/util/List;[Ljava/lang/Object;)V")).isFalse();
    }

    // Pins ENGINE-CONSTRUCTOR-9, BYTECODE-CREATION-10.
    @Test
    @DisplayName("guard: a variable of the constructor itself matches its erasure")
    void constructorVariableMatchesItsErasure() {
        assertThat(exists("(Ljava/lang/CharSequence;)V")).isTrue();
        assertThat(exists("(Ljava/lang/Object;)V")).isFalse();
    }

    // Pins ENGINE-CONSTRUCTOR-9, BYTECODE-CREATION-10.
    @Test
    @DisplayName("guard: a variable whose bound is a variable matches the outer bound")
    void variableBoundByAVariableMatchesTheOuterBound() {
        assertThat(exists("(Ljava/lang/Number;Ljava/lang/Number;)V")).isTrue();
    }

    private boolean exists(String descriptor) {
        var type =
                new KekropComplexTypeBuilder().withQName(GenericConsumer.class.getName()).build();
        var expression = new NewExpressionBuilder().withType(type).build();
        return resolver.exists(expression, OWNER, descriptor);
    }
}
