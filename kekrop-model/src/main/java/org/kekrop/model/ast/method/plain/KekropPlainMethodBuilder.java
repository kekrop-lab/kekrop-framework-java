package org.kekrop.model.ast.method.plain;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.model.ast.annotation.map.KekropAnnotationMap;
import org.kekrop.model.ast.exception.KekropDuplicateException;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.field.list.KekropFieldList;
import org.kekrop.model.ast.field.list.ReadOnlyKekropFieldList;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameter;
import org.kekrop.model.ast.method.KekropMethodBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.modifier.list.KekropModifierList;
import org.kekrop.model.ast.modifier.list.ReadOnlyKekropModifierList;
import org.kekrop.model.ast.returntype.KekropReturnType;
import org.kekrop.model.ast.returntype.KekropReturnTypeBuilder;
import org.kekrop.model.ast.statement.KekropStatement;
import org.kekrop.model.ast.statement.list.KekropStatementList;
import org.kekrop.model.ast.statement.list.ReadOnlyKekropStatementList;
import org.kekrop.model.ast.throwable.KekropThrowable;
import org.kekrop.model.ast.throwable.KekropThrowableBuilder;
import org.kekrop.model.ast.throwable.list.KekropThrowableList;
import org.kekrop.model.ast.throwable.list.ReadOnlyKekropThrowableList;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.typeparam.KekropTypeParameter;
import org.kekrop.model.ast.typeparam.list.KekropTypeParameterList;
import org.kekrop.model.ast.typeparam.list.ReadOnlyKekropTypeParameterList;
import org.kekrop.model.utils.KekropIdentifierUtils;

/**
 * Builder class for creating {@link KekropPlainMethod} instances.
 */
public final class KekropPlainMethodBuilder
        extends KekropMethodBuilder<KekropPlainMethod, KekropPlainMethodBuilder> {

    /**
     * The name of the method.
     */
    private String name;

    /**
     * The list of input parameters for the method.
     */
    private KekropFieldList<KekropMethodParameter> parameterList = KekropFieldList.empty();

    /**
     * The list of type parameters for the method (generics).
     */
    private KekropTypeParameterList typeParameterList = KekropTypeParameterList.empty();

    /**
     * The return type of the method.
     */
    private KekropReturnType returnType;

    /**
     * The list of exception types that the method can throw.
     */
    private KekropThrowableList throwableList = KekropThrowableList.empty();

    /**
     * The list of statements comprising the method body.
     */
    private KekropStatementList statementList = KekropStatementList.empty();

    /**
     * Constructs a new {@code KekropPlainMethodBuilder} with default empty structures.
     */
    public KekropPlainMethodBuilder() {
        super();
    }

    /**
     * Constructs a new {@code KekropPlainMethodBuilder} with the specified name.
     *
     * @param name the method name
     * @throws KekropStructureException if the name is invalid
     */
    public KekropPlainMethodBuilder(@NotNull String name) throws KekropStructureException {
        this();
        withName(name);
    }

    /**
     * Constructs a new {@code KekropPlainMethodBuilder} with the specified name and return type.
     *
     * @param name       the method name
     * @param returnType the return type
     * @throws KekropStructureException if the name is invalid
     */
    public KekropPlainMethodBuilder(@NotNull String name, @NotNull KekropReturnType returnType)
            throws KekropStructureException {
        this(name);
        withReturnType(returnType);
    }

    /**
     * Constructs a new {@code KekropPlainMethodBuilder} initialized with properties
     * from the specified {@code KekropPlainMethod}.
     *
     * @param method the method to copy properties from
     * @throws KekropStructureException if the source method structure is invalid
     */
    public KekropPlainMethodBuilder(@NotNull KekropPlainMethod method)
            throws KekropStructureException {
        super(method);
        this.parameterList =
                method.getParameterList().isEmpty()
                        ? KekropFieldList.empty()
                        : KekropFieldList.copyOf(method.getParameterList());
        this.typeParameterList =
                method.getTypeParameterList().isEmpty()
                        ? KekropTypeParameterList.empty()
                        : KekropTypeParameterList.copyOf(method.getTypeParameterList());
        this.throwableList =
                method.getThrowableList().isEmpty()
                        ? KekropThrowableList.empty()
                        : KekropThrowableList.copyOf(method.getThrowableList());
        this.statementList =
                method.getStatementList().isEmpty()
                        ? KekropStatementList.empty()
                        : KekropStatementList.copyOf(method.getStatementList());
    }

    /**
     * Sets the name of the method.
     *
     * @param name the method name
     * @return this builder instance
     * @throws KekropStructureException if the name is invalid (contains forbidden characters)
     */
    @NotNull
    public KekropPlainMethodBuilder withName(@NotNull String name) throws KekropStructureException {
        if (!KekropIdentifierUtils.isValidIdentifier(name)) {
            throw new KekropStructureException("Invalid method name: " + name);
        }
        this.name = name;

        return this;
    }

    /**
     * Sets the return type of the method.
     *
     * @param returnType the return type
     * @return this builder instance
     */
    @NotNull
    public KekropPlainMethodBuilder withReturnType(@NotNull KekropReturnType returnType) {
        this.returnType = returnType;
        return this;
    }

    /**
     * Sets the return type of the method using a raw {@link KekropType}.
     * The return type is wrapped into a {@link KekropReturnType} with an empty annotation map.
     *
     * @param returnType the return type
     * @return this builder instance
     */
    @NotNull
    public KekropPlainMethodBuilder withReturnType(@NotNull KekropType returnType) {
        this.returnType = new KekropReturnTypeBuilder(returnType).build();
        return this;
    }

    /**
     * Adds an input parameter to the method.
     *
     * @param parameter the parameter to add
     * @return this builder instance
     * @throws KekropDuplicateException if a parameter with the same name already exists
     * @throws KekropStructureException if the parameter structure is invalid
     */
    @NotNull
    public KekropPlainMethodBuilder withParameter(@NotNull KekropMethodParameter parameter)
            throws KekropDuplicateException, KekropStructureException {
        if (this.parameterList.isReadOnly()) {
            this.parameterList = KekropFieldList.of();
        }
        try {
            this.parameterList.add(parameter);
        } catch (KekropDuplicateException ex) {
            throw new KekropDuplicateException(
                    String.format("duplicate parameter %s in method %s", parameter.getName(), name),
                    ex);
        }
        return this;
    }

    /**
     * Adds multiple input parameters to the method.
     *
     * @param parameterList the list of parameters to add
     * @return this builder instance
     * @throws KekropDuplicateException if any parameter is duplicated
     * @throws KekropStructureException if any parameter structure is invalid
     */
    @NotNull
    public KekropPlainMethodBuilder withParameters(
            @NotNull KekropFieldList<KekropMethodParameter> parameterList)
            throws KekropDuplicateException, KekropStructureException {
        for (KekropMethodParameter parameter : parameterList) {
            withParameter(parameter);
        }
        return this;
    }

    /**
     * Adds a type parameter (generic) to the method.
     *
     * @param typeParameter the type parameter to add
     * @return this builder instance
     */
    @NotNull
    public KekropPlainMethodBuilder withTypeParameter(@NotNull KekropTypeParameter typeParameter) {
        if (this.typeParameterList.isReadOnly()) {
            this.typeParameterList = KekropTypeParameterList.of();
        }
        this.typeParameterList.add(typeParameter);
        return this;
    }

    /**
     * Adds a thrown exception to the method being built.
     *
     * @param throwable the thrown exception to add
     * @return this builder instance
     * @throws KekropStructureException if an exception with the same type is already present
     */
    @NotNull
    public KekropPlainMethodBuilder withThrowable(@NotNull KekropThrowable throwable)
            throws KekropStructureException {
        if (this.throwableList.isReadOnly()) {
            this.throwableList = KekropThrowableList.of();
        }
        this.throwableList.add(throwable);
        return this;
    }

    /**
     * Adds a thrown exception with type to the method being built.
     *
     * @param type the complex type representing the exception to be added
     * @return this builder instance
     */
    @NotNull
    public KekropPlainMethodBuilder withThrowable(@NotNull KekropComplexType type) {
        if (this.throwableList.isReadOnly()) {
            this.throwableList = KekropThrowableList.of();
        }
        throwableList.add(new KekropThrowableBuilder(type).build());
        return this;
    }

    /**
     * Adds a statement to the method body.
     *
     * @param statement the statement to add
     * @return this builder instance
     * @throws KekropStructureException if the statement is invalid for the method context
     */
    @NotNull
    public KekropPlainMethodBuilder withStatement(@NotNull KekropStatement statement)
            throws KekropStructureException {
        if (this.statementList.isReadOnly()) {
            this.statementList = KekropStatementList.of();
        }
        this.statementList.add(statement);
        return this;
    }

    /**
     * Sets the entire body of the method.
     *
     * @param statementList the list of statements representing the method body
     * @return this builder instance
     * @throws KekropStructureException if the statement list is invalid for the method
     */
    @NotNull
    public KekropPlainMethodBuilder withBody(@NotNull KekropStatementList statementList)
            throws KekropStructureException {
        // Defensively copy on entry so the caller cannot keep mutating the builder's body
        // through the reference it passed in.
        this.statementList = KekropStatementList.copyOf(statementList);
        return this;
    }

    /**
     * Returns the current method name.
     *
     * @return the name, or {@code null} if not yet set
     */
    @Nullable
    public String getName() {
        return name;
    }

    /**
     * Returns a read-only view of the input parameters.
     *
     * @return the parameter list
     */
    @NotNull
    public ReadOnlyKekropFieldList<KekropMethodParameter> getParameterList() {
        return KekropFieldList.copyOf(parameterList);
    }

    /**
     * Returns a read-only view of the type parameters.
     *
     * @return the type parameter list
     */
    @NotNull
    public ReadOnlyKekropTypeParameterList getTypeParameterList() {
        return KekropTypeParameterList.copyOf(typeParameterList);
    }

    /**
     * Returns the current return type.
     *
     * @return the return type, or {@code null} if not yet set
     */
    @Nullable
    public KekropReturnType getReturnType() {
        return returnType;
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
     * Builds and returns a {@code KekropPlainMethod} instance.
     *
     * @return the constructed method
     * @throws KekropStructureException if the method violates Java constraints (e.g., ABSTRACT and FINAL), or if mandatory properties (name, return type, class) are missing
     */
    @Override
    @NotNull
    public KekropPlainMethod build() throws KekropStructureException {
        if (name == null) {
            throw new KekropStructureException("name is not set");
        }
        if (!KekropIdentifierUtils.isValidIdentifier(name)) {
            throw new KekropStructureException("Invalid method name: " + name);
        }
        if (returnType == null) {
            throw new KekropStructureException("returnType is not set");
        }
        if (getOwnClass() == null) {
            throw new KekropStructureException("ownClass is not set");
        }

        ReadOnlyKekropModifierList modifierList = getModifierList();

        // Abstract method checks
        if (modifierList.contains(KekropModifier.ABSTRACT)) {
            // An abstract method cannot be FINAL
            if (modifierList.contains(KekropModifier.FINAL)) {
                throw new KekropStructureException(
                        String.format("Method %s cannot be both ABSTRACT and FINAL", name));
            }
            // An abstract method cannot be STATIC
            if (modifierList.contains(KekropModifier.STATIC)) {
                throw new KekropStructureException(
                        String.format("Method %s cannot be both ABSTRACT and STATIC", name));
            }
            // An abstract method cannot be PRIVATE
            if (modifierList.getAccessLevel().equals(AccessLevel.PRIVATE)) {
                throw new KekropStructureException(
                        String.format("Method %s cannot be both ABSTRACT and PRIVATE", name));
            }
            // An abstract method should not have a body
            if (!statementList.isEmpty()) {
                throw new KekropStructureException(
                        String.format("Abstract method %s cannot have a body", name));
            }
        }

        // Take exactly one defensive copy of each collection and seal it before handing it to
        // the immutable model, mirroring KekropPlainClassBuilder.build(). Sealing closes the hole
        // where a caller could downcast a published ReadOnly* view back to its mutable type and
        // mutate a finished method.
        // Copy from the non-destructive internal accessors rather than the public getters (which
        // already return a fresh copyOf) to avoid a redundant second copy and, in the empty case,
        // without de-singletonizing the shared empty collection. Mirrors KekropPlainClassBuilder.
        KekropModifierList modifiers = KekropModifierList.copyOf(getModifierListInternal());
        modifiers.seal();
        KekropAnnotationMap annotations = KekropAnnotationMap.copyOf(getAnnotationMapInternal());
        annotations.seal();
        KekropFieldList<KekropMethodParameter> parameters =
                KekropFieldList.copyOf(this.parameterList);
        parameters.seal();
        KekropTypeParameterList typeParameters =
                KekropTypeParameterList.copyOf(this.typeParameterList);
        typeParameters.seal();
        KekropStatementList statements = KekropStatementList.copyOf(this.statementList);
        statements.seal();
        KekropThrowableList throwables = KekropThrowableList.copyOf(this.throwableList);
        throwables.seal();

        return new KekropPlainMethod(
                name,
                modifiers,
                annotations,
                parameters,
                typeParameters,
                returnType,
                getOwnClass(),
                statements,
                throwables);
    }
}
