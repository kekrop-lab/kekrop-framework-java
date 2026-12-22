package org.kekrop.reference;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.ServiceConfigurationError;
import java.util.ServiceLoader;
import java.util.function.Predicate;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.paging.KekropPage;
import org.kekrop.paging.KekropPagingException;
import org.kekrop.paging.PageArguments;

/**
 * The static entry point for reading reference data: lookup by key, the whole collection, and pages of it
 * (REFERENCE-LOOKUP-1, REFERENCE-LOOKUP-3, REFERENCE-PAGING-1).
 *
 * <p>A collection is identified by its element interface, the type that extends {@link KekropReference},
 * and holds every {@link ReferenceData @ReferenceData} enum constant implementing it
 * (REFERENCE-COLLECTION-1). Everything is loaded lazily on first access, exactly once, from every
 * {@link ReferenceRegistration} the class loader that loaded this class can see (REFERENCE-LOADING-1,
 * REFERENCE-LOADING-6); a duplicate key fails that load (REFERENCE-FAILURE-1). A type nobody contributed
 * to is an empty collection (REFERENCE-COLLECTION-4).
 */
public final class References {

    private static final Once<ReferenceCatalog> CATALOG = new Once<>(References::discover);

    private References() {}

    /**
     * Looks up the element of {@code type} whose key equals {@code key}, in the natural ordering of the
     * key type (the same comparison the collection was built with).
     *
     * @param type the collection's element interface
     * @param key  the key to look up
     * @param <K>  the key type
     * @param <T>  the element type
     * @return the element, or {@code null} when the collection has none with that key
     * @throws NullPointerException     if {@code type} or {@code key} is {@code null}, before the
     *                                  collections are touched
     * @throws KekropReferenceException if loading the collections fails (e.g. a duplicate key)
     */
    public static <K extends Comparable<? super K>, T extends KekropReference<K>> @Nullable T get(
            @NotNull Class<T> type, @NotNull K key) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(key, "key");
        // The cast is safe: an element registered under `type` implements `type` by construction.
        return type.cast(CATALOG.get().get(type, key));
    }

    /**
     * Reports whether the collection of {@code type} holds an element with {@code key}.
     *
     * @param type the collection's element interface
     * @param key  the key to look for
     * @param <K>  the key type
     * @param <T>  the element type
     * @return {@code true} if such an element exists
     * @throws NullPointerException     if {@code type} or {@code key} is {@code null}
     * @throws KekropReferenceException if loading the collections fails (e.g. a duplicate key)
     */
    public static <K extends Comparable<? super K>, T extends KekropReference<K>> boolean contains(
            @NotNull Class<T> type, @NotNull K key) {
        return get(type, key) != null;
    }

    /**
     * Returns every element of the collection of {@code type}, ordered by key.
     *
     * @param type the collection's element interface
     * @param <T>  the element type
     * @return an immutable list, never {@code null}; empty when nothing contributed to {@code type}
     * @throws NullPointerException     if {@code type} is {@code null}
     * @throws KekropReferenceException if loading the collections fails (e.g. a duplicate key)
     */
    @SuppressWarnings("unchecked")
    public static <T extends KekropReference<?>> @NotNull List<T> all(@NotNull Class<T> type) {
        Objects.requireNonNull(type, "type");
        // Unchecked but safe: every element registered under `type` implements `type`, and the list
        // is
        // immutable, so nothing of another type can ever be added through the widened view.
        return (List<T>) CATALOG.get().all(type);
    }

    /**
     * Returns one page of the collection of {@code type}, ordered by key (REFERENCE-PAGING-1,
     * REFERENCE-PAGING-2, REFERENCE-PAGING-6).
     *
     * @param type the collection's element interface
     * @param page the 0-based page number, {@code >= 0}
     * @param size the page size, {@code >= 1}
     * @param <T>  the element type
     * @return the requested page and the total element count, never {@code null}
     * @throws KekropPagingException    if {@code page < 0} or {@code size < 1}
     * @throws NullPointerException     if {@code type} is {@code null}
     * @throws KekropReferenceException if loading the collections fails (e.g. a duplicate key)
     */
    public static <T extends KekropReference<?>> @NotNull KekropPage<T> page(
            @NotNull Class<T> type, int page, int size) {
        return page(type, element -> true, page, size);
    }

    /**
     * Returns one page of the elements of {@code type} that match {@code filter}, ordered by key. The
     * filter is applied before paging, so {@link KekropPage#countTotal()} counts the matching elements only,
     * and is called once per element of the collection, in key order, on the calling thread
     * (REFERENCE-PAGING-4, REFERENCE-PAGING-5); it should be side-effect free.
     *
     * @param type   the collection's element interface
     * @param filter which elements to keep
     * @param page   the 0-based page number, {@code >= 0}
     * @param size   the page size, {@code >= 1}
     * @param <T>    the element type
     * @return the requested page of the matching elements and their total count, never {@code null}
     * @throws KekropPagingException    if {@code page < 0} or {@code size < 1}
     * @throws NullPointerException     if {@code type} or {@code filter} is {@code null}: the filter
     *                                  is checked before {@code page} and {@code size}, the type after
     *                                  them
     * @throws KekropReferenceException if loading the collections fails (e.g. a duplicate key)
     */
    public static <T extends KekropReference<?>> @NotNull KekropPage<T> page(
            @NotNull Class<T> type, @NotNull Predicate<? super T> filter, int page, int size) {
        Objects.requireNonNull(filter, "filter");
        // The one shared rule (kekrop-paging) KekropQuery#fetchPage applies too — same check, same
        // messages, same exception type, so a caller sees one contract whichever source it pages.
        PageArguments.require(page, size);
        List<T> matching = new ArrayList<>();
        for (T element : all(type)) {
            if (filter.test(element)) {
                matching.add(element);
            }
        }
        // long arithmetic: a large page * size product must not overflow int.
        long from = (long) page * (long) size;
        if (from >= matching.size()) {
            return new KekropPage<>(List.of(), matching.size());
        }
        int end = (int) Math.min(matching.size(), from + size);
        return new KekropPage<>(matching.subList((int) from, end), matching.size());
    }

    /**
     * Forces the one-time load now, so a broken registration fails here instead of at first access.
     * Called by {@link KekropReferenceModule#init}.
     *
     * @throws KekropReferenceException if loading the collections fails (e.g. a duplicate key)
     */
    static void ensureLoaded() {
        CATALOG.get();
    }

    private static @NotNull ReferenceCatalog discover() {
        List<Class<?>> enumClasses = new ArrayList<>();
        try {
            for (ReferenceRegistration registration :
                    ServiceLoader.load(
                            ReferenceRegistration.class, References.class.getClassLoader())) {
                enumClasses.add(registration.enumClass());
            }
        } catch (ServiceConfigurationError e) {
            // A malformed or unloadable META-INF/services entry: name the SPI rather than leak a
            // bare Error.
            throw new KekropReferenceException(
                    "Discovering "
                            + ReferenceRegistration.class.getName()
                            + " implementations via ServiceLoader failed: "
                            + e.getMessage(),
                    e);
        }
        return ReferenceCatalog.of(enumClasses);
    }
}
