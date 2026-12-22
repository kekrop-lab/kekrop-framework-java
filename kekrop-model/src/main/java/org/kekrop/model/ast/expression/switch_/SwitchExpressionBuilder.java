package org.kekrop.model.ast.expression.switch_;

import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.list.ReadOnlyKekropExpressionList;
import org.kekrop.model.ast.statement.list.ReadOnlyKekropStatementList;
import org.kekrop.model.ast.switch_.SwitchCase;
import org.kekrop.model.ast.switch_.SwitchCaseBuilder;
import org.kekrop.model.ast.switch_.list.KekropSwitchCaseList;

/**
 * A builder for {@link SwitchExpression}.
 */
public final class SwitchExpressionBuilder {
    /**
     * Constructs a new {@code SwitchExpressionBuilder}.
     */
    public SwitchExpressionBuilder() {}

    private KekropExpression selector;
    private final List<SwitchCase> cases = new ArrayList<>();

    @NotNull
    public SwitchExpressionBuilder withSelector(@NotNull KekropExpression selector) {
        this.selector = selector;
        return this;
    }

    @NotNull
    public SwitchExpressionBuilder withCase(
            @NotNull ReadOnlyKekropExpressionList labels,
            @NotNull ReadOnlyKekropStatementList statements,
            boolean isDefault) {
        this.cases.add(
                new SwitchCaseBuilder()
                        .withLabels(labels)
                        .withStatements(statements)
                        .withDefault(isDefault)
                        .build());
        return this;
    }

    @NotNull
    public SwitchExpression build() {
        if (selector == null) {
            throw new KekropStructureException("selector must be set");
        }
        KekropSwitchCaseList sealedCases = KekropSwitchCaseList.copyOf(cases);
        sealedCases.seal();
        return new SwitchExpression(selector, sealedCases);
    }
}
