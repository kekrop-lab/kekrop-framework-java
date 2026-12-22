package org.kekrop.model.ast.field.map;

import java.util.Collections;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.field.KekropField;
import org.kekrop.model.collection.map.KekropMap;

/**
 * A map implementation for storing and managing class fields.
 *
 * @param <T> the type of field stored in the map
 */
public class KekropFieldMap<T extends KekropField> extends KekropMap<String, T>
        implements ReadOnlyKekropFieldMap<T> {
    private static final KekropFieldMap<?> EMPTY_SINGLETON = new ImmutableKekropFieldMap<>();

    @NotNull
    @SuppressWarnings("unchecked")
    public static <T extends KekropField> KekropFieldMap<T> empty() {
        return (KekropFieldMap<T>) EMPTY_SINGLETON;
    }

    @NotNull
    public static <T extends KekropField> KekropFieldMap<T> of() {
        return new KekropFieldMap<>();
    }

    @NotNull
    public static <T extends KekropField> KekropFieldMap<T> copyOf(@NotNull Map<String, T> input) {
        return new KekropFieldMap<>(input);
    }

    @NotNull
    public static <T extends KekropField> KekropFieldMap<T> copyOf(
            @NotNull ReadOnlyKekropFieldMap<T> input) {
        return new KekropFieldMap<>(input);
    }

    KekropFieldMap() {
        super();
    }

    KekropFieldMap(@NotNull Map<String, T> input) {
        super(input);
    }

    KekropFieldMap(@NotNull ReadOnlyKekropFieldMap<T> input) {
        super(input);
    }

    @Override
    public void put(@NotNull String key, @NotNull T value) {
        super.put(key, value);
    }

    private static final class ImmutableKekropFieldMap<E extends KekropField>
            extends KekropFieldMap<E> {
        private ImmutableKekropFieldMap() {
            super(Collections.emptyMap(), true);
        }
    }

    protected KekropFieldMap(Map<String, T> map, boolean readOnly) {
        super(map, readOnly);
    }
}
