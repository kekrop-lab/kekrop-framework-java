package org.kekrop.model.ast.class_.map;

import java.util.Collections;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.class_.KekropClassBuilder;
import org.kekrop.model.collection.map.KekropMap;

/**
 * A map implementation for storing and managing {@link KekropClassBuilder} instances.
 */
public final class KekropClassBuilderMap extends KekropMap<String, KekropClassBuilder<?, ?, ?>>
        implements ReadOnlyKekropClassBuilderMap {
    private static final KekropClassBuilderMap EMPTY_SINGLETON =
            new KekropClassBuilderMap(Collections.emptyMap(), true);

    @NotNull
    public static KekropClassBuilderMap empty() {
        return EMPTY_SINGLETON;
    }

    @NotNull
    public static KekropClassBuilderMap of() {
        return new KekropClassBuilderMap();
    }

    @NotNull
    public static KekropClassBuilderMap copyOf(
            @NotNull Map<String, KekropClassBuilder<?, ?, ?>> input) {
        if (input.isEmpty()) {
            return empty();
        }
        return new KekropClassBuilderMap(input);
    }

    @NotNull
    public static KekropClassBuilderMap copyOf(@NotNull ReadOnlyKekropClassBuilderMap input) {
        if (input == EMPTY_SINGLETON) {
            return EMPTY_SINGLETON;
        }
        if (input.isEmpty()) {
            return empty();
        }
        return new KekropClassBuilderMap(input);
    }

    KekropClassBuilderMap() {
        super();
    }

    KekropClassBuilderMap(@NotNull Map<String, KekropClassBuilder<?, ?, ?>> input) {
        super(input);
    }

    KekropClassBuilderMap(@NotNull ReadOnlyKekropClassBuilderMap input) {
        super(input);
    }

    @Override
    public void put(@NotNull String key, @NotNull KekropClassBuilder<?, ?, ?> value) {
        super.put(key, value);
    }

    // Private (not protected): the class is final and external subclassing is forbidden by the
    // Strict Core Ownership rule; this constructor backs only the in-class EMPTY_SINGLETON.
    private KekropClassBuilderMap(Map<String, KekropClassBuilder<?, ?, ?>> map, boolean readOnly) {
        super(map, readOnly);
    }
}
