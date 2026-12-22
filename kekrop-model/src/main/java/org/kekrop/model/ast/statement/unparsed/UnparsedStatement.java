package org.kekrop.model.ast.statement.unparsed;

import org.kekrop.model.ast.statement.KekropStatement;

/**
 * Represents an entire method or initializer body that the model does NOT decompose into individual
 * statements — an opaque behavioral block.
 * <p>
 * The Kekrop model is a source-level AST, but an existing compiled body is read back by the translator
 * as a single opaque unit: there is no decompiler, by design (see {@code FRAMEWORK-OPACITY-1} and
 * BYTECODE-OPACITY-1). Such a body cannot be expressed as a tree of
 * {@link KekropStatement} nodes, so it is represented by exactly one {@code UnparsedStatement}, which is
 * the sole element of the owning method's body. A method whose body is a single {@code UnparsedStatement}
 * is "opaque": its behavior is preserved as-is, not modeled.
 * <p>
 * <strong>The model knows nothing about the bytecode library (model⊥bytecode).</strong> This node carries no bytecode and no
 * reference to any bytecode concept; it is purely a marker that the body is opaque. The actual
 * instructions live outside the model, in the translator, which re-emits them verbatim on write.
 * Consequently two {@code UnparsedStatement} instances compare equal — the model holds no content by
 * which to distinguish them (parallel to {@code EmptyStatement}); a method's own identity already
 * excludes its body.
 */
public final class UnparsedStatement implements KekropStatement {

    UnparsedStatement() {}

    @Override
    public boolean equals(Object o) {
        return this == o || (o != null && getClass() == o.getClass());
    }

    @Override
    public int hashCode() {
        return getClass().hashCode();
    }
}
