package org.kekrop.model.ast.modifier.list;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.exception.KekropDuplicateException;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.collection.list.KekropList;
import org.kekrop.model.collection.list.ReadOnlyKekropList;

/**
 * Represents a specialized list for handling KekropModifier elements, with additional functionality
 * for managing access levels. This class extends KekropList, inheriting its collection behavior and
 * adds functionality for access-level management and duplicate prevention during element addition.
 * <p>
 * This class is immutable in regard to the list structure it is built upon and provides
 * additional safety mechanisms when adding new elements. It implements the ReadOnlyKekropModifierList
 * interface, ensuring compliance with its required behavior for read-only operations and access-level
 * retrieval.
 */
public final class KekropModifierList extends KekropList<KekropModifier>
        implements ReadOnlyKekropModifierList {
    private static final KekropModifierList EMPTY_SINGLETON =
            new KekropModifierList(AccessLevel.getDefaultValue(), Collections.emptyList(), true);

    @NotNull
    public static KekropModifierList empty() {
        return EMPTY_SINGLETON;
    }

    @NotNull
    public static KekropModifierList of() {
        return new KekropModifierList();
    }

    @NotNull
    public static KekropModifierList of(@NotNull AccessLevel accessLevel) {
        return new KekropModifierList(accessLevel);
    }

    @NotNull
    public static KekropModifierList copyOf(
            @NotNull AccessLevel accessLevel, @NotNull List<KekropModifier> modifiers) {
        return new KekropModifierList(accessLevel, modifiers);
    }

    @NotNull
    public static KekropModifierList copyOf(@NotNull ReadOnlyKekropModifierList input) {
        return new KekropModifierList(input);
    }

    KekropModifierList() {
        this(AccessLevel.getDefaultValue());
    }

    KekropModifierList(@NotNull AccessLevel accessLevel) {
        this(accessLevel, Collections.emptyList());
    }

    KekropModifierList(@NotNull AccessLevel accessLevel, @NotNull List<KekropModifier> modifiers) {
        super(modifiers);
        this.accessLevel = accessLevel;
    }

    KekropModifierList(@NotNull ReadOnlyKekropModifierList input) {
        super(input);
        this.accessLevel = input.getAccessLevel();
    }

    /**
     * Returns the access level associated with this list.
     *
     * @return the access level
     */
    @NotNull
    public AccessLevel getAccessLevel() {
        return accessLevel;
    }

    private AccessLevel accessLevel;

    /**
     * Sets the access level of the modifiers in this list.
     *
     * @param accessLevel the new access level
     */
    public void setAccessLevel(@NotNull AccessLevel accessLevel) {
        checkReadOnly();
        this.accessLevel = accessLevel;
    }

    /**
     * Adds a new {@link KekropModifier} to the list. If the specified modifier already exists
     * in the list, a {@link KekropDuplicateException} is thrown to prevent duplicates.
     *
     * @param modifier The {@link KekropModifier} to add. Must not be null.
     * @throws KekropDuplicateException If the modifier already exists in the list.
     */
    @Override
    public void add(@NotNull KekropModifier modifier) throws KekropDuplicateException {
        requireNoDuplicate(modifier);
        super.add(modifier);
    }

    /**
     * Adds a {@link KekropModifier} to the front of the list, enforcing the same no-duplicate
     * invariant as {@link #add(KekropModifier)}.
     *
     * @param modifier the modifier to prepend
     * @throws KekropDuplicateException if the modifier already exists in the list
     */
    @Override
    public void addFirst(@NotNull KekropModifier modifier) throws KekropDuplicateException {
        requireNoDuplicate(modifier);
        super.addFirst(modifier);
    }

    /**
     * Appends all modifiers of the given list, enforcing the no-duplicate invariant. Each element is
     * routed through {@link #add(KekropModifier)} so the bulk path cannot bypass the duplicate guard;
     * this also rejects duplicates contained within the incoming batch itself.
     *
     * @param input the modifiers to append
     * @throws KekropDuplicateException if a modifier already exists or the batch contains duplicates
     */
    @Override
    public void addAll(@NotNull ReadOnlyKekropList<KekropModifier> input)
            throws KekropDuplicateException {
        // checkReadOnly() up front so a sealed list rejects even an empty bulk call, mirroring the
        // base KekropList.addAll contract (the per-element add() would otherwise skip the guard on
        // empty input).
        checkReadOnly();
        for (KekropModifier modifier : input) {
            add(modifier);
        }
    }

    /**
     * Prepends all modifiers of the given list, enforcing the no-duplicate invariant. The whole batch
     * is validated (against the current contents and within the batch itself) before any mutation, so
     * the front-insertion order contract is preserved while the duplicate guard still holds.
     *
     * @param input the modifiers to prepend
     * @throws KekropDuplicateException if a modifier already exists or the batch contains duplicates
     */
    @Override
    public void addFirst(@NotNull ReadOnlyKekropList<KekropModifier> input)
            throws KekropDuplicateException {
        // checkReadOnly() up front so a sealed list rejects even an empty bulk call, mirroring the
        // base KekropList.addFirst contract.
        checkReadOnly();
        List<KekropModifier> batch = new ArrayList<>();
        for (KekropModifier modifier : input) {
            requireNoDuplicate(modifier);
            if (batch.contains(modifier)) {
                throw new KekropDuplicateException(
                        String.format("duplicate modifier %s", modifier.getValueAsString()));
            }
            batch.add(modifier);
        }
        super.addFirst(input);
    }

    // replaceAll is intentionally not overridden: KekropList.replaceAll does clear() + addAll(...),
    // and addAll is overridden above, so virtual dispatch already routes the refill through the
    // duplicate-checking path.

    private void requireNoDuplicate(@NotNull KekropModifier modifier)
            throws KekropDuplicateException {
        if (contains(modifier)) {
            throw new KekropDuplicateException(
                    String.format("duplicate modifier %s", modifier.getValueAsString()));
        }
    }

    @Override
    public boolean equals(Object o) {
        // instanceof (not getClass()) keeps the type guard reciprocal with the base
        // KekropList.equals,
        // and the canEqual override below restores symmetry against foreign list kinds: a
        // getClass()
        // discriminator is forbidden by the kind-agnostic equality contract and would also break
        // the
        // empty() singleton / of() equivalence builders rely on.
        if (!(o instanceof KekropModifierList that)) return false;
        if (!super.equals(o)) return false;
        return getAccessLevel() == that.getAccessLevel();
    }

    @Override
    protected boolean canEqual(@NotNull Object o) {
        // accessLevel is extra equality state, so a KekropModifierList only accepts another
        // KekropModifierList as a peer — including when the comparison starts from the base side.
        return o instanceof KekropModifierList;
    }

    @Override
    public int hashCode() {
        return Objects.hash(super.hashCode(), getAccessLevel());
    }

    // Private (not protected): the class is final and external subclassing is forbidden by the
    // Strict Core Ownership rule; this constructor backs only the in-class EMPTY_SINGLETON.
    private KekropModifierList(
            AccessLevel accessLevel, List<KekropModifier> list, boolean readOnly) {
        super(list, readOnly);
        this.accessLevel = accessLevel;
    }
}
