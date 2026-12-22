package org.kekrop.model.ast.method.instanceinit;

import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.annotation.map.KekropAnnotationMap;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.method.KekropMethodBuilder;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.modifier.list.KekropModifierList;
import org.kekrop.model.ast.statement.KekropStatement;
import org.kekrop.model.ast.statement.list.KekropStatementList;
import org.kekrop.model.ast.statement.list.ReadOnlyKekropStatementList;

/**
 * Builder for instance initializers.
 */
public final class KekropInstanceInitializerBuilder
        extends KekropMethodBuilder<KekropInstanceInitializer, KekropInstanceInitializerBuilder> {
    /**
     * The list of statements comprising the instance initializer body.
     */
    private KekropStatementList statementList;

    public KekropInstanceInitializerBuilder() {
        super();
        this.statementList = KekropStatementList.of();
    }

    public KekropInstanceInitializerBuilder(@NotNull KekropInstanceInitializer instanceInitializer)
            throws KekropStructureException {
        super(instanceInitializer);
        this.statementList = KekropStatementList.copyOf(instanceInitializer.getStatementList());
    }

    @NotNull
    public KekropInstanceInitializerBuilder withStatement(@NotNull KekropStatement statement)
            throws KekropStructureException {
        this.statementList.add(statement);
        return this;
    }

    @NotNull
    public KekropInstanceInitializerBuilder withBody(@NotNull KekropStatementList statementList)
            throws KekropStructureException {
        this.statementList = statementList;
        return this;
    }

    @NotNull
    public ReadOnlyKekropStatementList getStatementList() {
        return KekropStatementList.copyOf(statementList);
    }

    @Override
    @NotNull
    public KekropInstanceInitializer build() throws KekropStructureException {
        if (getOwnClass() == null) {
            throw new KekropStructureException("ownClass is not set");
        }

        if (getModifierList().contains(KekropModifier.STATIC)) {
            throw new KekropStructureException("Instance initializer cannot be static");
        }

        // Defensive copies sealed before handing them to the immutable model, mirroring
        // KekropPlainClassBuilder.build(): a sealed copy cannot be downcast and mutated.
        KekropModifierList modifiers = KekropModifierList.copyOf(getModifierListInternal());
        modifiers.seal();
        KekropAnnotationMap annotations = KekropAnnotationMap.copyOf(getAnnotationMapInternal());
        annotations.seal();
        KekropStatementList statements = KekropStatementList.copyOf(this.statementList);
        statements.seal();
        return new KekropInstanceInitializer(modifiers, annotations, getOwnClass(), statements);
    }
}
