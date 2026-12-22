package org.kekrop.model.ast.statement.try_;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.statement.KekropStatement;
import org.kekrop.model.ast.type.list.KekropTypeList;
import org.kekrop.model.ast.type.list.ReadOnlyKekropTypeList;

/**
 * Represents a catch clause in a try statement.
 */
public final class CatchClause {
    private final ReadOnlyKekropTypeList<?> types;
    private final String parameterName;
    private final KekropStatement body;

    CatchClause(
            @NotNull ReadOnlyKekropTypeList<?> types,
            @NotNull String parameterName,
            @NotNull KekropStatement body) {
        // Defensive copy + seal: the caller-supplied list must not alias model state, and a caller
        // must not be able to downcast getTypes() back to a mutable list and mutate a finished
        // model.
        KekropTypeList<?> sealedTypes = KekropTypeList.copyOf(types);
        sealedTypes.seal();
        this.types = sealedTypes;
        this.parameterName = parameterName;
        this.body = body;
    }

    @NotNull
    public ReadOnlyKekropTypeList<?> getTypes() {
        return types;
    }

    @NotNull
    public String getParameterName() {
        return parameterName;
    }

    @NotNull
    public KekropStatement getBody() {
        return body;
    }

    /**
     * Equality and {@link #hashCode()} delegate to the content-only equality of the underlying
     * {@code Kekrop*} collection(s), which intentionally ignores each collection's concrete kind
     * (see {@code KekropList}/{@code KekropMap}). Two otherwise-identical nodes whose collections
     * differ only in <em>kind</em>, not contents, can therefore collide; avoid relying on
     * cross-kind distinctness when using this node as a {@code Set} element or {@code Map} key.
     */
    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        CatchClause that = (CatchClause) o;
        return Objects.equals(types, that.types)
                && Objects.equals(parameterName, that.parameterName)
                && Objects.equals(body, that.body);
    }

    @Override
    public int hashCode() {
        return Objects.hash(types, parameterName, body);
    }
}
