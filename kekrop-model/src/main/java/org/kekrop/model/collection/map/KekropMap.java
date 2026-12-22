package org.kekrop.model.collection.map;

import java.util.*;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.model.collection.list.KekropGenericList;
import org.kekrop.model.collection.list.ReadOnlyKekropList;

/**
 * Base abstract map implementation used across the Kekrop framework.
 * <p>
 * {@code KekropMap} wraps a mutable {@link Map} and implements the
 * {@link ReadOnlyKekropMap} contract to expose a read-only view to callers,
 * while still allowing controlled mutation in subclasses.
 *
 * @param <K> the key type
 * @param <V> the value type
 */
public abstract class KekropMap<K, V> implements ReadOnlyKekropMap<K, V> {
    protected static final ReadOnlyKekropMap<?, ?> SHARED_EMPTY = new ImmutableKekropMap<>();

    protected final Map<K, V> map;
    // Not final: a builder seals a populated copy via seal() once it hands the map to an
    // immutable model, closing the post-construction mutation hole (the copy-on-write
    // contract guarantees the builder never reuses the very instance it sealed).
    protected boolean readOnly;

    protected KekropMap() {
        // LinkedHashMap (not HashMap): for a byte-code generation library member iteration order
        // must be deterministic. Insertion order == declaration order, giving reproducible output
        // across runs/JDKs (golden-file bytecode verification, reproducible builds).
        this.map = new LinkedHashMap<>();
        this.readOnly = false;
    }

    /**
     * Copies {@code input} entry by entry into a new mutable map.
     *
     * @param input the entries to copy, never {@code null}
     * @throws NullPointerException if any key or value of {@code input} is {@code null}
     */
    protected KekropMap(@NotNull Map<K, V> input) {
        // See no-arg constructor: LinkedHashMap preserves deterministic iteration order.
        // Copy entry-by-entry with a per-entry null check rather than the bulk LinkedHashMap(input)
        // copy: this is the single external map path (reached via
        // KekropAnnotationMap/KekropGenericMap
        // copyOf(Map)) that could otherwise silently store a null key/value and defeat the @NotNull
        // guarantee on get()/values(), mirroring put() and the ReadOnlyKekropMap constructor.
        this.map = new LinkedHashMap<>();
        for (Map.Entry<K, V> entry : input.entrySet()) {
            this.map.put(
                    Objects.requireNonNull(entry.getKey(), "key must not be null"),
                    Objects.requireNonNull(entry.getValue(), "value must not be null"));
        }
        this.readOnly = false;
    }

    /**
     * Copies {@code input} entry by entry into a new mutable map.
     *
     * @param input the entries to copy, never {@code null}
     * @throws NullPointerException if any key or value of {@code input} is {@code null}
     */
    protected KekropMap(@NotNull ReadOnlyKekropMap<K, V> input) {
        this();
        // Copy every entry through putInternal(): a null value must fail fast via its
        // requireNonNull
        // rather than being silently dropped, which would mask a corrupt source map. putInternal()
        // is
        // called instead of the public put(): put() is overridable (KekropAnnotationMap and friends
        // do
        // override it), and calling an overridable method from a constructor lets a subclass
        // override
        // run against its own not-yet-initialized fields ([this-escape]). The private method keeps
        // the
        // null-rejection semantics while bypassing subclass overrides by design.
        for (K key : input.keySet()) {
            // null is intentionally forwarded so putInternal() fails fast (see comment above)
            putInternal(key, input.get(key));
        }
    }

    protected KekropMap(@NotNull Map<K, V> map, boolean readOnly) {
        this.map = map;
        this.readOnly = readOnly;
    }

    protected final void checkReadOnly() {
        if (readOnly) {
            throw new UnsupportedOperationException("This map is immutable");
        }
    }

    /**
     * Permanently transitions this map into a read-only state.
     * <p>
     * Builders call this on the defensive copy they pass to a model so that callers who
     * downcast a published {@code ReadOnlyKekrop*Map} view back to its mutable type still
     * cannot mutate a finished, immutable model. The transition is one-way: once sealed, a
     * map cannot be unsealed.
     */
    public void seal() {
        this.readOnly = true;
    }

    /**
     * Associates the specified value with the specified key in this map.
     *
     * @param key   the key with which the value is to be associated
     * @param value the value to be associated with the key
     * @throws NullPointerException if {@code key} or {@code value} is {@code null}
     * @throws UnsupportedOperationException if this map is read-only
     */
    public void put(@NotNull K key, @NotNull V value) {
        putInternal(key, value);
    }

    /**
     * Holds the actual insertion logic of {@link #put(Object, Object)} in a non-overridable form, so
     * that the {@link ReadOnlyKekropMap} copy constructor can populate the map without calling an
     * overridable method on a partially constructed subclass.
     * <p>
     * The parameters are {@code @Nullable} on purpose: this is the null-rejection point, and the copy
     * constructor forwards a possibly-null value into it. This differs deliberately from the
     * {@code @NotNull} helpers {@code setQName} and {@code setName}, whose callers are all {@code @NotNull}.
     */
    private void putInternal(@Nullable K key, @Nullable V value) {
        checkReadOnly();
        // Enforce non-null at insertion so the @NotNull guarantee on get()/values() is real and
        // not merely a static hint, mirroring the insertion checks already present in KekropList.
        Objects.requireNonNull(key, "key must not be null");
        Objects.requireNonNull(value, "value must not be null");
        map.put(key, value);
    }

    /**
     * Removes all mappings from this map.
     */
    public void clear() {
        checkReadOnly();
        map.clear();
    }

    /**
     * Returns the value associated with the specified key, or {@code null} if no mapping exists.
     *
     * @param key the key whose associated value is to be returned
     * @return the value for the given key, or {@code null} if absent
     */
    @Override
    @Nullable
    public V get(@NotNull K key) {
        return map.get(key);
    }

    /**
     * Checks whether the specified key is present in this map.
     *
     * @param key the key whose presence should be tested
     * @return {@code true} if the key is present, {@code false} otherwise
     */
    @Override
    public boolean containsKey(@NotNull K key) {
        return map.containsKey(key);
    }

    /**
     * Returns the number of key-value mappings contained in this map.
     *
     * @return the size of the map
     */
    @Override
    public int size() {
        return map.size();
    }

    /**
     * Checks whether this map is read-only.
     *
     * @return {@code true} if the map is read-only, {@code false} otherwise
     */
    public boolean isReadOnly() {
        return readOnly;
    }

    /**
     * Checks whether this map contains no key-value mappings.
     *
     * @return {@code true} if the map is empty, {@code false} otherwise
     */
    @Override
    public boolean isEmpty() {
        return map.isEmpty();
    }

    /**
     * Returns an order-preserving snapshot of the values contained in this map as an unmodifiable
     * {@link ReadOnlyKekropList}, in insertion order. It is a snapshot, not a live view: it does
     * not reflect later mutations of this map.
     *
     * @return an unmodifiable KekropList snapshot of values
     */
    @Override
    @NotNull
    public ReadOnlyKekropList<V> values() {
        // Return the shared empty singleton instead of allocating a fresh snapshot for
        // the common empty-map case.
        if (map.isEmpty()) {
            return ReadOnlyKekropList.empty();
        }
        // Seal the snapshot before publishing it: a caller could otherwise downcast the returned
        // ReadOnly view back to KekropGenericList and mutate it, the exact downcast hole that
        // seal() closes everywhere else a ReadOnly* view is handed out.
        KekropGenericList<V> snapshot = KekropGenericList.copyOf(new ArrayList<>(map.values()));
        snapshot.seal();
        return snapshot;
    }

    /**
     * Returns an order-preserving snapshot of the keys contained in this map as an unmodifiable
     * {@link ReadOnlyKekropList}, in insertion order. It is a snapshot, not a live view: it does
     * not reflect later mutations of this map.
     *
     * @return an unmodifiable KekropList snapshot of keys
     */
    @Override
    @NotNull
    public ReadOnlyKekropList<K> keySet() {
        // Mirror values(): return an order-preserving snapshot rather than a live view backed by
        // the
        // internal map, so the returned list cannot reflect later mutations of a still-mutable map.
        if (map.isEmpty()) {
            return ReadOnlyKekropList.empty();
        }
        // Seal the snapshot before publishing it (see values()): a caller could otherwise downcast
        // the
        // returned ReadOnly view back to KekropGenericList and mutate it.
        KekropGenericList<K> snapshot = KekropGenericList.copyOf(new ArrayList<>(map.keySet()));
        snapshot.seal();
        return snapshot;
    }

    /**
     * Equality is based on the declared map contract — the set of key-value entries — rather than
     * the exact concrete type. Any two {@code KekropMap} instances holding the same entries are
     * equal, so a typed {@code empty()} singleton and an {@code of()} instance of the same logical
     * kind compare equal regardless of which factory produced them.
     * <p>
     * <b>Cross-kind collision (footgun):</b> because the concrete kind is intentionally ignored,
     * maps of <em>unrelated</em> logical kinds also compare equal when their entries match (e.g.,
     * two empty {@code Kekrop*Map}s of different kinds). This propagates into every model node
     * whose {@code equals}/{@code hashCode} delegates to a {@code KekropMap}: do not rely on such
     * nodes being distinct across kinds when using them as {@code Set} elements or {@code Map} keys.
     */
    @Override
    public boolean equals(Object o) {
        if (!(o instanceof KekropMap<?, ?> that)) return false;
        // Ask the other instance whether it accepts this one as a comparison peer. A subclass that
        // widens the equality contract with extra state narrows canEqual to its own type, so a
        // comparison initiated from the base side is rejected too. This keeps equals() symmetric
        // across kinds: without it, base.equals(sub) would return true while sub.equals(base)
        // returns false. Mirrors KekropList.equals (commit 5c424f8).
        if (!that.canEqual(this)) return false;
        return Objects.equals(map, that.map);
    }

    /**
     * Whether {@code o} may be regarded as a comparison peer of this map from this map's own
     * perspective. The default contract is kind-agnostic (any {@code KekropMap} qualifies), matching
     * the content-based equality semantics. Subclasses that add state to {@code equals} MUST override
     * this to require their own type, otherwise {@link #equals(Object)} symmetry breaks against the
     * base class and unrelated sibling kinds.
     *
     * @param o the candidate peer, never {@code null}
     * @return {@code true} if {@code o} is an acceptable kind for equality with this map
     */
    protected boolean canEqual(@NotNull Object o) {
        return o instanceof KekropMap;
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(map);
    }

    private static final class ImmutableKekropMap<K, V> extends KekropMap<K, V> {
        private ImmutableKekropMap() {
            super(Collections.emptyMap(), true);
        }
    }
}
