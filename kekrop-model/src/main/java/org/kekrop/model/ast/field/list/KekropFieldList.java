package org.kekrop.model.ast.field.list;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.exception.KekropDuplicateException;
import org.kekrop.model.ast.field.KekropVariable;
import org.kekrop.model.collection.list.KekropList;
import org.kekrop.model.collection.list.ReadOnlyKekropList;

/**
 * A mutable list of {@link KekropVariable} elements that ensures no duplicate names.
 *
 * @param <T> the type of variable contained in this list
 */
public class KekropFieldList<T extends KekropVariable> extends KekropList<T>
        implements ReadOnlyKekropFieldList<T> {
    private static final KekropFieldList<?> EMPTY_SINGLETON = new ImmutableKekropFieldList<>();

    @NotNull
    @SuppressWarnings("unchecked")
    public static <T extends KekropVariable> KekropFieldList<T> empty() {
        return (KekropFieldList<T>) EMPTY_SINGLETON;
    }

    @NotNull
    public static <T extends KekropVariable> KekropFieldList<T> of() {
        return new KekropFieldList<>();
    }

    // javac fails to honor @SafeVarargs when the varargs array carries a TYPE_USE annotation on a
    // non-reifiable component (verified standalone repro, JDK 21); targeted suppression per user
    // decision 2026-08-01.
    @SafeVarargs
    @SuppressWarnings("varargs")
    @NotNull
    public static <T extends KekropVariable> KekropFieldList<T> of(T @NotNull ... input) {
        return new KekropFieldList<>(input);
    }

    @NotNull
    public static <T extends KekropVariable> KekropFieldList<T> copyOf(
            @NotNull Collection<T> collection) {
        return new KekropFieldList<>(collection);
    }

    @NotNull
    public static <T extends KekropVariable> KekropFieldList<T> copyOf(@NotNull List<T> list) {
        return new KekropFieldList<>(list);
    }

    @NotNull
    public static <T extends KekropVariable> KekropFieldList<T> copyOf(
            @NotNull ReadOnlyKekropFieldList<T> input) {
        return new KekropFieldList<>(input);
    }

    @NotNull
    public static <T extends KekropVariable> KekropFieldList<T> copyOf(
            @NotNull ReadOnlyKekropList<T> input) {
        return new KekropFieldList<>(input);
    }

    KekropFieldList() {
        super();
    }

    KekropFieldList(@NotNull Collection<T> collection) {
        this();
        for (T element : collection) {
            add(element);
        }
    }

    KekropFieldList(@NotNull List<T> list) {
        super(list);
    }

    KekropFieldList(@NotNull ReadOnlyKekropFieldList<T> input) {
        super(input);
    }

    KekropFieldList(@NotNull ReadOnlyKekropList<T> input) {
        super(input);
    }

    // javac fails to honor @SafeVarargs when the varargs array carries a TYPE_USE annotation on a
    // non-reifiable component (verified standalone repro, JDK 21); targeted suppression per user
    // decision 2026-08-01.
    @SafeVarargs
    @SuppressWarnings("varargs")
    KekropFieldList(T @NotNull ... input) {
        super(input);
    }

    /**
     * Adds an element to the list.
     *
     * @param element the element to add
     * @throws KekropDuplicateException if a field with the same name already exists in the list
     */
    @Override
    public void add(@NotNull T element) throws KekropDuplicateException {
        checkDuplicate(element);
        super.add(element);
    }

    /**
     * Adds an element to the front of the list, enforcing the same no-duplicate invariant as
     * {@link #add(KekropVariable)}.
     *
     * @param element the element to prepend
     * @throws KekropDuplicateException if a field with the same name already exists in the list
     */
    @Override
    public void addFirst(@NotNull T element) throws KekropDuplicateException {
        checkDuplicate(element);
        super.addFirst(element);
    }

    /**
     * Appends all elements of the given list, enforcing the no-duplicate invariant. Each element is
     * routed through {@link #add(KekropVariable)} so the bulk path cannot bypass the duplicate guard;
     * this also rejects duplicates contained within the incoming batch itself.
     *
     * @param input the elements to append
     * @throws KekropDuplicateException if an element duplicates an existing one or another in the batch
     */
    @Override
    public void addAll(@NotNull ReadOnlyKekropList<T> input) throws KekropDuplicateException {
        // checkReadOnly() up front so a sealed list rejects even an empty bulk call, mirroring the
        // base KekropList.addAll contract (the per-element add() would otherwise skip the guard on
        // empty input).
        checkReadOnly();
        for (T element : input) {
            add(element);
        }
    }

    /**
     * Prepends all elements of the given list, enforcing the no-duplicate invariant. The whole batch
     * is validated (against the current contents and within the batch itself) before any mutation, so
     * the front-insertion order is preserved while the duplicate guard still holds.
     *
     * @param input the elements to prepend
     * @throws KekropDuplicateException if an element duplicates an existing one or another in the batch
     */
    @Override
    public void addFirst(@NotNull ReadOnlyKekropList<T> input) throws KekropDuplicateException {
        // checkReadOnly() up front so a sealed list rejects even an empty bulk call, mirroring the
        // base KekropList.addFirst contract.
        checkReadOnly();
        List<T> batch = new ArrayList<>();
        for (T element : input) {
            checkDuplicate(element);
            if (batch.contains(element)) {
                throw new KekropDuplicateException("Duplicate field name: " + element.getName());
            }
            batch.add(element);
        }
        super.addFirst(input);
    }

    // replaceAll is intentionally not overridden: KekropList.replaceAll does clear() + addAll(...),
    // and addAll is overridden above, so virtual dispatch already routes the refill through the
    // duplicate-checking path.

    private void checkDuplicate(@NotNull T element) throws KekropDuplicateException {
        if (contains(element)) {
            throw new KekropDuplicateException("Duplicate field name: " + element.getName());
        }
    }

    private static final class ImmutableKekropFieldList<E extends KekropVariable>
            extends KekropFieldList<E> {
        private ImmutableKekropFieldList() {
            super(Collections.emptyList(), true);
        }
    }

    protected KekropFieldList(List<T> list, boolean readOnly) {
        super(list, readOnly);
    }
}
