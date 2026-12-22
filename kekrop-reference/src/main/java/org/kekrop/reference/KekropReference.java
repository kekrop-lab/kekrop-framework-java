package org.kekrop.reference;

import org.jetbrains.annotations.NotNull;

/**
 * The contract of one element of a reference-data collection (REFERENCE-CONTRACT-1): an application
 * declares its own element interface extending this one, and every {@link ReferenceData @ReferenceData}
 * enum implementing it, from any module on the classpath, is merged into the one collection
 * {@link References} serves under that interface type.
 *
 * <p>The collection is ordered by {@link #key()} (REFERENCE-ORDERING-1); every enum contributing to one
 * collection must use the same key type.
 *
 * @param <K> the key type; natural ordering defines the collection's order
 */
public interface KekropReference<K extends Comparable<? super K>> {

    /**
     * Returns the key identifying this element within its collection.
     *
     * <p>Must be non-{@code null}, stable for the life of the process and unique (by natural ordering)
     * across every enum contributing to the same collection (REFERENCE-CONTRACT-2); a {@code null} key or
     * a duplicate fails the load with a {@link KekropReferenceException} naming the constant(s) involved.
     *
     * @return this element's key, never {@code null}
     */
    @NotNull
    K key();
}
