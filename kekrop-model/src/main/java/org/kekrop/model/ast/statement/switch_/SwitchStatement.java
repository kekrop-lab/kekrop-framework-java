package org.kekrop.model.ast.statement.switch_;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.statement.KekropStatement;
import org.kekrop.model.ast.switch_.list.ReadOnlyKekropSwitchCaseList;

/**
 * Represents a {@code switch} statement.
 */
public final class SwitchStatement implements KekropStatement {
    @NotNull private final KekropExpression selector;
    @NotNull private final ReadOnlyKekropSwitchCaseList cases;

    SwitchStatement(
            @NotNull KekropExpression selector, @NotNull ReadOnlyKekropSwitchCaseList cases) {
        this.selector = selector;
        this.cases = cases;
    }

    @NotNull
    public KekropExpression getSelector() {
        return selector;
    }

    @NotNull
    public ReadOnlyKekropSwitchCaseList getCases() {
        return cases;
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
        SwitchStatement that = (SwitchStatement) o;
        return Objects.equals(selector, that.selector) && Objects.equals(cases, that.cases);
    }

    @Override
    public int hashCode() {
        return Objects.hash(selector, cases);
    }
}
