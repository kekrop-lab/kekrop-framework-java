package org.kekrop.model.ast.typeparam.list;

import java.util.Collections;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.typeparam.KekropTypeParameter;
import org.kekrop.model.collection.list.KekropList;

/**
 * A list for storing and managing {@link KekropTypeParameter} elements.
 * Provides mutable operations while also supporting a read-only view via
 * {@link ReadOnlyKekropTypeParameterList}.
 */
public final class KekropTypeParameterList extends KekropList<KekropTypeParameter>
        implements ReadOnlyKekropTypeParameterList {
    private static final KekropTypeParameterList EMPTY_SINGLETON =
            new KekropTypeParameterList(Collections.emptyList(), true);

    @NotNull
    public static KekropTypeParameterList empty() {
        return EMPTY_SINGLETON;
    }

    @NotNull
    public static KekropTypeParameterList of() {
        return new KekropTypeParameterList();
    }

    @NotNull
    public static KekropTypeParameterList of(KekropTypeParameter @NotNull ... input) {
        return new KekropTypeParameterList(input);
    }

    @NotNull
    public static KekropTypeParameterList copyOf(@NotNull List<KekropTypeParameter> list) {
        return new KekropTypeParameterList(list);
    }

    @NotNull
    public static KekropTypeParameterList copyOf(@NotNull ReadOnlyKekropTypeParameterList input) {
        return new KekropTypeParameterList(input);
    }

    /**
     * Constructs an empty {@code KekropTypeParameterList}.
     */
    KekropTypeParameterList() {
        super();
    }

    /**
     * Constructs a {@code KekropTypeParameterList} from the specified list.
     *
     * @param list the source list
     */
    KekropTypeParameterList(@NotNull List<KekropTypeParameter> list) {
        super(list);
    }

    /**
     * Constructs a {@code KekropTypeParameterList} from the specified varargs.
     *
     * @param input the type parameters to include
     */
    KekropTypeParameterList(KekropTypeParameter @NotNull ... input) {
        super(input);
    }

    /**
     * Constructs a {@code KekropTypeParameterList} from a read-only view.
     *
     * @param input the source list
     */
    KekropTypeParameterList(@NotNull ReadOnlyKekropTypeParameterList input) {
        super(input);
    }

    @Override
    public void add(@NotNull KekropTypeParameter element) {
        super.add(element);
    }

    // Private (not protected): the class is final and external subclassing is forbidden by the
    // Strict Core Ownership rule; this constructor backs only the in-class EMPTY_SINGLETON.
    private KekropTypeParameterList(List<KekropTypeParameter> list, boolean readOnly) {
        super(list, readOnly);
    }
}
