package org.kekrop.model.ast.class_.map;

import java.util.Collections;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.collection.map.KekropMap;

/**
 * A map implementation for storing and managing {@link KekropClass} instances.
 */
public final class KekropClassMap extends KekropMap<String, KekropClass<?>>
        implements ReadOnlyKekropClassMap {
    private static final KekropClassMap EMPTY_SINGLETON =
            new KekropClassMap(Collections.emptyMap(), true);

    @NotNull
    public static KekropClassMap empty() {
        return EMPTY_SINGLETON;
    }

    @NotNull
    public static KekropClassMap of() {
        return new KekropClassMap();
    }

    @NotNull
    public static KekropClassMap copyOf(@NotNull Map<String, KekropClass<?>> input) {
        return new KekropClassMap(input);
    }

    @NotNull
    public static KekropClassMap copyOf(@NotNull ReadOnlyKekropClassMap input) {
        return new KekropClassMap(input);
    }

    KekropClassMap() {
        super();
    }

    KekropClassMap(@NotNull Map<String, KekropClass<?>> input) {
        super(input);
    }

    KekropClassMap(@NotNull ReadOnlyKekropClassMap input) {
        super(input);
    }

    @Override
    public void put(@NotNull String key, @NotNull KekropClass<?> value) {
        super.put(key, value);
    }

    // Private (not protected): the class is final and external subclassing is forbidden by the
    // Strict Core Ownership rule; this constructor backs only the in-class EMPTY_SINGLETON.
    private KekropClassMap(Map<String, KekropClass<?>> map, boolean readOnly) {
        super(map, readOnly);
    }
}
