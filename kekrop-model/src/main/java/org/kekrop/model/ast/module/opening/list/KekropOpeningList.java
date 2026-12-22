package org.kekrop.model.ast.module.opening.list;

import java.util.Collections;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.module.opening.KekropOpening;
import org.kekrop.model.collection.list.KekropList;
import org.kekrop.model.collection.list.ReadOnlyKekropList;

/**
 * Implementation of {@link ReadOnlyKekropOpeningList}.
 */
public final class KekropOpeningList extends KekropList<KekropOpening>
        implements ReadOnlyKekropOpeningList {
    private static final KekropOpeningList EMPTY_SINGLETON =
            new KekropOpeningList(Collections.emptyList(), true);

    @NotNull
    public static KekropOpeningList empty() {
        return EMPTY_SINGLETON;
    }

    @NotNull
    public static KekropOpeningList of() {
        return new KekropOpeningList();
    }

    @NotNull
    public static KekropOpeningList of(KekropOpening @NotNull ... input) {
        return new KekropOpeningList(input);
    }

    @NotNull
    public static KekropOpeningList copyOf(@NotNull List<KekropOpening> list) {
        return new KekropOpeningList(list);
    }

    @NotNull
    public static KekropOpeningList copyOf(@NotNull ReadOnlyKekropOpeningList input) {
        return new KekropOpeningList(input);
    }

    KekropOpeningList() {
        super();
    }

    KekropOpeningList(KekropOpening @NotNull ... input) {
        super(input);
    }

    KekropOpeningList(@NotNull List<KekropOpening> input) {
        super(input);
    }

    KekropOpeningList(@NotNull ReadOnlyKekropList<KekropOpening> input) {
        super(input);
    }

    // Private (not protected): the class is final and external subclassing is forbidden by the
    // Strict Core Ownership rule; this constructor backs only the in-class EMPTY_SINGLETON.
    private KekropOpeningList(List<KekropOpening> list, boolean readOnly) {
        super(list, readOnly);
    }
}
