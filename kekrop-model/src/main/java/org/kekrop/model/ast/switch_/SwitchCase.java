package org.kekrop.model.ast.switch_;

import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.expression.list.KekropExpressionList;
import org.kekrop.model.ast.expression.list.ReadOnlyKekropExpressionList;
import org.kekrop.model.ast.statement.list.KekropStatementList;
import org.kekrop.model.ast.statement.list.ReadOnlyKekropStatementList;

/**
 * Represents a case in a switch statement or expression.
 * <p>
 * Instances are created exclusively through {@link SwitchCaseBuilder}; the constructor is
 * package-private to keep model assembly behind the Builder contract.
 */
public final class SwitchCase {
    private final ReadOnlyKekropExpressionList labels;
    private final ReadOnlyKekropStatementList statements;
    private final boolean isDefault;

    SwitchCase(
            @NotNull ReadOnlyKekropExpressionList labels,
            @NotNull ReadOnlyKekropStatementList statements,
            boolean isDefault) {
        // Defensive copy + seal of both inner lists: the caller-supplied lists must not alias model
        // state, and a caller must not be able to downcast getLabels()/getStatements() back to a
        // mutable list and mutate a finished model.
        KekropExpressionList sealedLabels = KekropExpressionList.copyOf(labels);
        sealedLabels.seal();
        KekropStatementList sealedStatements = KekropStatementList.copyOf(statements);
        sealedStatements.seal();
        this.labels = sealedLabels;
        this.statements = sealedStatements;
        this.isDefault = isDefault;
    }

    @NotNull
    public ReadOnlyKekropExpressionList getLabels() {
        return labels;
    }

    @NotNull
    public ReadOnlyKekropStatementList getStatements() {
        return statements;
    }

    public boolean isDefault() {
        return isDefault;
    }
}
