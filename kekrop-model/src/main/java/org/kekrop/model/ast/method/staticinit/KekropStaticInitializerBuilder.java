package org.kekrop.model.ast.method.staticinit;

import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.annotation.map.KekropAnnotationMap;
import org.kekrop.model.ast.exception.KekropDuplicateException;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.method.KekropMethodBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.modifier.list.KekropModifierList;
import org.kekrop.model.ast.statement.KekropStatement;
import org.kekrop.model.ast.statement.list.KekropStatementList;
import org.kekrop.model.ast.statement.list.ReadOnlyKekropStatementList;

/**
 * Builder for static initializers ({@code <clinit>}).
 */
public final class KekropStaticInitializerBuilder
        extends KekropMethodBuilder<KekropStaticInitializer, KekropStaticInitializerBuilder> {
    /**
     * The list of statements comprising the static initializer body.
     */
    private KekropStatementList statementList;

    public KekropStaticInitializerBuilder() {
        super();
        this.statementList = KekropStatementList.of();
        try {
            super.withModifier(KekropModifier.STATIC);
        } catch (KekropDuplicateException ignored) {
            // Cannot happen in the default constructor
        }
    }

    public KekropStaticInitializerBuilder(@NotNull KekropStaticInitializer staticInitializer)
            throws KekropStructureException {
        super(staticInitializer);
        this.statementList = KekropStatementList.copyOf(staticInitializer.getStatementList());
        if (!staticInitializer.getModifierList().contains(KekropModifier.STATIC)) {
            throw new KekropStructureException("Static initializer must be static");
        }
    }

    @NotNull
    public KekropStaticInitializerBuilder withStatement(@NotNull KekropStatement statement)
            throws KekropStructureException {
        this.statementList.add(statement);
        return this;
    }

    /**
     * Sets the entire body of the static initializer.
     *
     * @param statementList the list of statements representing the static initializer body
     * @return this builder instance
     * @throws KekropStructureException if the statement list is invalid for the static initializer
     */
    @NotNull
    public KekropStaticInitializerBuilder withBody(@NotNull KekropStatementList statementList)
            throws KekropStructureException {
        this.statementList = statementList;
        return this;
    }

    /**
     * Returns a read-only view of the statement list.
     *
     * @return the statement list
     */
    @NotNull
    public ReadOnlyKekropStatementList getStatementList() {
        return KekropStatementList.copyOf(statementList);
    }

    @Override
    @NotNull
    public KekropStaticInitializer build() throws KekropStructureException {
        if (getOwnClass() == null) {
            throw new KekropStructureException("ownClass is not set");
        }

        // A static initializer (<clinit>) is always public in this model;
        // any other access level (PRIVATE, PROTECTED) is a structural error
        if (!getModifierList().getAccessLevel().equals(AccessLevel.PUBLIC)) {
            throw new KekropStructureException("Static initializer must have PUBLIC access level");
        }

        // A static initializer must carry the STATIC modifier
        if (!getModifierList().contains(KekropModifier.STATIC)) {
            throw new KekropStructureException("Static initializer must be static");
        }

        // A static initializer may not carry other modifiers (ABSTRACT, FINAL)
        for (KekropModifier modifier : getModifierList()) {
            if (!modifier.equals(KekropModifier.STATIC)) {
                throw new KekropStructureException(
                        String.format(
                                "Modifier %s is not allowed in static initializer",
                                modifier.getValueAsString()));
            }
        }

        // Defensive copies sealed before handing them to the immutable model, mirroring
        // KekropPlainClassBuilder.build(): a sealed copy cannot be downcast and mutated.
        KekropModifierList modifiers = KekropModifierList.copyOf(getModifierListInternal());
        modifiers.seal();
        KekropAnnotationMap annotations = KekropAnnotationMap.copyOf(getAnnotationMapInternal());
        annotations.seal();
        KekropStatementList statements = KekropStatementList.copyOf(this.statementList);
        statements.seal();
        return new KekropStaticInitializer(modifiers, annotations, getOwnClass(), statements);
    }
}
