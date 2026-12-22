package org.kekrop.model.ast.annotation.parameter.map;

import java.util.Collections;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.annotation.parameter.KekropAnnotationParameter;
import org.kekrop.model.collection.map.KekropMap;
import org.kekrop.model.collection.map.ReadOnlyKekropMap;

/**
 * A map for storing and managing parameters of an annotation.
 * Maps parameter names to their corresponding values.
 */
public final class KekropAnnotationParameterMap extends KekropMap<String, KekropAnnotationParameter>
        implements ReadOnlyKekropAnnotationParameterMap {
    private static final KekropAnnotationParameterMap EMPTY_SINGLETON =
            new KekropAnnotationParameterMap(Collections.emptyMap(), true);

    @NotNull
    public static KekropAnnotationParameterMap empty() {
        return EMPTY_SINGLETON;
    }

    @NotNull
    public static KekropAnnotationParameterMap of() {
        return new KekropAnnotationParameterMap();
    }

    @NotNull
    public static KekropAnnotationParameterMap copyOf(
            @NotNull Map<String, KekropAnnotationParameter> input) {
        return new KekropAnnotationParameterMap(input);
    }

    @NotNull
    public static KekropAnnotationParameterMap copyOf(
            @NotNull ReadOnlyKekropMap<String, KekropAnnotationParameter> input) {
        return new KekropAnnotationParameterMap(input);
    }

    KekropAnnotationParameterMap() {
        super();
    }

    KekropAnnotationParameterMap(@NotNull Map<String, KekropAnnotationParameter> input) {
        super(input);
    }

    KekropAnnotationParameterMap(
            @NotNull ReadOnlyKekropMap<String, KekropAnnotationParameter> input) {
        super(input);
    }

    // Private (not protected): the class is final and external subclassing is forbidden by the
    // Strict Core Ownership rule; this constructor backs only the in-class EMPTY_SINGLETON.
    private KekropAnnotationParameterMap(
            Map<String, KekropAnnotationParameter> map, boolean readOnly) {
        super(map, readOnly);
    }
}
