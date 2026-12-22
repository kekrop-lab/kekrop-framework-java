package org.kekrop.model.ast.field;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.annotation.map.ReadOnlyKekropAnnotationMap;
import org.kekrop.model.ast.modifier.list.ReadOnlyKekropModifierList;
import org.kekrop.model.ast.type.KekropType;

/**
 * Base abstract class representing a variable (field or parameter) in the Kekrop model.
 */
public abstract class KekropVariable {
    private final @NotNull KekropType type;
    private final @NotNull String name;
    private final @NotNull ReadOnlyKekropModifierList modifierList;
    private final @NotNull ReadOnlyKekropAnnotationMap annotationMap;

    protected KekropVariable(
            @NotNull KekropType type,
            @NotNull String name,
            @NotNull ReadOnlyKekropModifierList modifierList,
            @NotNull ReadOnlyKekropAnnotationMap annotationMap) {
        this.type = type;
        this.name = name;
        this.modifierList = modifierList;
        this.annotationMap = annotationMap;
    }

    /**
     * Returns the declared type of this variable.
     *
     * @return the variable type
     */
    @NotNull
    public KekropType getType() {
        return type;
    }

    /**
     * Returns the name of this variable.
     *
     * @return the variable name
     */
    @NotNull
    public String getName() {
        return name;
    }

    /**
     * Returns a read-only view of this variable's modifiers.
     *
     * @return the list of modifiers
     */
    @NotNull
    public ReadOnlyKekropModifierList getModifierList() {
        return modifierList;
    }

    /**
     * Returns a read-only view of the annotations applied to this variable.
     *
     * @return the map of annotations
     */
    @NotNull
    public ReadOnlyKekropAnnotationMap getAnnotationMap() {
        return annotationMap;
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
        KekropVariable that = (KekropVariable) o;
        return Objects.equals(type, that.type)
                && Objects.equals(name, that.name)
                && Objects.equals(modifierList, that.modifierList)
                && Objects.equals(annotationMap, that.annotationMap);
    }

    @Override
    public int hashCode() {
        return Objects.hash(type, name, modifierList, annotationMap);
    }
}
