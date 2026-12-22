package org.kekrop.model.ast.statement.try_.list;

import java.util.Collections;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.statement.try_.CatchClause;
import org.kekrop.model.collection.list.KekropList;
import org.kekrop.model.collection.list.ReadOnlyKekropList;

/**
 * A specialized implementation of {@link KekropList} to manage a collection of {@link CatchClause} objects.
 */
public final class KekropCatchClauseList extends KekropList<CatchClause>
        implements ReadOnlyKekropCatchClauseList {
    private static final KekropCatchClauseList EMPTY_SINGLETON =
            new KekropCatchClauseList(Collections.emptyList(), true);

    @NotNull
    public static KekropCatchClauseList empty() {
        return EMPTY_SINGLETON;
    }

    @NotNull
    public static KekropCatchClauseList of() {
        return new KekropCatchClauseList();
    }

    @NotNull
    public static KekropCatchClauseList of(CatchClause @NotNull ... input) {
        return new KekropCatchClauseList(input);
    }

    @NotNull
    public static KekropCatchClauseList copyOf(@NotNull List<CatchClause> list) {
        return new KekropCatchClauseList(list);
    }

    @NotNull
    public static KekropCatchClauseList copyOf(@NotNull ReadOnlyKekropList<CatchClause> input) {
        return new KekropCatchClauseList(input);
    }

    @NotNull
    public static KekropCatchClauseList copyOf(@NotNull ReadOnlyKekropCatchClauseList input) {
        return new KekropCatchClauseList(input);
    }

    KekropCatchClauseList() {
        super();
    }

    KekropCatchClauseList(@NotNull List<CatchClause> list) {
        super(list);
    }

    KekropCatchClauseList(CatchClause @NotNull ... input) {
        super(input);
    }

    KekropCatchClauseList(@NotNull ReadOnlyKekropCatchClauseList input) {
        super(input);
    }

    KekropCatchClauseList(@NotNull ReadOnlyKekropList<CatchClause> input) {
        super(input);
    }

    // Private (not protected): the class is final and external subclassing is forbidden by the
    // Strict Core Ownership rule; this constructor backs only the in-class EMPTY_SINGLETON.
    private KekropCatchClauseList(List<CatchClause> list, boolean readOnly) {
        super(list, readOnly);
    }
}
