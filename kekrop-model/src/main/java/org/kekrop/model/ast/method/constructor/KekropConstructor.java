package org.kekrop.model.ast.method.constructor;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.annotation.map.ReadOnlyKekropAnnotationMap;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.field.list.ReadOnlyKekropFieldList;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameter;
import org.kekrop.model.ast.method.KekropMethod;
import org.kekrop.model.ast.modifier.list.ReadOnlyKekropModifierList;
import org.kekrop.model.ast.statement.list.ReadOnlyKekropStatementList;
import org.kekrop.model.ast.throwable.list.ReadOnlyKekropThrowableList;

/**
 * Class representing a constructor in the Kekrop framework.
 */
public final class KekropConstructor extends KekropMethod {

    /**
     * The list of input parameters for the constructor.
     */
    @NotNull private final ReadOnlyKekropFieldList<KekropMethodParameter> parameterList;

    /**
     * The list of exception types that the constructor can throw.
     */
    @NotNull private final ReadOnlyKekropThrowableList throwableList;

    /**
     * The list of statements comprising the body of this constructor.
     */
    @NotNull private final ReadOnlyKekropStatementList statementList;

    /**
     * Constructs a new {@code KekropConstructor} with the specified properties.
     *
     * @param modifierList      the list of modifiers for the constructor
     * @param annotationList    the map of annotations for the constructor
     * @param parameterList     the list of parameters
     * @param ownClass          the class that owns this constructor
     * @param statementList     the list of body statements
     * @param throwableList the list of thrown exception types
     */
    KekropConstructor(
            @NotNull ReadOnlyKekropModifierList modifierList,
            @NotNull ReadOnlyKekropAnnotationMap annotationList,
            @NotNull ReadOnlyKekropFieldList<KekropMethodParameter> parameterList,
            @NotNull KekropClass<?> ownClass,
            @NotNull ReadOnlyKekropStatementList statementList,
            @NotNull ReadOnlyKekropThrowableList throwableList) {
        super(modifierList, annotationList, ownClass);
        this.parameterList = parameterList;
        this.statementList = statementList;
        this.throwableList = throwableList;
    }

    /**
     * Creates a builder for modifying or replicating this constructor.
     *
     * @return a new builder instance
     */
    @Override
    @NotNull
    public KekropConstructorBuilder createBuilder() {
        return new KekropConstructorBuilder(this);
    }

    /**
     * Returns a read-only view of the constructor's parameters.
     *
     * @return the parameter list
     */
    @NotNull
    public ReadOnlyKekropFieldList<KekropMethodParameter> getParameterList() {
        return parameterList;
    }

    /**
     * Returns a read-only view of the exceptions thrown by this constructor.
     *
     * @return the exception type list
     */
    @NotNull
    public ReadOnlyKekropThrowableList getThrowableList() {
        return throwableList;
    }

    /**
     * Returns a read-only view of the statements in the constructor's body.
     *
     * @return the list of statements
     */
    @NotNull
    public ReadOnlyKekropStatementList getStatementList() {
        return statementList;
    }

    /**
     * Compares this constructor to the specified object.
     * Constructors are considered equivalent if they have the same parameter types and owning class.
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
        if (o == null || getClass() != o.getClass()) return false;
        KekropConstructor that = (KekropConstructor) o;
        return getParameterList().equals(that.getParameterList())
                && Objects.equals(getOwnClass(), that.getOwnClass());
    }

    @Override
    public int hashCode() {
        return Objects.hash(getParameterList(), getOwnClass());
    }
}
