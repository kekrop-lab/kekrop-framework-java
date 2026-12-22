package org.kekrop.model.collection.list;

import java.util.*;
import org.jetbrains.annotations.NotNull;

/**
 * A generic list implementation {@code KekropList} backed by a {@link List}, providing
 * extended functionality while supporting immutability and read-only views. This class
 * is designed to handle custom modifications and common operations more flexibly
 * while maintaining consistency with standard Java collections.
 *
 * @param <ListElement> the type of elements stored in the KekropList
 */
public abstract class KekropList<ListElement> implements ReadOnlyKekropList<ListElement> {

    protected final List<ListElement> list;
    // Not final: a builder seals a populated copy via seal() once it hands the list to an
    // immutable model, closing the post-construction mutation hole (the copy-on-write
    // contract guarantees the builder never reuses the very instance it sealed).
    protected boolean readOnly;

    protected KekropList() {
        this.list = new ArrayList<>();
        this.readOnly = false;
    }

    protected KekropList(@NotNull Collection<ListElement> collection) {
        // Copy element-by-element with requireNonNull (not bulk new ArrayList<>(collection)) so the
        // bulk path honors the documented NPE contract and the @NotNull element invariant relied on
        // by get()/getFirst(), mirroring add().
        this.list = new ArrayList<>(collection.size());
        for (ListElement element : collection) {
            Objects.requireNonNull(element, "element must not be null");
            this.list.add(element);
        }
        this.readOnly = false;
    }

    protected KekropList(@NotNull ReadOnlyKekropList<? extends ListElement> input) {
        this.list = new ArrayList<>();
        for (ListElement element : input) {
            // Enforce non-null per element so the bulk-copy path cannot silently store a null and
            // break the @NotNull guarantee on get()/getFirst(), mirroring add().
            Objects.requireNonNull(element, "element must not be null");
            this.list.add(element);
        }
        this.readOnly = false;
    }

    @SafeVarargs
    protected KekropList(ListElement @NotNull ... input) {
        // Copy element-by-element with requireNonNull (not bulk new
        // ArrayList<>(Arrays.asList(input)))
        // so this varargs path honors the documented NPE contract and the @NotNull element
        // invariant
        // relied on by get()/getFirst(), mirroring the Collection/ReadOnlyKekropList constructors.
        this.list = new ArrayList<>(input.length);
        for (ListElement element : input) {
            Objects.requireNonNull(element, "element must not be null");
            this.list.add(element);
        }
        this.readOnly = false;
    }

    protected KekropList(@NotNull List<ListElement> list, boolean readOnly) {
        this.list = list;
        this.readOnly = readOnly;
    }

    protected final void checkReadOnly() {
        if (readOnly) {
            throw new UnsupportedOperationException("This list is immutable");
        }
    }

    /**
     * Permanently transitions this list into a read-only state.
     * <p>
     * Builders call this on the defensive copy they pass to a model so that callers who
     * downcast a published {@code ReadOnlyKekrop*List} view back to its mutable type still
     * cannot mutate a finished, immutable model. The transition is one-way: once sealed a
     * list cannot be unsealed.
     */
    public void seal() {
        this.readOnly = true;
    }

    /**
     * Adds an element to the beginning of the collection.
     *
     * @param element the element to add
     */
    public void addFirst(@NotNull ListElement element) {
        checkReadOnly();
        // Enforce non-null at insertion so the @NotNull guarantee on get()/getFirst() is real
        // and not merely a static hint.
        Objects.requireNonNull(element, "element must not be null");
        list.addFirst(element);
    }

    /**
     * Adds all elements of the given list to the beginning of this collection,
     * preserving their original order.
     *
     * @param input the list whose elements should be added
     */
    public void addFirst(@NotNull ReadOnlyKekropList<ListElement> input) {
        checkReadOnly();
        // Iterate via the ReadOnly interface (not the concrete .list field) so a caller holding a
        // ReadOnly view need not downcast. Buffer first to insert the elements at the front in
        // their original order, enforcing non-null per element so the @NotNull guarantee on
        // get()/getFirst() cannot be defeated by a bulk insert.
        List<ListElement> toPrepend = new ArrayList<>();
        for (ListElement element : input) {
            Objects.requireNonNull(element, "element must not be null");
            toPrepend.add(element);
        }
        list.addAll(0, toPrepend);
    }

    /**
     * Adds an element to the end of the collection.
     *
     * @param element the element to add
     */
    public void add(@NotNull ListElement element) {
        checkReadOnly();
        // Enforce non-null at insertion so the @NotNull guarantee on get()/getFirst() is real
        // and not merely a static hint.
        Objects.requireNonNull(element, "element must not be null");
        list.add(element);
    }

    /**
     * Removes all elements from the collection.
     */
    public void clear() {
        checkReadOnly();
        list.clear();
    }

    /**
     * Appends all elements of the given read-only list to the end of this list.
     *
     * @param list the list whose elements should be appended
     */
    public void addAll(@NotNull ReadOnlyKekropList<ListElement> list) {
        checkReadOnly();
        if (list.isEmpty()) {
            return;
        }
        for (ListElement element : list) {
            // Enforce non-null per element through the bulk path too, so the @NotNull guarantee on
            // get()/getFirst() cannot be defeated by inserting a null in bulk.
            Objects.requireNonNull(element, "element must not be null");
            this.list.add(element);
        }
    }

    /**
     * Replaces the contents of this list with the elements of the given list.
     *
     * @param list the source list whose elements should become the new content
     */
    public void replaceAll(@NotNull ReadOnlyKekropList<ListElement> list) {
        checkReadOnly();
        clear();
        addAll(list);
    }

    /**
     * Returns the element at the specified position in this list.
     *
     * @param index index of the element to return
     * @return the element at the given index
     * @throws IndexOutOfBoundsException if the index is out of range
     */
    @NotNull
    public ListElement get(int index) throws IndexOutOfBoundsException {
        return list.get(index);
    }

    /**
     * Returns the first element of this list.
     *
     * @return the first element
     * @throws NoSuchElementException if the list is empty
     */
    @Override
    @NotNull
    public ListElement getFirst() throws NoSuchElementException {
        return list.getFirst();
    }

    /**
     * Returns the number of elements in this list.
     *
     * @return the size of the collection
     */
    public int size() {
        return list.size();
    }

    /**
     * Checks whether this list is read-only.
     *
     * @return {@code true} if the list is read-only, {@code false} otherwise
     */
    public boolean isReadOnly() {
        return readOnly;
    }

    /**
     * Checks whether this list contains no elements.
     *
     * @return {@code true} if the list is empty, {@code false} otherwise
     */
    public boolean isEmpty() {
        return list.isEmpty();
    }

    /**
     * Checks whether this list contains the specified element.
     *
     * @param element the element to check for
     * @return {@code true} if the element is present, {@code false} otherwise
     */
    public boolean contains(@NotNull ListElement element) {
        return list.contains(element);
    }

    /**
     * Returns an iterator over the elements in this list.
     *
     * @return an iterator
     */
    @Override
    public @NotNull Iterator<ListElement> iterator() {
        // Hand out a non-removing iterator: a caller holding a ReadOnly view of a populated
        // model collection must not be able to mutate it through iterator().remove().
        return Collections.unmodifiableList(list).iterator();
    }

    /**
     * Equality is based on the declared list contract — size and ordered elements — rather than
     * the exact concrete type. Any two {@code KekropList} instances holding the same elements in
     * the same order are equal, so a typed {@code empty()} singleton and an {@code of()} instance
     * of the same logical kind compare equal regardless of which factory produced them.
     * <p>
     * <b>Cross-kind collision (footgun):</b> because the concrete kind is intentionally ignored,
     * lists of <em>unrelated</em> logical kinds also compare equal when their ordered contents
     * match (e.g. an empty {@code KekropMethodList} equals an empty {@code KekropExpressionList}).
     * This propagates into every model node whose {@code equals}/{@code hashCode} delegates to a
     * {@code KekropList}: do not rely on such nodes being distinct across kinds when using them as
     * {@code Set} elements or {@code Map} keys.
     */
    @Override
    public boolean equals(Object o) {
        if (!(o instanceof KekropList<?> that)) return false;
        // Ask the other instance whether it accepts this one as a comparison peer. A subclass that
        // widens the equality contract with extra state (e.g. KekropModifierList.accessLevel)
        // narrows
        // canEqual to its own type, so a comparison initiated from the base side is rejected too.
        // This
        // keeps equals() symmetric across kinds: without it, base.equals(modifierList) would return
        // true while modifierList.equals(base) returns false.
        if (!that.canEqual(this)) return false;
        return Objects.equals(list, that.list);
    }

    /**
     * Whether {@code o} may be regarded as a comparison peer of this list from this list's own
     * perspective. The default contract is kind-agnostic (any {@code KekropList} qualifies), matching
     * the content-based equality semantics. Subclasses that add state to {@code equals} MUST override
     * this to require their own type, otherwise {@link #equals(Object)} symmetry breaks against the
     * base class and unrelated sibling kinds.
     *
     * @param o the candidate peer, never {@code null}
     * @return {@code true} if {@code o} is an acceptable kind for equality with this list
     */
    protected boolean canEqual(@NotNull Object o) {
        return o instanceof KekropList;
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(list);
    }

    private static final class ImmutableKekropList<E> extends KekropList<E> {
        private ImmutableKekropList() {
            super(Collections.emptyList(), true);
        }
    }

    protected static final ReadOnlyKekropList<?> SHARED_EMPTY = new ImmutableKekropList<>();
}
