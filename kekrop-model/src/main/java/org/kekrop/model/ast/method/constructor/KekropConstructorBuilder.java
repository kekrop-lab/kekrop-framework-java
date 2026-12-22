package org.kekrop.model.ast.method.constructor;

import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.annotation.map.KekropAnnotationMap;
import org.kekrop.model.ast.exception.KekropDuplicateException;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.field.list.KekropFieldList;
import org.kekrop.model.ast.field.list.ReadOnlyKekropFieldList;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameter;
import org.kekrop.model.ast.method.KekropMethodBuilder;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.modifier.list.KekropModifierList;
import org.kekrop.model.ast.modifier.list.ReadOnlyKekropModifierList;
import org.kekrop.model.ast.statement.KekropStatement;
import org.kekrop.model.ast.statement.list.KekropStatementList;
import org.kekrop.model.ast.statement.list.ReadOnlyKekropStatementList;
import org.kekrop.model.ast.throwable.KekropThrowable;
import org.kekrop.model.ast.throwable.KekropThrowableBuilder;
import org.kekrop.model.ast.throwable.list.KekropThrowableList;
import org.kekrop.model.ast.throwable.list.ReadOnlyKekropThrowableList;
import org.kekrop.model.ast.type.complex.KekropComplexType;

/**
 * Builder class for creating {@link KekropConstructor} instances.
 */
public final class KekropConstructorBuilder
        extends KekropMethodBuilder<KekropConstructor, KekropConstructorBuilder> {

    /**
     * The list of input parameters for the constructor.
     */
    private final KekropFieldList<KekropMethodParameter> parameterList;

    /**
     * The list of exception types that the constructor can throw. Non-final because the mutators swap in
     * a fresh mutable list when it is the shared read-only empty singleton (copy-on-write; see withThrowable).
     */
    private KekropThrowableList throwableList;

    /**
     * The list of statements comprising the constructor body.
     */
    private KekropStatementList statementList;

    /**
     * Constructs a new {@code KekropConstructorBuilder} with default empty structures.
     */
    public KekropConstructorBuilder() {
        super();
        this.parameterList = KekropFieldList.of();
        this.throwableList = KekropThrowableList.empty();
        this.statementList = KekropStatementList.of();
    }

    /**
     * Constructs a new {@code KekropConstructorBuilder} initialized with properties
     * from the specified {@code KekropConstructor}.
     *
     * @param constructor the constructor to copy properties from
     * @throws KekropStructureException if the source constructor structure is invalid
     */
    public KekropConstructorBuilder(@NotNull KekropConstructor constructor)
            throws KekropStructureException {
        super(constructor);
        this.parameterList = KekropFieldList.copyOf(constructor.getParameterList());
        this.throwableList = KekropThrowableList.copyOf(constructor.getThrowableList());
        this.statementList = KekropStatementList.copyOf(constructor.getStatementList());
    }

    /**
     * Adds an input parameter to the constructor.
     *
     * @param parameter the parameter to add
     * @return this builder instance
     * @throws KekropDuplicateException if a parameter with the same name already exists
     * @throws KekropStructureException if the parameter structure is invalid
     */
    @NotNull
    public KekropConstructorBuilder withParameter(@NotNull KekropMethodParameter parameter)
            throws KekropDuplicateException, KekropStructureException {
        try {
            this.parameterList.add(parameter);
        } catch (KekropDuplicateException ex) {
            throw new KekropDuplicateException(
                    String.format("duplicate parameter %s in constructor", parameter.getName()),
                    ex);
        }
        return this;
    }

    /**
     * Adds multiple input parameters to the constructor.
     *
     * @param parameterList the list of parameters to add
     * @return this builder instance
     * @throws KekropDuplicateException if any parameter is duplicated
     * @throws KekropStructureException if any parameter structure is invalid
     */
    @NotNull
    public KekropConstructorBuilder withParameters(
            @NotNull ReadOnlyKekropFieldList<KekropMethodParameter> parameterList)
            throws KekropDuplicateException, KekropStructureException {
        for (KekropMethodParameter parameter : parameterList) {
            withParameter(parameter);
        }
        return this;
    }

    /**
     * Adds a thrown exception to the constructor being built.
     *
     * @param throwable the thrown exception to add
     * @return this builder instance
     * @throws KekropStructureException if an exception with the same type is already present
     */
    @NotNull
    public KekropConstructorBuilder withThrowable(@NotNull KekropThrowable throwable)
            throws KekropStructureException {
        // Copy-on-write: the no-arg builder seeds throwableList with the shared read-only empty
        // singleton,
        // so mutating it directly would throw. Swap in a mutable list first (mirrors
        // KekropPlainMethodBuilder).
        if (this.throwableList.isReadOnly()) {
            this.throwableList = KekropThrowableList.of();
        }
        this.throwableList.add(throwable);
        return this;
    }

    /**
     * Adds a thrown exception with type to the constructor being built.
     *
     * @param type the complex type representing the exception to be added
     * @return this builder instance
     */
    @NotNull
    public KekropConstructorBuilder withThrowable(@NotNull KekropComplexType type) {
        // Copy-on-write: see the sibling overload — the seeded list may be the shared read-only
        // singleton.
        if (this.throwableList.isReadOnly()) {
            this.throwableList = KekropThrowableList.of();
        }
        throwableList.add(new KekropThrowableBuilder(type).build());
        return this;
    }

    /**
     * Adds a statement to the constructor body.
     *
     * @param statement the statement to add
     * @return this builder instance
     * @throws KekropStructureException if the statement is invalid for the constructor context
     */
    @NotNull
    public KekropConstructorBuilder withStatement(@NotNull KekropStatement statement)
            throws KekropStructureException {
        this.statementList.add(statement);
        return this;
    }

    /**
     * Sets the entire body of the constructor.
     *
     * @param statementList the list of statements representing the constructor body
     * @return this builder instance
     * @throws KekropStructureException if the statement list is invalid for the constructor
     */
    @NotNull
    public KekropConstructorBuilder withBody(@NotNull ReadOnlyKekropStatementList statementList)
            throws KekropStructureException {
        // Defensive copy: a subsequent withStatement(...) must not mutate the caller's external
        // list.
        this.statementList = KekropStatementList.copyOf(statementList);
        return this;
    }

    /**
     * Returns a read-only view of the constructor's parameters.
     *
     * @return the parameter list
     */
    @NotNull
    public ReadOnlyKekropFieldList<KekropMethodParameter> getParameterList() {
        return KekropFieldList.copyOf(parameterList);
    }

    /**
     * Returns a read-only view of the thrown exceptions.
     *
     * @return the thrown exception list
     */
    @NotNull
    public ReadOnlyKekropThrowableList getThrowableList() {
        return KekropThrowableList.copyOf(throwableList);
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

    /**
     * Builds and returns a {@code KekropConstructor} instance.
     *
     * @return the constructed constructor
     * @throws KekropStructureException if the constructor violates Java constraints (e.g., STATIC, ABSTRACT, or FINAL) or ownClass is not set
     */
    @Override
    @NotNull
    public KekropConstructor build() throws KekropStructureException {
        if (getOwnClass() == null) {
            throw new KekropStructureException("ownClass is not set");
        }

        ReadOnlyKekropModifierList modifierList = getModifierList();

        // A constructor (<init>) cannot be STATIC
        if (modifierList.contains(KekropModifier.STATIC)) {
            throw new KekropStructureException("Constructor cannot be STATIC");
        }

        // A constructor (<init>) cannot be ABSTRACT
        if (modifierList.contains(KekropModifier.ABSTRACT)) {
            throw new KekropStructureException("Constructor cannot be ABSTRACT");
        }

        // A constructor (<init>) cannot be FINAL
        if (modifierList.contains(KekropModifier.FINAL)) {
            throw new KekropStructureException("Constructor cannot be FINAL");
        }

        // Defensive copies sealed before handing them to the immutable model, mirroring
        // KekropPlainClassBuilder.build(): a sealed copy cannot be downcast and mutated.
        KekropModifierList modifiers = KekropModifierList.copyOf(getModifierListInternal());
        modifiers.seal();
        KekropAnnotationMap annotations = KekropAnnotationMap.copyOf(getAnnotationMapInternal());
        annotations.seal();
        KekropFieldList<KekropMethodParameter> parameters =
                KekropFieldList.copyOf(this.parameterList);
        parameters.seal();
        KekropStatementList statements = KekropStatementList.copyOf(this.statementList);
        statements.seal();
        KekropThrowableList throwables = KekropThrowableList.copyOf(this.throwableList);
        throwables.seal();
        return new KekropConstructor(
                modifiers, annotations, parameters, getOwnClass(), statements, throwables);
    }
}
