package org.kekrop.model.ast.method.plain;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.annotation.map.ReadOnlyKekropAnnotationMap;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.field.list.ReadOnlyKekropFieldList;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameter;
import org.kekrop.model.ast.method.KekropMethod;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.modifier.list.ReadOnlyKekropModifierList;
import org.kekrop.model.ast.returntype.KekropReturnType;
import org.kekrop.model.ast.statement.list.ReadOnlyKekropStatementList;
import org.kekrop.model.ast.throwable.list.ReadOnlyKekropThrowableList;
import org.kekrop.model.ast.typeparam.list.ReadOnlyKekropTypeParameterList;

/**
 * Represents a regular method in the Kekrop framework.
 */
public final class KekropPlainMethod extends KekropMethod {

    /**
     * The name of the method.
     */
    @NotNull private final String name;

    /**
     * The list of input parameters for the method.
     */
    @NotNull private final ReadOnlyKekropFieldList<KekropMethodParameter> parameterList;

    /**
     * The list of type parameters for the method (generics).
     */
    @NotNull private final ReadOnlyKekropTypeParameterList typeParameterList;

    /**
     * The return type of the method.
     */
    @NotNull private final KekropReturnType returnType;

    /**
     * The list of exception types that the method can throw.
     */
    @NotNull private final ReadOnlyKekropThrowableList throwableList;

    /**
     * The list of statements comprising the body of this method.
     */
    @NotNull private final ReadOnlyKekropStatementList statementList;

    /**
     * Constructs a new {@code KekropPlainMethod} with the specified properties.
     *
     * @param name              the method name
     * @param modifierList      the list of modifiers
     * @param annotationList    the map of annotations
     * @param parameterList     the list of input parameters
     * @param typeParameterList the list of type parameters
     * @param returnType        the return type
     * @param ownClass          the owning class
     * @param statementList     the list of body statements
     * @param throwableList the list of thrown exception types
     */
    KekropPlainMethod(
            @NotNull String name,
            @NotNull ReadOnlyKekropModifierList modifierList,
            @NotNull ReadOnlyKekropAnnotationMap annotationList,
            @NotNull ReadOnlyKekropFieldList<KekropMethodParameter> parameterList,
            @NotNull ReadOnlyKekropTypeParameterList typeParameterList,
            @NotNull KekropReturnType returnType,
            @NotNull KekropClass<?> ownClass,
            @NotNull ReadOnlyKekropStatementList statementList,
            @NotNull ReadOnlyKekropThrowableList throwableList) {
        super(modifierList, annotationList, ownClass);

        this.name = name;
        this.parameterList = parameterList;
        this.typeParameterList = typeParameterList;
        this.returnType = returnType;
        this.statementList = statementList;
        this.throwableList = throwableList;
    }

    /**
     * Creates a builder for modifying or replicating this method.
     *
     * @return a new builder instance
     */
    @Override
    @NotNull
    public KekropPlainMethodBuilder createBuilder() {
        return new KekropPlainMethodBuilder(this);
    }

    /**
     * Returns the name of the method.
     *
     * @return the method name
     */
    @NotNull
    public String getName() {
        return name;
    }

    /**
     * Returns a read-only view of the method's input parameters.
     *
     * @return the parameter list
     */
    @NotNull
    public ReadOnlyKekropFieldList<KekropMethodParameter> getParameterList() {
        return parameterList;
    }

    /**
     * Returns a read-only view of the method's type parameters (generics).
     *
     * @return the type parameter list
     */
    @NotNull
    public ReadOnlyKekropTypeParameterList getTypeParameterList() {
        return typeParameterList;
    }

    /**
     * Returns the return type of the method.
     *
     * @return the return type
     */
    @NotNull
    public KekropReturnType getReturnType() {
        return returnType;
    }

    /**
     * Returns a read-only view of the statements in the method's body.
     *
     * @return the list of statements
     */
    @NotNull
    public ReadOnlyKekropStatementList getStatementList() {
        return statementList;
    }

    /**
     * Returns a read-only view of the exceptions thrown by this method.
     *
     * @return the exception type list
     */
    @NotNull
    public ReadOnlyKekropThrowableList getThrowableList() {
        return throwableList;
    }

    /**
     * Determines whether the method is declared as static.
     *
     * @return {@code true} if the method has the {@code static} modifier, {@code false} otherwise
     */
    public boolean isStatic() {
        return getModifierList().contains(KekropModifier.STATIC);
    }

    /**
     * Compares this method to the specified object.
     * Methods are considered equivalent if they have the same name and parameter types (descriptor).
     * <p>
     * Equality and {@link #hashCode()} delegate to the content-only equality of the underlying
     * {@code Kekrop*} collection(s), which intentionally ignores each collection's concrete kind
     * (see {@code KekropList}/{@code KekropMap}). Two otherwise-identical nodes whose collections
     * differ only in <em>kind</em>, not contents, can therefore collide; avoid relying on
     * cross-kind distinctness when using this node as a {@code Set} element or {@code Map} key.
     *
     * @param o the object to compare with
     * @return {@code true} if equivalent, {@code false} otherwise
     */
    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        KekropPlainMethod that = (KekropPlainMethod) o;
        return Objects.equals(name, that.name) && Objects.equals(parameterList, that.parameterList);
    }

    @Override
    public int hashCode() {
        return Objects.hash(name, parameterList);
    }
}
