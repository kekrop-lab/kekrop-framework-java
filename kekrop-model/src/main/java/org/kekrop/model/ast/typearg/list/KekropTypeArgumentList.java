package org.kekrop.model.ast.typearg.list;

import java.util.Collections;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.typearg.KekropTypeArgument;
import org.kekrop.model.collection.list.KekropList;

/**
 * A list for storing and managing {@link KekropTypeArgument} elements.
 */
public final class KekropTypeArgumentList extends KekropList<KekropTypeArgument>
        implements ReadOnlyKekropTypeArgumentList {
    private static final KekropTypeArgumentList EMPTY_SINGLETON =
            new KekropTypeArgumentList(Collections.emptyList(), true);

    @NotNull
    public static KekropTypeArgumentList empty() {
        return EMPTY_SINGLETON;
    }

    @NotNull
    public static KekropTypeArgumentList of() {
        return new KekropTypeArgumentList();
    }

    @NotNull
    public static KekropTypeArgumentList of(KekropTypeArgument @NotNull ... input) {
        return new KekropTypeArgumentList(input);
    }

    @NotNull
    public static KekropTypeArgumentList copyOf(@NotNull List<KekropTypeArgument> list) {
        return new KekropTypeArgumentList(list);
    }

    @NotNull
    public static KekropTypeArgumentList copyOf(@NotNull ReadOnlyKekropTypeArgumentList input) {
        return new KekropTypeArgumentList(input);
    }

    KekropTypeArgumentList() {
        super();
    }

    KekropTypeArgumentList(@NotNull List<KekropTypeArgument> list) {
        super(list);
    }

    KekropTypeArgumentList(KekropTypeArgument @NotNull ... input) {
        super(input);
    }

    KekropTypeArgumentList(@NotNull ReadOnlyKekropTypeArgumentList input) {
        super(input);
    }

    // Private (not protected): the class is final and external subclassing is forbidden by the
    // Strict Core Ownership rule; this constructor backs only the in-class EMPTY_SINGLETON.
    private KekropTypeArgumentList(List<KekropTypeArgument> list, boolean readOnly) {
        super(list, readOnly);
    }
}
