package org.kekrop.model.ast.statement.thisconstructorinvocation;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.expression.list.ReadOnlyKekropExpressionList;
import org.kekrop.model.ast.statement.KekropStatement;

/**
 * Represents an explicit alternate constructor invocation — the {@code this(...)} call that opens a
 * constructor body and delegates to another constructor of the same class.
 * <p>
 * The node carries only its argument list; it deliberately does <strong>not</strong> store the target
 * class. The target is always the owning class itself, which the write-side emitter derives from the owner
 * (BYTECODE-CONSTRUCTORS-1), so the model holds no resolved-target redundancy. The emitter
 * lowers it to {@code aload_0; <args>; invokespecial <self>.<init><descriptor>}.
 */
public final class ThisConstructorInvocation implements KekropStatement {
    @NotNull private final ReadOnlyKekropExpressionList arguments;

    ThisConstructorInvocation(@NotNull ReadOnlyKekropExpressionList arguments) {
        this.arguments = arguments;
    }

    /**
     * Returns the constructor arguments, in declaration order (empty for {@code this()}).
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
        ThisConstructorInvocation that = (ThisConstructorInvocation) o;
        return Objects.equals(arguments, that.arguments);
    }

    @Override
    public int hashCode() {
        return Objects.hash(arguments);
    }
}
