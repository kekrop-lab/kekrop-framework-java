package org.kekrop.model.ast.class_.enum_.list;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.class_.enum_.KekropEnumConstant;
import org.kekrop.model.ast.exception.KekropDuplicateException;
import org.kekrop.model.collection.list.KekropList;
import org.kekrop.model.collection.list.ReadOnlyKekropList;

/**
 * Mutable list for storing and managing {@link KekropEnumConstant} entries.
 * Provides duplicate-name protection on adding.
 */
public final class KekropEnumConstantList extends KekropList<KekropEnumConstant>
        implements ReadOnlyKekropEnumConstantList {
    private static final KekropEnumConstantList EMPTY_SINGLETON =
            new KekropEnumConstantList(Collections.emptyList(), true);

    @NotNull
    public static KekropEnumConstantList empty() {
        return EMPTY_SINGLETON;
    }

    @NotNull
    public static KekropEnumConstantList of() {
        return new KekropEnumConstantList();
    }

    @NotNull
    public static KekropEnumConstantList of(KekropEnumConstant @NotNull ... input) {
        return new KekropEnumConstantList(input);
    }

    @NotNull
    public static KekropEnumConstantList copyOf(@NotNull List<KekropEnumConstant> list) {
        return new KekropEnumConstantList(list);
    }

    @NotNull
    public static KekropEnumConstantList copyOf(@NotNull ReadOnlyKekropEnumConstantList input) {
        return new KekropEnumConstantList(input);
    }

    KekropEnumConstantList() {
        super();
    }

    KekropEnumConstantList(@NotNull List<KekropEnumConstant> list) {
        super(list);
    }

    KekropEnumConstantList(KekropEnumConstant @NotNull ... input) {
        super(input);
    }

    KekropEnumConstantList(@NotNull ReadOnlyKekropEnumConstantList input) {
        super(input);
    }

    /**
     * Adds the specified enum constant to this list.
     * <p>
     * Duplicate constants (by name) are not allowed.
     *
     * @param constant the enum constant to add
     * @throws KekropDuplicateException if a constant with the same name already exists
     */
    @Override
    public void add(@NotNull KekropEnumConstant constant) throws KekropDuplicateException {
        checkDuplicate(constant);
        super.add(constant);
    }

    /**
     * Adds an enum constant to the front of the list, enforcing the same no-duplicate (by name)
     * invariant as {@link #add(KekropEnumConstant)}.
     *
     * @param constant the enum constant to prepend
     * @throws KekropDuplicateException if a constant with the same name already exists
     */
    @Override
    public void addFirst(@NotNull KekropEnumConstant constant) throws KekropDuplicateException {
        checkDuplicate(constant);
        super.addFirst(constant);
    }

    /**
     * Appends all enum constants of the given list, enforcing the no-duplicate (by name) invariant.
     * Each element is routed through {@link #add(KekropEnumConstant)} so the bulk path cannot bypass
     * the duplicate guard; this also rejects duplicates contained within the incoming batch itself.
     *
     * @param input the enum constants to append
     * @throws KekropDuplicateException if a constant duplicates an existing one or another in the batch
     */
    @Override
    public void addAll(@NotNull ReadOnlyKekropList<KekropEnumConstant> input)
            throws KekropDuplicateException {
        // checkReadOnly() up front so a sealed list rejects even an empty bulk call, mirroring the
        // base KekropList.addAll contract (the per-element add() would otherwise skip the guard on
        // empty input).
        checkReadOnly();
        for (KekropEnumConstant constant : input) {
            add(constant);
        }
    }

    /**
     * Prepends all enum constants of the given list, enforcing the no-duplicate (by name) invariant.
     * The whole batch is validated (against the current contents and within the batch itself) before
     * any mutation, so the front-insertion order — significant for ordinals — is preserved while the
     * guard still holds.
     *
     * @param input the enum constants to prepend
     * @throws KekropDuplicateException if a constant duplicates an existing one or another in the batch
     */
    @Override
    public void addFirst(@NotNull ReadOnlyKekropList<KekropEnumConstant> input)
            throws KekropDuplicateException {
        // checkReadOnly() up front so a sealed list rejects even an empty bulk call, mirroring the
        // base KekropList.addFirst contract.
        checkReadOnly();
        // Track names (not constants): the no-duplicate invariant here is name-based, matching
        // checkDuplicate, so within-batch detection must compare names too.
        List<String> batchNames = new ArrayList<>();
        for (KekropEnumConstant constant : input) {
            checkDuplicate(constant);
            if (batchNames.contains(constant.getName())) {
                throw new KekropDuplicateException(
                        String.format("duplicate enum constant %s", constant.getName()));
            }
            batchNames.add(constant.getName());
        }
        super.addFirst(input);
    }

    // replaceAll is intentionally not overridden: KekropList.replaceAll does clear() + addAll(...),
    // and addAll is overridden above, so virtual dispatch already routes the refill through the
    // duplicate-checking path.

    private void checkDuplicate(@NotNull KekropEnumConstant constant)
            throws KekropDuplicateException {
        for (KekropEnumConstant existing : this) {
            if (existing.getName().equals(constant.getName())) {
                throw new KekropDuplicateException(
                        String.format("duplicate enum constant %s", constant.getName()));
            }
        }
    }

    // Private (not protected): the class is final and external subclassing is forbidden by the
    // Strict Core Ownership rule; this constructor backs only the in-class EMPTY_SINGLETON.
    private KekropEnumConstantList(List<KekropEnumConstant> list, boolean readOnly) {
        super(list, readOnly);
    }
}
