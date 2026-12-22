package org.kekrop.model.collection.list;

import java.util.NoSuchElementException;
import org.jetbrains.annotations.NotNull;

public interface ReadOnlyKekropList<ListElement> extends Iterable<ListElement> {
    /**
     * Returns an unmodifiable empty {@link ReadOnlyKekropList}.
     *
     * @param <T> the type of elements in the list
     * @return an empty read-only list
     */
    @NotNull
    @SuppressWarnings("unchecked")
    static <T> ReadOnlyKekropList<T> empty() {
        return (ReadOnlyKekropList<T>) KekropList.SHARED_EMPTY;
    }

    /**
     * Returns an unmodifiable {@link ReadOnlyKekropList} containing the elements of the given collection.
     * <p>
     * The returned list is a snapshot of the source collection at the time of invocation.
     * Any attempt to modify the returned list (if cast to a mutable type) or using it in a way
     * that assumes mutability will not be supported by the underlying implementation.
     *
     * @param <T>        the type of elements in the list
     * @param collection the collection from which elements are to be copied
     * @return an unmodifiable {@link ReadOnlyKekropList} containing the elements of the specified collection
     * @throws NullPointerException if the collection or any of its elements are null
     */
    @NotNull
    static <T> ReadOnlyKekropList<T> copyOf(@NotNull ReadOnlyKekropList<? extends T> collection) {
        // Seal the snapshot before publishing it as a ReadOnlyKekropList: otherwise a caller could
        // downcast the returned instance back to KekropGenericList and mutate a list advertised as
        // read-only, the exact downcast hole seal() closes everywhere else a ReadOnly* view
        // escapes.
        KekropGenericList<T> snapshot = KekropGenericList.copyOf(collection);
        snapshot.seal();
        return snapshot;
    }

    /**
     * Returns the element at the specified position in this list.
     *
     * @param index index of the element to return
     * @return the element at the given index
     * @throws IndexOutOfBoundsException if the index is out of range
     */
    @NotNull
    ListElement get(int index) throws IndexOutOfBoundsException;

    /**
     * Returns the first element of this list.
     *
     * @return the first element
     * @throws NoSuchElementException if the list is empty
     */
    @NotNull
    ListElement getFirst() throws NoSuchElementException;

    /**
     * Returns the number of elements in this list.
     *
     * @return the size of the collection
     */
    int size();

    /**
     * Checks whether this list contains no elements.
     *
     * @return {@code true} if the list is empty, {@code false} otherwise
     */
    boolean isEmpty();

    /**
     * Checks whether this list contains the specified element.
     *
     * @param element the element to check for
     * @return {@code true} if the element is present, {@code false} otherwise
     */
    boolean contains(@NotNull ListElement element);

    /**
     * Checks whether this list is read-only (immutable).
     *
     * @return {@code true} if the list is read-only, {@code false} otherwise
     */
    boolean isReadOnly();

    /**
     * Equality is contract-based: two read-only lists are equal when they hold the same elements
     * in the same order, irrespective of their concrete kind. As a consequence, logically
     * unrelated list kinds (e.g. a method list and an expression list) compare equal whenever
     * their contents match. This is intentional so that a typed {@code empty()} singleton equals
     * an {@code of()} instance of the same content; keep it in mind when binding to this interface
     * and using such lists as map keys or set members.
     */
    boolean equals(Object o);

    int hashCode();
}
