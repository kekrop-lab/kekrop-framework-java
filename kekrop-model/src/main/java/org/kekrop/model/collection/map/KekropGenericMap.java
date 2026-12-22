package org.kekrop.model.collection.map;

import java.util.Map;
import org.jetbrains.annotations.NotNull;

/**
 * A generic implementation of {@link KekropMap} for storing arbitrary key-value pairs.
 */
public final class KekropGenericMap<K, V> extends KekropMap<K, V> {

    @NotNull
    @SuppressWarnings("unchecked")
    public static <K, V> ReadOnlyKekropMap<K, V> empty() {
        return (ReadOnlyKekropMap<K, V>) KekropMap.SHARED_EMPTY;
    }

    @NotNull
    public static <K, V> KekropGenericMap<K, V> of() {
        return new KekropGenericMap<>();
    }

    @NotNull
    public static <K, V> KekropGenericMap<K, V> copyOf(@NotNull Map<K, V> input) {
        return new KekropGenericMap<>(input);
    }

    @NotNull
    public static <K, V> KekropGenericMap<K, V> copyOf(@NotNull ReadOnlyKekropMap<K, V> input) {
        return new KekropGenericMap<>(input);
    }

    KekropGenericMap() {
        super();
    }

    KekropGenericMap(@NotNull Map<K, V> input) {
        super(input);
    }

    KekropGenericMap(@NotNull ReadOnlyKekropMap<K, V> input) {
        super(input);
    }
}
