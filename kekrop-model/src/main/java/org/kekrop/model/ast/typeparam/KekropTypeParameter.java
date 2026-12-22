package org.kekrop.model.ast.typeparam;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.annotation.map.ReadOnlyKekropAnnotationMap;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.typearg.list.ReadOnlyKekropTypeArgumentList;

/**
 * Represents a type parameter declaration in a class or method (e.g., the {@code <T extends Number>} declaration).
 * It includes the parameter's name, its bounds, and any annotations on the declaration itself.
 */
public final class KekropTypeParameter extends KekropType {

    /**
     * The list of bounds for this type parameter (e.g., "extends Number & Serializable").
     */
    @NotNull private final ReadOnlyKekropTypeArgumentList bounds;

    /**
     * Constructs a new {@code KekropTypeParameter} with the specified name, bounds, and annotations.
     *
     * @param name        the name of the type parameter
     * @param bounds      the list of type bounds
     * @param annotations the annotations associated with the declaration
     */
    KekropTypeParameter(
            @NotNull String name,
            @NotNull ReadOnlyKekropTypeArgumentList bounds,
            @NotNull ReadOnlyKekropAnnotationMap annotations) {
        super(name, annotations);
        this.bounds = bounds;
    }

    /**
     * Constructs a new {@code KekropTypeParameter} with the specified name and no bounds or annotations.
     *
     * @param name the name of the type parameter
     */
    KekropTypeParameter(@NotNull String name) {
        this(name, ReadOnlyKekropTypeArgumentList.empty(), ReadOnlyKekropAnnotationMap.empty());
    }

    /**
     * Returns a read-only view of the bounds of this type parameter.
     *
     * @return the bound list
     */
    @NotNull
    public ReadOnlyKekropTypeArgumentList getBounds() {
        return bounds;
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
        if (o == null || getClass() != o.getClass()) return false;
        if (!super.equals(o)) return false;
        KekropTypeParameter that = (KekropTypeParameter) o;
        return Objects.equals(bounds, that.bounds);
    }

    @Override
    public int hashCode() {
        return Objects.hash(super.hashCode(), bounds);
    }
}
