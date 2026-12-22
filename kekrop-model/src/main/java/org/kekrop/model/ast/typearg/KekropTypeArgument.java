package org.kekrop.model.ast.typearg;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.annotation.map.KekropAnnotationMap;
import org.kekrop.model.ast.annotation.map.ReadOnlyKekropAnnotationMap;
import org.kekrop.model.ast.type.KekropType;

/**
 * Represents a type argument used in generic types (e.g., the {@code String} in {@code List<String>}).
 * It combines a {@link KekropType} with its associated type-use annotations.
 */
public final class KekropTypeArgument {

    /**
     * The type used as an argument.
     */
    @NotNull private final KekropType type;

    /**
     * The annotations associated with this specific use of the type.
     */
    @NotNull private final KekropAnnotationMap annotations;

    /**
     * Constructs a new {@code KekropTypeArgument} with the specified type and annotations.
     *
     * @param type        the underlying type
     * @param annotations the annotations associated with the type use
     */
    KekropTypeArgument(@NotNull KekropType type, @NotNull KekropAnnotationMap annotations) {
        this.type = type;
        // Seal a defensive copy so a caller cannot downcast the published ReadOnly view returned
        // by getAnnotationMap() back to KekropAnnotationMap and mutate this immutable node.
        KekropAnnotationMap copy = KekropAnnotationMap.copyOf(annotations);
        copy.seal();
        this.annotations = copy;
    }

    /**
     * Constructs a new {@code KekropTypeArgument} with the specified type and no annotations.
     *
     * @param type the underlying type
     */
    KekropTypeArgument(@NotNull KekropType type) {
        this(type, KekropAnnotationMap.of());
    }

    /**
     * Returns the underlying type.
     *
     * @return the type
     */
    @NotNull
    public KekropType getType() {
        return type;
    }

    /**
     * Returns a read-only view of the annotations.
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
        KekropTypeArgument that = (KekropTypeArgument) o;
        return Objects.equals(type, that.type) && Objects.equals(annotations, that.annotations);
    }

    @Override
    public int hashCode() {
        return Objects.hash(type, annotations);
    }
}
