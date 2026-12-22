package org.kekrop.paging;

import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import org.jetbrains.annotations.NotNull;

/**
 * One page of any paged source (PAGING-PAGE-1, PAGING-PAGE-13): the page's items plus the total item count
 * across the whole source's restriction (or every item, absent one). Immutable: {@link #items} is
 * defensively copied at construction (PAGING-PAGE-3) and {@link #map} is the only transformation,
 * producing a NEW page (PAGING-PAGE-8). It has no per-page row-count member: the client reads
 * {@code items().size()} (PAGING-PAGE-12).
 *
 * @param items      this page's rows, in the query's sort order; never {@code null} and never containing
 *                   a {@code null} element; empty (never {@code null}) once the requested page lies
 *                   past the end of the matching rows
 * @param countTotal the total number of rows matching the query's filter, across every page — never
 *                   negative
 * @param <T>        the entity (or, after {@link #map}, mapped result) type
 */
public record KekropPage<T>(@NotNull List<T> items, long countTotal) {

    /**
     * Validates and defensively copies the components, so no instance can ever hold a {@code null}
     * list, a negative total, or a list the caller can still mutate.
     *
     * @throws NullPointerException  if {@code items} is {@code null} or contains a {@code null}
     *                               element
     * @throws KekropPagingException if {@code countTotal} is negative
     */
    public KekropPage {
        Objects.requireNonNull(items, "items");
        items = List.copyOf(items);
        if (countTotal < 0) {
            throw new KekropPagingException(
                    "KekropPage rejects a negative countTotal: " + countTotal + ".");
        }
    }

    /**
     * Maps every item of this page via {@code mapper}, keeping {@link #countTotal} unchanged (PAGING-PAGE-8).
     *
     * @param mapper the per-item mapping function
     * @param <R>    the mapped result type
     * @return a NEW page carrying the mapped items and this page's own {@link #countTotal}; this page
     *         is left unchanged
     * @throws NullPointerException if {@code mapper} is {@code null}, or if it returns {@code null} for
     *                              any item (a page never holds a {@code null} element)
     */
    public <R> @NotNull KekropPage<R> map(@NotNull Function<T, R> mapper) {
        Objects.requireNonNull(mapper, "mapper");
        List<R> mapped = items.stream().map(mapper).toList();
        return new KekropPage<>(mapped, countTotal);
    }
}
