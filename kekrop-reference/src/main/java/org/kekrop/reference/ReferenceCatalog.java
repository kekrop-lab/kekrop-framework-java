package org.kekrop.reference;

import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The immutable result of merging every registered enum into its collections: one key-ordered collection
 * per interface that extends {@link KekropReference} (REFERENCE-COLLECTION-1, REFERENCE-ORDERING-1). Built
 * once and never mutated afterwards.
 */
final class ReferenceCatalog {

    /**
     * One collection: elements ordered by key, plus a by-key index. The index is the very same
     * {@code TreeMap} that detected duplicates (REFERENCE-ORDERING-3).
     */
    private record Collected(
            @NotNull List<KekropReference<?>> ordered,
            @NotNull NavigableMap<Object, KekropReference<?>> byKey) {}

    private static final Collected EMPTY =
            new Collected(List.of(), Collections.emptyNavigableMap());

    private final Map<Class<?>, Collected> collections;

    private ReferenceCatalog(@NotNull Map<Class<?>, Collected> collections) {
        this.collections = collections;
    }

    /**
     * Builds the catalog from {@code enumClasses}.
     *
     * <p>The same class listed twice is one contributor (REFERENCE-COLLECTION-5). Classes are processed in
     * class-name order, so the outcome never depends on the {@code ServiceLoader} discovery order
     * (REFERENCE-ORDERING-2).
     *
     * @param enumClasses every registered enum class
     * @return the immutable catalog
     * @throws KekropReferenceException if a class is not a reference enum, a key is {@code null} or not
     *                                  mutually comparable, or two constants share a key in one collection
     */
    static @NotNull ReferenceCatalog of(@NotNull Collection<? extends Class<?>> enumClasses) {
        Set<Class<?>> sorted = new TreeSet<>(Comparator.comparing(Class::getName));
        sorted.addAll(enumClasses);

        Map<Class<?>, NavigableMap<Object, KekropReference<?>>> building = new HashMap<>();
        for (Class<?> enumClass : sorted) {
            List<Class<?>> targets = collectionsOf(enumClass);
            for (Object constant : enumClass.getEnumConstants()) {
                KekropReference<?> element = (KekropReference<?>) constant;
                // key() is read once per constant, then fanned out to every collection it belongs
                // to.
                @Nullable Object key = untrustedKey(element);
                if (key == null) {
                    throw new KekropReferenceException(
                            "Reference enum constant "
                                    + describe(element)
                                    + " returned a null key() — every reference key must be non-null.");
                }
                for (Class<?> target : targets) {
                    put(building, target, key, element);
                }
            }
        }

        Map<Class<?>, Collected> frozen = new HashMap<>();
        building.forEach((type, byKey) ->
                frozen.put(
                        type,
                        new Collected(
                                List.copyOf(byKey.values()),
                                Collections.unmodifiableNavigableMap(byKey))));
        return new ReferenceCatalog(Map.copyOf(frozen));
    }

    /**
     * Reads {@code element.key()} as nullable: the contract says non-null, but an enum is user code, so the
     * catalog verifies it at the trust boundary instead of relying on the annotation.
     */
    // INFRA-SUPPRESS-4: key() is declared non-null but implemented by the user's enum (trust
    // boundary); the caller's null guard stays.
    @SuppressWarnings("DataFlowIssue")
    private static @Nullable Object untrustedKey(@NotNull KekropReference<?> element) {
        return element.key();
    }

    @SuppressWarnings("unchecked")
    private static void put(
            @NotNull Map<Class<?>, NavigableMap<Object, KekropReference<?>>> building,
            @NotNull Class<?> target,
            @NotNull Object key,
            @NotNull KekropReference<?> element) {
        // Natural ordering of K. The raw Comparable cast is safe: KekropReference bounds K to
        // Comparable. Two keys of unrelated types (a generic element interface used with two
        // different
        // K) are a contract violation reported by name, not a bare ClassCastException.
        NavigableMap<Object, KekropReference<?>> collection =
                building.computeIfAbsent(
                        target,
                        t -> new TreeMap<>((a, b) -> ((Comparable<Object>) a).compareTo(b)));
        KekropReference<?> clash;
        try {
            clash = collection.putIfAbsent(key, element);
        } catch (ClassCastException e) {
            throw new KekropReferenceException(
                    "Reference collection '"
                            + target.getName()
                            + "' mixes keys of unrelated types: cannot compare key "
                            + quote(key)
                            + " of "
                            + describe(element)
                            + " with the keys already registered. Every enum contributing to"
                            + " one collection must use the same key type.",
                    e);
        }
        if (clash != null) {
            throw new KekropReferenceException(
                    "Duplicate key "
                            + quote(key)
                            + " in reference collection '"
                            + target.getName()
                            + "': claimed by both "
                            + describe(clash)
                            + " and "
                            + describe(element)
                            + ". Keys must be unique across every enum contributing to one"
                            + " collection.");
        }
    }

    /**
     * Returns every interface in {@code enumClass}'s hierarchy that extends {@link KekropReference},
     * {@link KekropReference} itself excluded.
     */
    private static @NotNull List<Class<?>> collectionsOf(@NotNull Class<?> enumClass) {
        if (!enumClass.isEnum()) {
            throw new KekropReferenceException(
                    "Reference registration names '"
                            + enumClass.getName()
                            + "', which is not an enum class — @ReferenceData applies to enums only.");
        }
        if (!KekropReference.class.isAssignableFrom(enumClass)) {
            throw new KekropReferenceException(
                    "Reference enum '"
                            + enumClass.getName()
                            + "' does not implement "
                            + KekropReference.class.getName()
                            + " (directly or through an application interface).");
        }
        Set<Class<?>> found = new LinkedHashSet<>();
        Deque<Class<?>> pending = new ArrayDeque<>();
        for (Class<?> c = enumClass; c != null; c = c.getSuperclass()) {
            pending.addAll(List.of(c.getInterfaces()));
        }
        while (!pending.isEmpty()) {
            Class<?> candidate = pending.poll();
            if (candidate != KekropReference.class
                    && KekropReference.class.isAssignableFrom(candidate)
                    && found.add(candidate)) {
                pending.addAll(List.of(candidate.getInterfaces()));
            }
        }
        if (found.isEmpty()) {
            throw new KekropReferenceException(
                    "Reference enum '"
                            + enumClass.getName()
                            + "' implements "
                            + KekropReference.class.getName()
                            + " directly and no interface"
                            + " extending it — the collection is identified by such an application interface"
                            + " (e.g. Permission extends KekropReference<String>), so there is none to register"
                            + " it under.");
        }
        return List.copyOf(found);
    }

    /**
     * Returns the element of {@code type} with {@code key}, or {@code null} when there is none — also
     * when {@code key} is of a type the collection's keys cannot be compared with.
     *
     * @param type the collection's element interface
     * @param key  the key to look up
     * @return the element, or {@code null}
     */
    @Nullable
    KekropReference<?> get(@NotNull Class<?> type, @NotNull Object key) {
        try {
            return collections.getOrDefault(type, EMPTY).byKey().get(key);
        } catch (ClassCastException e) {
            // A key of a type the collection's keys are not comparable with cannot be present.
            return null;
        }
    }

    /**
     * Returns every element of {@code type} ordered by key — an immutable list, empty for a type nobody
     * contributed to.
     *
     * @param type the collection's element interface
     * @return the elements, never {@code null}
     */
    @NotNull
    List<KekropReference<?>> all(@NotNull Class<?> type) {
        return collections.getOrDefault(type, EMPTY).ordered();
    }

    private static @NotNull String describe(@NotNull KekropReference<?> element) {
        Enum<?> constant = (Enum<?>) element;
        return constant.getDeclaringClass().getName() + "." + constant.name();
    }

    private static @NotNull String quote(@NotNull Object key) {
        return "'" + key + "'";
    }
}
