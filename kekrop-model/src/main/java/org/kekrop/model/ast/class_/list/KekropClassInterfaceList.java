package org.kekrop.model.ast.class_.list;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.exception.KekropDuplicateException;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.collection.list.KekropList;
import org.kekrop.model.collection.list.ReadOnlyKekropList;

/**
 * A list of interfaces implemented by a class.
 */
public final class KekropClassInterfaceList extends KekropList<KekropComplexType>
        implements ReadOnlyKekropClassInterfaceList {
    private static final KekropClassInterfaceList EMPTY_SINGLETON =
            new KekropClassInterfaceList(Collections.emptyList(), true);

    @NotNull
    public static KekropClassInterfaceList empty() {
        return EMPTY_SINGLETON;
    }

    @NotNull
    public static KekropClassInterfaceList of() {
        return new KekropClassInterfaceList();
    }

    @NotNull
    public static KekropClassInterfaceList of(KekropComplexType @NotNull ... input) {
        return new KekropClassInterfaceList(input);
    }

    @NotNull
    public static KekropClassInterfaceList copyOf(@NotNull List<KekropComplexType> list) {
        return new KekropClassInterfaceList(list);
    }

    @NotNull
    public static KekropClassInterfaceList copyOf(@NotNull ReadOnlyKekropClassInterfaceList input) {
        return new KekropClassInterfaceList(input);
    }

    KekropClassInterfaceList() {
        super();
    }

    KekropClassInterfaceList(@NotNull List<KekropComplexType> list) {
        super(list);
    }

    KekropClassInterfaceList(KekropComplexType @NotNull ... input) {
        super(input);
    }

    KekropClassInterfaceList(@NotNull ReadOnlyKekropClassInterfaceList input) {
        super(input);
    }

    /**
     * Adds an interface to the end of the list.
     *
     * @param kekropComplexType the interface to add
     * @throws KekropDuplicateException if the interface is already present in the list
     */
    @Override
    public void add(@NotNull KekropComplexType kekropComplexType) {
        checkDuplicate(kekropComplexType);
        super.add(kekropComplexType);
    }

    /**
     * Adds an interface to the front of the list, enforcing the same no-duplicate invariant as
     * {@link #add(KekropComplexType)}.
     *
     * @param kekropComplexType the interface to prepend
     * @throws KekropDuplicateException if the interface is already present in the list
     */
    @Override
    public void addFirst(@NotNull KekropComplexType kekropComplexType) {
        checkDuplicate(kekropComplexType);
        super.addFirst(kekropComplexType);
    }

    /**
     * Appends all interfaces of the given list, enforcing the no-duplicate invariant. Each element is
     * routed through {@link #add(KekropComplexType)} so the bulk path cannot bypass the duplicate
     * guard; this also rejects duplicates contained within the incoming batch itself.
     *
     * @param input the interfaces to append
     * @throws KekropDuplicateException if an interface duplicates an existing one or another in the batch
     */
    @Override
    public void addAll(@NotNull ReadOnlyKekropList<KekropComplexType> input) {
        // checkReadOnly() up front so a sealed list rejects even an empty bulk call, mirroring the
        // base KekropList.addAll contract (the per-element add() would otherwise skip the guard on
        // empty input).
        checkReadOnly();
        for (KekropComplexType kekropComplexType : input) {
            add(kekropComplexType);
        }
    }

    /**
     * Prepends all interfaces of the given list, enforcing the no-duplicate invariant. The whole batch
     * is validated (against the current contents and within the batch itself) before any mutation, so
     * the front-insertion order is preserved while the duplicate guard still holds.
     *
     * @param input the interfaces to prepend
     * @throws KekropDuplicateException if an interface duplicates an existing one or another in the batch
     */
    @Override
    public void addFirst(@NotNull ReadOnlyKekropList<KekropComplexType> input) {
        // checkReadOnly() up front so a sealed list rejects even an empty bulk call, mirroring the
        // base KekropList.addFirst contract.
        checkReadOnly();
        List<KekropComplexType> batch = new ArrayList<>();
        for (KekropComplexType kekropComplexType : input) {
            checkDuplicate(kekropComplexType);
            if (batch.contains(kekropComplexType)) {
                throw new KekropDuplicateException(
                        String.format("duplicate interface %s", kekropComplexType.getName()));
            }
            batch.add(kekropComplexType);
        }
        super.addFirst(input);
    }

    // replaceAll is intentionally not overridden: KekropList.replaceAll does clear() + addAll(...),
    // and addAll is overridden above, so virtual dispatch already routes the refill through the
    // duplicate-checking path.

    private void checkDuplicate(@NotNull KekropComplexType kekropComplexType) {
        if (contains(kekropComplexType)) {
            throw new KekropDuplicateException(
                    String.format("duplicate interface %s", kekropComplexType.getName()));
        }
    }

    // Private (not protected): the class is final and external subclassing is forbidden by the
    // Strict Core Ownership rule; this constructor backs only the in-class EMPTY_SINGLETON.
    private KekropClassInterfaceList(List<KekropComplexType> list, boolean readOnly) {
        super(list, readOnly);
    }
}
