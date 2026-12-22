package org.kekrop.model.ast.annotation.map;

import java.util.Collections;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.annotation.KekropAnnotation;
import org.kekrop.model.ast.exception.KekropDuplicateException;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.collection.map.KekropMap;

/**
 * A map for storing and managing annotations associated with an object.
 */
public final class KekropAnnotationMap extends KekropMap<KekropComplexType, KekropAnnotation>
        implements ReadOnlyKekropAnnotationMap {
    private static final KekropAnnotationMap EMPTY_SINGLETON =
            new KekropAnnotationMap(Collections.emptyMap(), true);

    @NotNull
    public static KekropAnnotationMap empty() {
        return EMPTY_SINGLETON;
    }

    @NotNull
    public static KekropAnnotationMap of() {
        return new KekropAnnotationMap();
    }

    @NotNull
    public static KekropAnnotationMap copyOf(
            @NotNull Map<KekropComplexType, KekropAnnotation> input) {
        return new KekropAnnotationMap(input);
    }

    @NotNull
    public static KekropAnnotationMap copyOf(@NotNull ReadOnlyKekropAnnotationMap input) {
        return new KekropAnnotationMap(input);
    }

    /**
     * Constructs an empty {@code KekropAnnotationMap}.
     */
    KekropAnnotationMap() {
        super();
    }

    KekropAnnotationMap(@NotNull Map<KekropComplexType, KekropAnnotation> input) {
        super(input);
    }

    KekropAnnotationMap(@NotNull ReadOnlyKekropAnnotationMap input) {
        super(input);
    }

    @Override
    public void put(@NotNull KekropComplexType key, @NotNull KekropAnnotation value) {
        if (containsKey(key)) {
            throw new KekropDuplicateException(
                    String.format("duplicate annotation %s", key.getName()));
        }
        super.put(key, value);
    }

    /**
     * Adds an annotation to this map.
     *
     * @param annotation the annotation to add
     * @throws KekropDuplicateException if an annotation of the same type already exists in this map
     */
    public void put(@NotNull KekropAnnotation annotation) throws KekropDuplicateException {
        put(annotation.getType(), annotation);
    }

    // Private (not protected): the class is final and external subclassing is forbidden by the
    // Strict Core Ownership rule; this constructor backs only the in-class EMPTY_SINGLETON.
    private KekropAnnotationMap(Map<KekropComplexType, KekropAnnotation> map, boolean readOnly) {
        super(map, readOnly);
    }
}
