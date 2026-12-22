package org.kekrop.model.ast.type;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.annotation.map.KekropAnnotationMap;
import org.kekrop.model.ast.annotation.map.ReadOnlyKekropAnnotationMap;

/**
 * Base abstract class representing a type in the Kekrop model.
 * Serves as a foundation for specific type representations
 * (primitive, collection, generic, complex, etc.) that are used
 * throughout the framework to describe method signatures, fields,
 * annotations, and generic parameters.
 * <p>
 * Two {@code KekropType} instances are considered equal if they have the same
 * fully qualified name and concrete runtime class. This behavior is relied on
 * by collections and caches that group elements by their logical type identity.
 */
public abstract class KekropType {

    /**
     * The fully qualified name of the type.
     */
    @NotNull private final String qName;

    /**
     * The annotations associated with this type.
     */
    @NotNull private final ReadOnlyKekropAnnotationMap annotationMap;

    /**
     * Constructs a new {@code KekropType} with the specified qualified name.
     *
     * @param qName the fully qualified type name
     */
    protected KekropType(@NotNull String qName) {
        this.qName = qName;
        this.annotationMap = ReadOnlyKekropAnnotationMap.empty();
    }

    /**
     * Constructs a new {@code KekropType} with the specified qualified name and annotations.
     *
     * @param qName         the fully qualified type name
     * @param annotationMap the annotation map
     */
    protected KekropType(
            @NotNull String qName, @NotNull ReadOnlyKekropAnnotationMap annotationMap) {
        this.qName = qName;
        // Seal the defensive copy so a caller cannot downcast the published ReadOnly view back
        // to KekropAnnotationMap and mutate this immutable type node.
        KekropAnnotationMap annotations = KekropAnnotationMap.copyOf(annotationMap);
        annotations.seal();
        this.annotationMap = annotations;
    }

    /**
     * Returns the fully qualified type name.
     *
     * @return the type name
     */
    @NotNull
    public String getName() {
        return qName;
    }

    /**
     * Returns the annotations associated with this type.
     *
     * @return the annotation map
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
        KekropType that = (KekropType) o;
        return Objects.equals(qName, that.qName)
                && Objects.equals(annotationMap, that.annotationMap);
    }

    @Override
    public int hashCode() {
        return Objects.hash(qName, annotationMap);
    }
}
