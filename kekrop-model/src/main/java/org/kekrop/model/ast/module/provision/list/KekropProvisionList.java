package org.kekrop.model.ast.module.provision.list;

import java.util.Collections;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.module.provision.KekropProvision;
import org.kekrop.model.collection.list.KekropList;
import org.kekrop.model.collection.list.ReadOnlyKekropList;

/**
 * Implementation of {@link ReadOnlyKekropProvisionList}.
 */
public final class KekropProvisionList extends KekropList<KekropProvision>
        implements ReadOnlyKekropProvisionList {
    private static final KekropProvisionList EMPTY_SINGLETON =
            new KekropProvisionList(Collections.emptyList(), true);

    @NotNull
    public static KekropProvisionList empty() {
        return EMPTY_SINGLETON;
    }

    @NotNull
    public static KekropProvisionList of() {
        return new KekropProvisionList();
    }

    @NotNull
    public static KekropProvisionList of(KekropProvision @NotNull ... input) {
        return new KekropProvisionList(input);
    }

    @NotNull
    public static KekropProvisionList copyOf(@NotNull List<KekropProvision> list) {
        return new KekropProvisionList(list);
    }

    @NotNull
    public static KekropProvisionList copyOf(@NotNull ReadOnlyKekropProvisionList input) {
        return new KekropProvisionList(input);
    }

    KekropProvisionList() {
        super();
    }

    KekropProvisionList(KekropProvision @NotNull ... input) {
        super(input);
    }

    KekropProvisionList(@NotNull List<KekropProvision> input) {
        super(input);
    }

    KekropProvisionList(@NotNull ReadOnlyKekropList<KekropProvision> input) {
        super(input);
    }

    // Private (not protected): the class is final and external subclassing is forbidden by the
    // Strict Core Ownership rule; this constructor backs only the in-class EMPTY_SINGLETON.
    private KekropProvisionList(List<KekropProvision> list, boolean readOnly) {
        super(list, readOnly);
    }
}
