package org.kekrop.model.ast.annotation;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.annotation.parameter.map.ReadOnlyKekropAnnotationParameterMap;
import org.kekrop.model.ast.type.complex.KekropComplexType;

/**
 * Represents an annotation in the Kekrop framework.
 * This class stores information about an annotation, including its type,
 * parameters, and visibility.
 */
public final class KekropAnnotation {
    /**
     * The type of the annotation.
     */
    @NotNull private final KekropComplexType type;

    /**
     * The parameters of the annotation as a map of names to values.
     */
    @NotNull private final ReadOnlyKekropAnnotationParameterMap values;

    /**
     * Whether the annotation is visible at runtime.
     */
    private final boolean visible;

    /**
     * Constructs a new {@code KekropAnnotation} with the specified properties.
     *
     * @param type    the type of the annotation
     * @param values  the map of annotation parameters
     * @param visible true if the annotation should be visible at runtime
     */
    KekropAnnotation(
            @NotNull KekropComplexType type,
            @NotNull ReadOnlyKekropAnnotationParameterMap values,
            boolean visible) {
        this.type = type;
        this.values = values;
        this.visible = visible;
    }

    /**
     * Returns the type of the annotation.
     *
     * @return the annotation type
     */
    @NotNull
    public KekropComplexType getType() {
        return type;
    }

    /**
     * Returns a read-only view of the annotation's parameters.
     *
     * @return the map of annotation parameters
     */
    @NotNull
    public ReadOnlyKekropAnnotationParameterMap getValues() {
        return values;
    }

    /**
     * Checks if the annotation is visible at runtime.
     *
     * @return {@code true} if visible, {@code false} otherwise
     */
    public boolean isVisible() {
        return visible;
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
        KekropAnnotation that = (KekropAnnotation) o;
        return visible == that.visible
                && Objects.equals(type, that.type)
                && Objects.equals(values, that.values);
    }

    @Override
    public int hashCode() {
        return Objects.hash(type, values, visible);
    }
}
