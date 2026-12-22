package org.kekrop.bytecode.write;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.bytecode.BytecodeException;
import org.kekrop.model.ast.expression.methodinv.ExternalMethodInvocationExpression;
import org.kekrop.model.ast.expression.methodinv.ExternalMethodInvocationExpressionBuilder;
import org.kekrop.model.ast.returntype.KekropReturnTypeBuilder;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType.SimpleTypeEnum;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

/**
 * Specification for the guidance in the {@link ExternalCallResolver#FAIL_FAST} failure message: it must
 * name the way to supply a resolver that exists today ({@code WriteOptions.withExternalCallResolver(...)}
 * with {@code write(model, WriteOptions)}), not the removed {@code write(model, originalBytes, resolver)}
 * overload. Governing facts: BYTECODE-CALLS-2, BYTECODE-CALLS-4.
 */
@DisplayName("ExternalCallResolver.FAIL_FAST names the current way to supply a resolver")
class ExternalCallResolverFailFastMessageTest {

    private static final String OWNER = "org.example.Foreign";

    @Test
    @DisplayName(
            "the message points at WriteOptions.withExternalCallResolver and write(model, WriteOptions)")
    void messagePointsAtWriteOptions() {
        ExternalMethodInvocationExpression invocation = invocation();

        assertThatThrownBy(() -> ExternalCallResolver.FAIL_FAST.resolve(invocation))
                .isInstanceOf(BytecodeException.class)
                .hasMessageContaining(OWNER + ".op")
                .hasMessageContaining("WriteOptions")
                .hasMessageContaining("withExternalCallResolver");
    }

    @Test
    @DisplayName(
            "the message no longer mentions the removed write(model, originalBytes, resolver) overload")
    void messageDoesNotMentionRemovedOverload() {
        ExternalMethodInvocationExpression invocation = invocation();

        assertThatThrownBy(() -> ExternalCallResolver.FAIL_FAST.resolve(invocation))
                .isInstanceOf(BytecodeException.class)
                .hasMessageNotContaining("originalBytes, resolver");
    }

    private static ExternalMethodInvocationExpression invocation() {
        return new ExternalMethodInvocationExpressionBuilder()
                .withOwnerType(new KekropComplexTypeBuilder().withQName(OWNER).build())
                .withMethodName("op")
                .withReturnType(
                        new KekropReturnTypeBuilder(
                                        new KekropSimpleTypeBuilder()
                                                .withType(SimpleTypeEnum.VOID)
                                                .build())
                                .build())
                .build();
    }
}
