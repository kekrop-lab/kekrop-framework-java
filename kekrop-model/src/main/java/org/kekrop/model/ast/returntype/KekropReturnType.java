package org.kekrop.model.ast.returntype;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.annotation.map.ReadOnlyKekropAnnotationMap;
import org.kekrop.model.ast.type.KekropType;

/**
 * Represents a method return type as a combination of a {@link KekropType}
 * and its associated annotations.
 * <p>
 * This class is immutable: both the return type and its annotation map are provided
 * at construction time and cannot be changed afterward.
 */
public final class KekropReturnType {

    /**
     * The underlying return type represented by this instance.
     */
    @NotNull private final KekropType type;

    /**
     * The annotations associated with the return type represented by this instance.
     */
    @NotNull private final ReadOnlyKekropAnnotationMap annotations;

    /**
     * Constructs a new {@code kekropReturnType} with the specified type and annotations.
     *
     * @param type        the underlying return type
     * @param annotations the annotations associated with the return type
     */
    KekropReturnType(@NotNull KekropType type, @NotNull ReadOnlyKekropAnnotationMap annotations) {
        this.type = type;
        this.annotations = annotations;
    }

    /**
     * Returns the underlying return type.
     *
     * @return the return type
     */
    @NotNull
    public KekropType getType() {
        return type;
    }

    /**
     * Returns a read-only view of the annotations associated with the return type.
     *
     * @return the annotation map
     */
    @NotNull
    public ReadOnlyKekropAnnotationMap getAnnotationMap() {
        return annotations;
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
        KekropReturnType that = (KekropReturnType) o;
        return Objects.equals(type, that.type) && Objects.equals(annotations, that.annotations);
    }

    @Override
    public int hashCode() {
        return Objects.hash(type, annotations);
    }
}
