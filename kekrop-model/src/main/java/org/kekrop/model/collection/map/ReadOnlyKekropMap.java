package org.kekrop.model.collection.map;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.model.collection.list.ReadOnlyKekropList;

/**
 * Read-only view over a map-like structure used in the Kekrop framework.
 * <p>
 * Implementations expose query operations but do not allow callers to modify
 * the underlying data directly.
 *
 * @param <K> the key type
 * @param <V> the value type
 */
public interface ReadOnlyKekropMap<K, V> {
    /**
     * Returns an unmodifiable empty {@link ReadOnlyKekropMap}.
     *
     * @param <K> the key type
     * @param <V> the value type
     * @return an empty read-only map
     */
    @NotNull
    @SuppressWarnings("unchecked")
    static <K, V> ReadOnlyKekropMap<K, V> empty() {
        return (ReadOnlyKekropMap<K, V>) KekropMap.SHARED_EMPTY;
    }

    /**
     * Returns the value associated with the given key, or {@code null} if no mapping exists.
     *
     * @param key the key whose associated value is to be returned
     * @return the value for the given key, or {@code null} if absent
     */
    @Nullable
    V get(@NotNull K key);

    /**
     * Checks whether the given key is present in this map.
     *
     * @param key the key whose presence should be tested
     * @return {@code true} if the key is present, {@code false} otherwise
     */
    boolean containsKey(@NotNull K key);

    /**
     * Returns the number of key-value mappings in this map.
     *
     * @return the size of the map
     */
    int size();

    /**
     * Checks whether this map contains no key-value mappings.
     *
     * @return {@code true} if the map is empty, {@code false} otherwise
     */
    boolean isEmpty();

    /**
     * Returns an order-preserving snapshot of the values in this map as an unmodifiable
     * {@link ReadOnlyKekropList}. It is a snapshot, not a live view: it does not reflect later
     * mutations of this map. Values are returned in insertion order, mirroring {@link #keySet()},
     * so the two snapshots are positionally aligned. The order is part of the contract: callers
     * that iterate values instead of keys rely on it to produce a deterministic result.
     *
     * @return an unmodifiable KekropList snapshot of values, in insertion order
     */
    @NotNull
    ReadOnlyKekropList<V> values();

    /**
     * Returns an order-preserving snapshot of the keys contained in this map as an unmodifiable
     * {@link ReadOnlyKekropList}. It is a snapshot, not a live view: it does not reflect later
     * mutations of this map. Keys are returned in insertion order; the project ReadOnly type is
     * used instead of {@link java.util.Set} so no JDK collection leaks into the public ReadOnly
     * API, mirroring {@link #values()}.
     *
     * @return an unmodifiable KekropList snapshot of keys, in insertion order
     */
    @NotNull
    ReadOnlyKekropList<K> keySet();

    /**
     * Checks whether this map is read-only (immutable).
     *
     * @return {@code true} if the map is read-only, {@code false} otherwise
     */
    boolean isReadOnly();

    /**
     * Equality is contract-based: two read-only maps are equal when they hold the same set of
     * key-value entries, irrespective of their concrete kind. As a consequence, logically
     * unrelated map kinds compare equal whenever their entries match. This is intentional so that
     * a typed {@code empty()} singleton equals an {@code of()} instance of the same content; keep
     * it in mind when binding to this interface and using such maps as map keys or set members.
     */
    boolean equals(Object o);

    int hashCode();
}
