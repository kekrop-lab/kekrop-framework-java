package org.kekrop.model.ast.throwable.list;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.exception.KekropDuplicateException;
import org.kekrop.model.ast.throwable.KekropThrowable;
import org.kekrop.model.collection.list.KekropList;
import org.kekrop.model.collection.list.ReadOnlyKekropList;

/**
 * A list for storing and managing {@link KekropThrowable} elements.
 * Provides mutable operations while also supporting a read-only view via
 * {@link ReadOnlyKekropThrowableList}.
 */
public final class KekropThrowableList extends KekropList<KekropThrowable>
        implements ReadOnlyKekropThrowableList {
    private static final KekropThrowableList EMPTY_SINGLETON =
            new KekropThrowableList(Collections.emptyList(), true);

    @NotNull
    public static KekropThrowableList empty() {
        return EMPTY_SINGLETON;
    }

    @NotNull
    public static KekropThrowableList emptyThrowableList() {
        return EMPTY_SINGLETON;
    }

    @NotNull
    public static <T extends KekropThrowable> KekropThrowableList of() {
        return new KekropThrowableList();
    }

    @NotNull
    public static <T extends KekropThrowable> KekropThrowableList of(
            KekropThrowable @NotNull ... input) {
        return new KekropThrowableList(input);
    }

    @NotNull
    public static <T extends KekropThrowable> KekropThrowableList copyOf(
            @NotNull List<KekropThrowable> list) {
        return new KekropThrowableList(list);
    }

    @NotNull
    public static KekropThrowableList copyOf(@NotNull ReadOnlyKekropThrowableList input) {
        return new KekropThrowableList(input);
    }

    /**
     * Constructs an empty {@code KekropThrowableList}.
     */
    KekropThrowableList() {
        super();
    }

    /**
     * Constructs a {@code KekropThrowableList} from the specified list.
     *
     * @param list the source list
     */
    KekropThrowableList(@NotNull List<KekropThrowable> list) {
        super(list);
    }

    /**
     * Constructs a {@code KekropThrowableList} from the specified varargs.
     *
     * @param input the throwable to include
     */
    KekropThrowableList(KekropThrowable @NotNull ... input) {
        super(input);
    }

    /**
     * Constructs a {@code KekropThrowableList} from a read-only view.
     *
     * @param input the source list
     */
    KekropThrowableList(@NotNull ReadOnlyKekropThrowableList input) {
        super(input);
    }

    /**
     * Adds an exception type to the end of the list.
     *
     * @param throwable the exception type to add
     * @throws KekropDuplicateException if the exception type is already present
     */
    @Override
    public void add(@NotNull KekropThrowable throwable) throws KekropDuplicateException {
        checkDuplicate(throwable);
        super.add(throwable);
    }

    /**
     * Adds an exception type to the front of the list, enforcing the same no-duplicate invariant as
     * {@link #add(KekropThrowable)}.
     *
     * @param throwable the exception type to prepend
     * @throws KekropDuplicateException if the exception type is already present
     */
    @Override
    public void addFirst(@NotNull KekropThrowable throwable) throws KekropDuplicateException {
        checkDuplicate(throwable);
        super.addFirst(throwable);
    }

    /**
     * Appends all exception types of the given list, enforcing the no-duplicate invariant. Each
     * element is routed through {@link #add(KekropThrowable)} so the bulk path cannot bypass the
     * duplicate guard; this also rejects duplicates contained within the incoming batch itself.
     *
     * @param input the exception types to append
     * @throws KekropDuplicateException if an element duplicates an existing one or another in the batch
     */
    @Override
    public void addAll(@NotNull ReadOnlyKekropList<KekropThrowable> input)
            throws KekropDuplicateException {
        // checkReadOnly() up front so a sealed list rejects even an empty bulk call, mirroring the
        // base KekropList.addAll contract (the per-element add() would otherwise skip the guard on
        // empty input).
        checkReadOnly();
        for (KekropThrowable throwable : input) {
            add(throwable);
        }
    }

    /**
     * Prepends all exception types of the given list, enforcing the no-duplicate invariant. The whole
     * batch is validated (against the current contents and within the batch itself) before any
     * mutation, so the front-insertion order is preserved while the duplicate guard still holds.
     *
     * @param input the exception types to prepend
     * @throws KekropDuplicateException if an element duplicates an existing one or another in the batch
     */
    @Override
    public void addFirst(@NotNull ReadOnlyKekropList<KekropThrowable> input)
            throws KekropDuplicateException {
        // checkReadOnly() up front so a sealed list rejects even an empty bulk call, mirroring the
        // base KekropList.addFirst contract.
        checkReadOnly();
        List<KekropThrowable> batch = new ArrayList<>();
        for (KekropThrowable throwable : input) {
            checkDuplicate(throwable);
            if (batch.contains(throwable)) {
                throw new KekropDuplicateException(
                        String.format("duplicate exception %s", throwable.getType().getName()));
            }
            batch.add(throwable);
        }
        super.addFirst(input);
    }

    // replaceAll is intentionally not overridden: KekropList.replaceAll does clear() + addAll(...),
    // and addAll is overridden above, so virtual dispatch already routes the refill through the
    // duplicate-checking path.

    private void checkDuplicate(@NotNull KekropThrowable throwable)
            throws KekropDuplicateException {
        if (contains(throwable)) {
            throw new KekropDuplicateException(
                    String.format("duplicate exception %s", throwable.getType().getName()));
        }
    }

    // Private (not protected): the class is final and external subclassing is forbidden by the
    // Strict Core Ownership rule; this constructor backs only the in-class EMPTY_SINGLETON.
    private KekropThrowableList(List<KekropThrowable> list, boolean readOnly) {
        super(list, readOnly);
    }
}
