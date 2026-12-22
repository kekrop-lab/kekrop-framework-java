package org.kekrop.model.ast.expression.list;

import java.util.Collections;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.collection.list.KekropList;

/**
 * A list for storing and managing {@link KekropExpression} elements.
 */
public final class KekropExpressionList extends KekropList<KekropExpression>
        implements ReadOnlyKekropExpressionList {
    private static final KekropExpressionList EMPTY_SINGLETON =
            new KekropExpressionList(Collections.emptyList(), true);

    @NotNull
    public static KekropExpressionList empty() {
        return EMPTY_SINGLETON;
    }

    @NotNull
    public static KekropExpressionList of() {
        return new KekropExpressionList();
    }

    @NotNull
    public static KekropExpressionList of(KekropExpression @NotNull ... input) {
        return new KekropExpressionList(input);
    }

    @NotNull
    public static KekropExpressionList copyOf(@NotNull List<KekropExpression> list) {
        return new KekropExpressionList(list);
    }

    @NotNull
    public static KekropExpressionList copyOf(@NotNull ReadOnlyKekropExpressionList input) {
        return new KekropExpressionList(input);
    }

    KekropExpressionList() {
        super();
    }

    KekropExpressionList(@NotNull List<KekropExpression> list) {
        super(list);
    }

    KekropExpressionList(KekropExpression @NotNull ... input) {
        super(input);
    }

    KekropExpressionList(@NotNull ReadOnlyKekropExpressionList input) {
        super(input);
    }

    // Private (not protected): the class is final and external subclassing is forbidden by the
    // Strict Core Ownership rule; this constructor backs only the in-class EMPTY_SINGLETON.
    private KekropExpressionList(List<KekropExpression> list, boolean readOnly) {
        super(list, readOnly);
    }
}
