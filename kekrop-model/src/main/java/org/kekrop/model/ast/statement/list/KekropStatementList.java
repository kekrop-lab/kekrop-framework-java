package org.kekrop.model.ast.statement.list;

import java.util.Collections;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.statement.KekropStatement;
import org.kekrop.model.collection.list.KekropList;
import org.kekrop.model.collection.list.ReadOnlyKekropList;

/**
 * A specialized implementation of {@link KekropList} to manage a collection of {@link KekropStatement} objects.
 * This class provides additional constructors for convenience and ensures compatibility with
 * {@link ReadOnlyKekropStatementList}.
 * <p>
 * Designed to serve as both a mutable list of {@link KekropStatement} elements and as an implementation
 * of the {@link ReadOnlyKekropStatementList} interface for read-only operations.
 * <p>
 * Primary Features:
 * - Direct instantiation as an empty list.
 * - Initialization using an existing {@link List} of {@link KekropStatement} elements.
 * - Initialization using a varargs list of {@link KekropStatement} objects.
 * - Construction from another {@link ReadOnlyKekropStatementList}.
 * <p>
 * Thread Safety:
 * - This class is not thread-safe. If thread safety is required, external synchronization mechanisms
 *   should be used.
 * <p>
 * Use Cases:
 * - Managing a modifiable list of {@link KekropStatement} objects in program control flow.
 * - Exposing collections of {@link KekropStatement} as read-only using the {@link ReadOnlyKekropStatementList}
 *   interface.
 * <p>
 * See Also:
 * - {@link KekropStatement} for additional details on individual elements.
 * - {@link KekropList} for general collection operations.
 * - {@link ReadOnlyKekropStatementList} for read-only operations and immutability contracts.
 */
public final class KekropStatementList extends KekropList<KekropStatement>
        implements ReadOnlyKekropStatementList {
    private static final KekropStatementList EMPTY_SINGLETON =
            new KekropStatementList(Collections.emptyList(), true);

    @NotNull
    public static KekropStatementList empty() {
        return EMPTY_SINGLETON;
    }

    @NotNull
    public static KekropStatementList of() {
        return new KekropStatementList();
    }

    @NotNull
    public static KekropStatementList of(KekropStatement @NotNull ... input) {
        return new KekropStatementList(input);
    }

    @NotNull
    public static KekropStatementList copyOf(@NotNull List<KekropStatement> list) {
        return new KekropStatementList(list);
    }

    @NotNull
    public static KekropStatementList copyOf(@NotNull ReadOnlyKekropList<KekropStatement> input) {
        return new KekropStatementList(input);
    }

    @NotNull
    public static KekropStatementList copyOf(@NotNull ReadOnlyKekropStatementList input) {
        return new KekropStatementList(input);
    }

    KekropStatementList() {
        super();
    }

    KekropStatementList(@NotNull List<KekropStatement> list) {
        super(list);
    }

    KekropStatementList(KekropStatement @NotNull ... input) {
        super(input);
    }

    KekropStatementList(@NotNull ReadOnlyKekropStatementList input) {
        super(input);
    }

    KekropStatementList(@NotNull ReadOnlyKekropList<KekropStatement> input) {
        super(input);
    }

    // Private (not protected): the class is final and external subclassing is forbidden by the
    // Strict Core Ownership rule; this constructor backs only the in-class EMPTY_SINGLETON.
    private KekropStatementList(List<KekropStatement> list, boolean readOnly) {
        super(list, readOnly);
    }
}
