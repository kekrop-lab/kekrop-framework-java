package org.kekrop.model.ast.statement.superconstructorinvocation;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.expression.list.ReadOnlyKekropExpressionList;
import org.kekrop.model.ast.statement.KekropStatement;

/**
 * Represents an explicit superclass constructor invocation — the {@code super(...)} call that opens a
 * constructor body.
 * <p>
 * The node carries only its argument list; it deliberately does <strong>not</strong> store the target
 * class. The target is always the owning class's direct superclass, which the write-side emitter derives
 * from the owner (BYTECODE-CONSTRUCTORS-1), so the model holds no resolved-target redundancy.
 * A default constructor is modeled as a body holding a single argument-less {@code SuperConstructorInvocation};
 * the emitter lowers it to {@code aload_0; invokespecial <super>.<init>()V} followed by {@code return}.
 */
public final class SuperConstructorInvocation implements KekropStatement {
    @NotNull private final ReadOnlyKekropExpressionList arguments;

    SuperConstructorInvocation(@NotNull ReadOnlyKekropExpressionList arguments) {
        this.arguments = arguments;
    }

    /**
     * Returns the constructor arguments, in declaration order (empty for {@code super()}).
     *
     * @return the argument expressions
     */
    @NotNull
    public ReadOnlyKekropExpressionList getArguments() {
        return arguments;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        SuperConstructorInvocation that = (SuperConstructorInvocation) o;
        return Objects.equals(arguments, that.arguments);
    }

    @Override
    public int hashCode() {
        return Objects.hash(arguments);
    }
}
