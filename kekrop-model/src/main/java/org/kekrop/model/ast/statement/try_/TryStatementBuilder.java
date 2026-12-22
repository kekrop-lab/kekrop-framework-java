package org.kekrop.model.ast.statement.try_;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.statement.KekropStatement;
import org.kekrop.model.ast.statement.list.KekropStatementList;
import org.kekrop.model.ast.statement.try_.list.KekropCatchClauseList;
import org.kekrop.model.ast.type.list.ReadOnlyKekropTypeList;
import org.kekrop.model.collection.list.KekropGenericList;
import org.kekrop.model.collection.list.KekropList;
import org.kekrop.model.utils.KekropIdentifierUtils;

/**
 * A builder for {@link TryStatement}.
 */
public final class TryStatementBuilder {
    /**
     * Constructs a new {@code TryStatementBuilder}.
     */
    public TryStatementBuilder() {}

    private KekropList<KekropStatement> resources =
            (KekropList<KekropStatement>) KekropGenericList.<KekropStatement>empty();
    private KekropStatement tryBlock;
    private KekropList<CatchClause> catchClauses =
            (KekropList<CatchClause>) KekropGenericList.<CatchClause>empty();
    private KekropStatement finallyBlock;

    @NotNull
    public TryStatementBuilder withResource(@NotNull KekropStatement resource) {
        if (this.resources.isReadOnly()) {
            this.resources = KekropGenericList.copyOf(this.resources);
        }
        this.resources.add(resource);
        return this;
    }

    @NotNull
    public TryStatementBuilder withTryBlock(@NotNull KekropStatement tryBlock) {
        this.tryBlock = tryBlock;
        return this;
    }

    @NotNull
    public TryStatementBuilder withCatchClause(
            @NotNull ReadOnlyKekropTypeList<?> types,
            @NotNull String parameterName,
            @NotNull KekropStatement body) {
        // The catch parameter must be a legal Java identifier per JLS §3.8; an empty or
        // malformed name would otherwise produce structurally invalid bytecode.
        if (!KekropIdentifierUtils.isValidIdentifier(parameterName)) {
            throw new KekropStructureException("Invalid catch parameter name: " + parameterName);
        }
        if (this.catchClauses.isReadOnly()) {
            this.catchClauses = KekropGenericList.copyOf(this.catchClauses);
        }
        this.catchClauses.add(new CatchClause(types, parameterName, body));
        return this;
    }

    @NotNull
    public TryStatementBuilder withFinallyBlock(@Nullable KekropStatement finallyBlock) {
        this.finallyBlock = finallyBlock;
        return this;
    }

    /**
     * Builds and returns a {@code TryStatement} instance.
     *
     * @return the constructed try statement
     * @throws KekropStructureException if the builder state is invalid
     */
    @NotNull
    public TryStatement build() throws KekropStructureException {
        validate();
        KekropStatementList sealedResources = KekropStatementList.copyOf(resources);
        sealedResources.seal();
        KekropCatchClauseList sealedCatchClauses = KekropCatchClauseList.copyOf(catchClauses);
        sealedCatchClauses.seal();
        return new TryStatement(sealedResources, tryBlock, sealedCatchClauses, finallyBlock);
    }

    private void validate() throws KekropStructureException {
        if (tryBlock == null) {
            throw new KekropStructureException("tryBlock must be set");
        }
        if (resources.isEmpty() && catchClauses.isEmpty() && finallyBlock == null) {
            throw new KekropStructureException(
                    "try statement must have at least one catch clause, a finally block, or resources");
        }
    }
}
