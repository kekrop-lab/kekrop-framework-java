package org.kekrop.model.ast.module.descriptor;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.module.ReadOnlyKekropModuleDescriptor;
import org.kekrop.model.ast.module.export.list.KekropExportList;
import org.kekrop.model.ast.module.export.list.ReadOnlyKekropExportList;
import org.kekrop.model.ast.module.list.KekropModuleUseList;
import org.kekrop.model.ast.module.list.ReadOnlyKekropModuleUseList;
import org.kekrop.model.ast.module.opening.list.KekropOpeningList;
import org.kekrop.model.ast.module.opening.list.ReadOnlyKekropOpeningList;
import org.kekrop.model.ast.module.provision.list.KekropProvisionList;
import org.kekrop.model.ast.module.provision.list.ReadOnlyKekropProvisionList;
import org.kekrop.model.ast.module.requirement.list.KekropRequirementList;
import org.kekrop.model.ast.module.requirement.list.ReadOnlyKekropRequirementList;

/**
 * Descriptor of a Java module (exports, requires, etc.).
 */
public final class KekropModuleDescriptor implements ReadOnlyKekropModuleDescriptor {
    private final boolean isOpen;
    private final ReadOnlyKekropRequirementList requires;
    private final ReadOnlyKekropExportList exports;
    private final ReadOnlyKekropOpeningList opens;
    private final ReadOnlyKekropModuleUseList uses;
    private final ReadOnlyKekropProvisionList provides;

    /**
     * Package-private constructor for the builder.
     */
    KekropModuleDescriptor(
            boolean isOpen,
            @NotNull ReadOnlyKekropRequirementList requires,
            @NotNull ReadOnlyKekropExportList exports,
            @NotNull ReadOnlyKekropOpeningList opens,
            @NotNull ReadOnlyKekropModuleUseList uses,
            @NotNull ReadOnlyKekropProvisionList provides) {
        this.isOpen = isOpen;
        // Seal each internal defensive copy so a downcast of a published ReadOnly view cannot
        // mutate this immutable descriptor. The empty() branch is already an immutable singleton.
        this.requires = sealedCopy(requires);
        this.exports = sealedCopy(exports);
        this.opens = sealedCopy(opens);
        this.uses = sealedCopy(uses);
        this.provides = sealedCopy(provides);
    }

    private static ReadOnlyKekropRequirementList sealedCopy(
            @NotNull ReadOnlyKekropRequirementList input) {
        if (input.isEmpty()) {
            return ReadOnlyKekropRequirementList.empty();
        }
        KekropRequirementList copy = KekropRequirementList.copyOf(input);
        copy.seal();
        return copy;
    }

    private static ReadOnlyKekropExportList sealedCopy(@NotNull ReadOnlyKekropExportList input) {
        if (input.isEmpty()) {
            return ReadOnlyKekropExportList.empty();
        }
        KekropExportList copy = KekropExportList.copyOf(input);
        copy.seal();
        return copy;
    }

    private static ReadOnlyKekropOpeningList sealedCopy(@NotNull ReadOnlyKekropOpeningList input) {
        if (input.isEmpty()) {
            return ReadOnlyKekropOpeningList.empty();
        }
        KekropOpeningList copy = KekropOpeningList.copyOf(input);
        copy.seal();
        return copy;
    }

    private static ReadOnlyKekropModuleUseList sealedCopy(
            @NotNull ReadOnlyKekropModuleUseList input) {
        if (input.isEmpty()) {
            return ReadOnlyKekropModuleUseList.empty();
        }
        KekropModuleUseList copy = KekropModuleUseList.copyOf(input);
        copy.seal();
        return copy;
    }

    private static ReadOnlyKekropProvisionList sealedCopy(
            @NotNull ReadOnlyKekropProvisionList input) {
        if (input.isEmpty()) {
            return ReadOnlyKekropProvisionList.empty();
        }
        KekropProvisionList copy = KekropProvisionList.copyOf(input);
        copy.seal();
        return copy;
    }

    /**
     * Creates a builder pre-populated with this descriptor's state, allowing it to be
     * copied and selectively modified following the standard Model + Builder pattern.
     *
     * @return a new builder instance initialized from this descriptor
     */
    @NotNull
    public KekropModuleDescriptorBuilder createBuilder() {
        return new KekropModuleDescriptorBuilder(this);
    }

    @Override
    public boolean isOpen() {
        return isOpen;
    }

    @Override
    @NotNull
    public ReadOnlyKekropRequirementList getRequires() {
        return requires;
    }

    @Override
    @NotNull
    public ReadOnlyKekropExportList getExports() {
        return exports;
    }

    @Override
    @NotNull
    public ReadOnlyKekropOpeningList getOpens() {
        return opens;
    }

    @Override
    @NotNull
    public ReadOnlyKekropModuleUseList getUses() {
        return uses;
    }

    @Override
    @NotNull
    public ReadOnlyKekropProvisionList getProvides() {
        return provides;
    }

    /**
     * Equality and {@link #hashCode()} delegate to the content-only equality of the underlying
     * {@code Kekrop*} collection(s), which intentionally ignores each collection's concrete kind
     * (see {@code KekropList}/{@code KekropMap}). Two otherwise-identical nodes whose collections
     * differ only in <em>kind</em>, not contents, can therefore collide; avoid relying on
     * cross-kind distinctness when using this node as a {@code Set} element or {@code Map} key.
     */
    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        KekropModuleDescriptor that = (KekropModuleDescriptor) o;
        return isOpen == that.isOpen
                && Objects.equals(requires, that.requires)
                && Objects.equals(exports, that.exports)
                && Objects.equals(opens, that.opens)
                && Objects.equals(uses, that.uses)
                && Objects.equals(provides, that.provides);
    }

    @Override
    public int hashCode() {
        return Objects.hash(isOpen, requires, exports, opens, uses, provides);
    }

    @Override
    public String toString() {
        return "KekropModuleDescriptor{"
                + "isOpen="
                + isOpen
                + ", requires="
                + requires
                + ", exports="
                + exports
                + ", opens="
                + opens
                + ", uses="
                + uses
                + ", provides="
                + provides
                + '}';
    }
}
