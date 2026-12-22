package org.kekrop.model.ast.method.instanceinit;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.annotation.map.ReadOnlyKekropAnnotationMap;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.method.KekropMethod;
import org.kekrop.model.ast.modifier.list.ReadOnlyKekropModifierList;
import org.kekrop.model.ast.statement.list.ReadOnlyKekropStatementList;

/**
 * Represents an instance initializer block (the {@code { ... }} block inside a class).
 */
public final class KekropInstanceInitializer extends KekropMethod {
    /**
     * The list of statements comprising the body of this instance initializer.
     */
    @NotNull private final ReadOnlyKekropStatementList statementList;

    /**
     * Constructs a new {@code KekropInstanceInitializer} with the specified properties.
     *
     * @param modifierList  the list of modifiers
     * @param annotationList the map of annotations
     * @param ownClass      the owning class
     * @param statementList the list of body statements
     */
    KekropInstanceInitializer(
            @NotNull ReadOnlyKekropModifierList modifierList,
            @NotNull ReadOnlyKekropAnnotationMap annotationList,
            @NotNull KekropClass<?> ownClass,
            @NotNull ReadOnlyKekropStatementList statementList) {
        super(modifierList, annotationList, ownClass);
        this.statementList = statementList;
    }

    /**
     * Creates a builder for modifying or replicating this instance initializer.
     *
     * @return a new builder instance
     */
    @Override
    @NotNull
    public KekropInstanceInitializerBuilder createBuilder() {
        return new KekropInstanceInitializerBuilder(this);
    }

    /**
     * Returns a read-only view of the statements in the instance initializer's body.
     *
     * @return the list of statements
     */
    @NotNull
    public ReadOnlyKekropStatementList getStatementList() {
        return statementList;
    }

    /**
     * Equality and {@link #hashCode()} delegate to the content-only equality of the underlying
     * {@code Kekrop*} collection(s), which intentionally ignores each collection's concrete kind
     * (see {@code KekropList}/{@code KekropMap}). Two otherwise-identical nodes whose collections
     * differ only in <em>kind</em>, not contents, can therefore collide; avoid relying on
     * cross-kind distinctness when using this node as a {@code Set} element or {@code Map} key.
     */
    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        KekropInstanceInitializer that = (KekropInstanceInitializer) o;
        return Objects.equals(statementList, that.statementList)
                && getModifierList().equals(that.getModifierList())
                && getAnnotationMap().equals(that.getAnnotationMap())
                && Objects.equals(getOwnClass(), that.getOwnClass());
    }

    @Override
    public int hashCode() {
        return Objects.hash(statementList, getModifierList(), getAnnotationMap(), getOwnClass());
    }
}
