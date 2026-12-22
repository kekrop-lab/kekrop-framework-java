package org.kekrop.model.ast.field.recordcomponent.list;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.exception.KekropDuplicateException;
import org.kekrop.model.ast.field.recordcomponent.KekropRecordComponent;
import org.kekrop.model.collection.list.KekropList;
import org.kekrop.model.collection.list.ReadOnlyKekropList;

/**
 * A list of record components in a Java record.
 */
public final class KekropRecordComponentList extends KekropList<KekropRecordComponent>
        implements ReadOnlyKekropRecordComponentList {
    private static final KekropRecordComponentList EMPTY_SINGLETON =
            new KekropRecordComponentList(Collections.emptyList(), true);

    @NotNull
    public static KekropRecordComponentList empty() {
        return EMPTY_SINGLETON;
    }

    @NotNull
    public static KekropRecordComponentList emptyRecordComponentList() {
        return EMPTY_SINGLETON;
    }

    @NotNull
    public static KekropRecordComponentList of() {
        return new KekropRecordComponentList();
    }

    @NotNull
    public static KekropRecordComponentList of(KekropRecordComponent @NotNull ... input) {
        return new KekropRecordComponentList(input);
    }

    @NotNull
    public static KekropRecordComponentList copyOf(@NotNull List<KekropRecordComponent> list) {
        return new KekropRecordComponentList(list);
    }

    @NotNull
    public static KekropRecordComponentList copyOf(
            @NotNull ReadOnlyKekropRecordComponentList input) {
        return new KekropRecordComponentList(input);
    }

    KekropRecordComponentList() {
        super();
    }

    KekropRecordComponentList(@NotNull List<KekropRecordComponent> list) {
        super(list);
    }

    KekropRecordComponentList(KekropRecordComponent @NotNull ... input) {
        super(input);
    }

    KekropRecordComponentList(@NotNull ReadOnlyKekropRecordComponentList input) {
        super(input);
    }

    /**
     * Adds a record component to the end of the list.
     *
     * @param component the record component to add
     * @throws KekropDuplicateException if the record component is already present in the list
     */
    @Override
    public void add(@NotNull KekropRecordComponent component) {
        checkDuplicate(component);
        super.add(component);
    }

    /**
     * Adds a record component to the front of the list, enforcing the same no-duplicate invariant as
     * {@link #add(KekropRecordComponent)}.
     *
     * @param component the record component to prepend
     * @throws KekropDuplicateException if the record component is already present in the list
     */
    @Override
    public void addFirst(@NotNull KekropRecordComponent component) {
        checkDuplicate(component);
        super.addFirst(component);
    }

    /**
     * Appends all record components of the given list, enforcing the no-duplicate invariant. Each
     * element is routed through {@link #add(KekropRecordComponent)} so the bulk path cannot bypass the
     * duplicate guard; this also rejects duplicates contained within the incoming batch itself.
     *
     * @param input the record components to append
     * @throws KekropDuplicateException if a component duplicates an existing one or another in the batch
     */
    @Override
    public void addAll(@NotNull ReadOnlyKekropList<KekropRecordComponent> input) {
        // checkReadOnly() up front so a sealed list rejects even an empty bulk call, mirroring the
        // base KekropList.addAll contract (the per-element add() would otherwise skip the guard on
        // empty input).
        checkReadOnly();
        for (KekropRecordComponent component : input) {
            add(component);
        }
    }

    /**
     * Prepends all record components of the given list, enforcing the no-duplicate invariant. The
     * whole batch is validated (against the current contents and within the batch itself) before any
     * mutation, so the front-insertion order is preserved while the duplicate guard still holds.
     *
     * @param input the record components to prepend
     * @throws KekropDuplicateException if a component duplicates an existing one or another in the batch
     */
    @Override
    public void addFirst(@NotNull ReadOnlyKekropList<KekropRecordComponent> input) {
        // checkReadOnly() up front so a sealed list rejects even an empty bulk call, mirroring the
        // base KekropList.addFirst contract.
        checkReadOnly();
        List<KekropRecordComponent> batch = new ArrayList<>();
        for (KekropRecordComponent component : input) {
            checkDuplicate(component);
            if (batch.contains(component)) {
                throw new KekropDuplicateException(
                        String.format("duplicate record component %s", component.getName()));
            }
            batch.add(component);
        }
        super.addFirst(input);
    }

    // replaceAll is intentionally not overridden: KekropList.replaceAll does clear() + addAll(...),
    // and addAll is overridden above, so virtual dispatch already routes the refill through the
    // duplicate-checking path.

    private void checkDuplicate(@NotNull KekropRecordComponent component) {
        if (contains(component)) {
            throw new KekropDuplicateException(
                    String.format("duplicate record component %s", component.getName()));
        }
    }

    // Private (not protected): the class is final and external subclassing is forbidden by the
    // Strict Core Ownership rule; this constructor backs only the in-class EMPTY_SINGLETON.
    private KekropRecordComponentList(List<KekropRecordComponent> list, boolean readOnly) {
        super(list, readOnly);
    }
}
