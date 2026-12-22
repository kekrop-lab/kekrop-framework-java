package org.kekrop.model.ast.statement.switch_;

import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.list.ReadOnlyKekropExpressionList;
import org.kekrop.model.ast.statement.list.ReadOnlyKekropStatementList;
import org.kekrop.model.ast.switch_.SwitchCase;
import org.kekrop.model.ast.switch_.SwitchCaseBuilder;
import org.kekrop.model.ast.switch_.list.KekropSwitchCaseList;
import org.kekrop.model.collection.list.KekropGenericList;
import org.kekrop.model.collection.list.KekropList;

/**
 * A builder for {@link SwitchStatement}.
 */
public final class SwitchStatementBuilder {
    /**
     * Constructs a new {@code SwitchStatementBuilder}.
     */
    public SwitchStatementBuilder() {}

    private KekropExpression selector;
    private KekropList<SwitchCase> cases =
            (KekropList<SwitchCase>) KekropGenericList.<SwitchCase>empty();

    @NotNull
    public SwitchStatementBuilder withSelector(@NotNull KekropExpression selector) {
        this.selector = selector;
        return this;
    }

    @NotNull
    public SwitchStatementBuilder withCase(
            @NotNull ReadOnlyKekropExpressionList expressions,
            @NotNull ReadOnlyKekropStatementList statements,
            boolean isDefault) {
        if (this.cases.isReadOnly()) {
            this.cases = KekropGenericList.copyOf(this.cases);
        }
        this.cases.add(
                new SwitchCaseBuilder()
                        .withLabels(expressions)
                        .withStatements(statements)
                        .withDefault(isDefault)
                        .build());
        return this;
    }

    @NotNull
    public SwitchStatement build() {
        if (selector == null) {
            throw new KekropStructureException("selector must be set");
        }
        KekropSwitchCaseList sealedCases = KekropSwitchCaseList.copyOf(cases);
        sealedCases.seal();
        return new SwitchStatement(selector, sealedCases);
    }
}
