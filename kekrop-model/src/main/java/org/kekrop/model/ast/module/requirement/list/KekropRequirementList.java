package org.kekrop.model.ast.module.requirement.list;

import java.util.Collections;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.module.requirement.KekropRequirement;
import org.kekrop.model.collection.list.KekropList;
import org.kekrop.model.collection.list.ReadOnlyKekropList;

/**
 * Implementation of {@link ReadOnlyKekropRequirementList}.
 */
public final class KekropRequirementList extends KekropList<KekropRequirement>
        implements ReadOnlyKekropRequirementList {
    private static final KekropRequirementList EMPTY_SINGLETON =
            new KekropRequirementList(Collections.emptyList(), true);

    @NotNull
    public static KekropRequirementList empty() {
        return EMPTY_SINGLETON;
    }

    @NotNull
    public static KekropRequirementList of() {
        return new KekropRequirementList();
    }

    @NotNull
    public static KekropRequirementList of(KekropRequirement @NotNull ... input) {
        return new KekropRequirementList(input);
    }

    @NotNull
    public static KekropRequirementList copyOf(@NotNull List<KekropRequirement> list) {
        return new KekropRequirementList(list);
    }

    @NotNull
    public static KekropRequirementList copyOf(@NotNull ReadOnlyKekropRequirementList input) {
        return new KekropRequirementList(input);
    }

    KekropRequirementList() {
        super();
    }

    KekropRequirementList(KekropRequirement @NotNull ... input) {
        super(input);
    }

    KekropRequirementList(@NotNull List<KekropRequirement> input) {
        super(input);
    }

    KekropRequirementList(@NotNull ReadOnlyKekropList<KekropRequirement> input) {
        super(input);
    }

    // Private (not protected): the class is final and external subclassing is forbidden by the
    // Strict Core Ownership rule; this constructor backs only the in-class EMPTY_SINGLETON.
    private KekropRequirementList(List<KekropRequirement> list, boolean readOnly) {
        super(list, readOnly);
    }
}
