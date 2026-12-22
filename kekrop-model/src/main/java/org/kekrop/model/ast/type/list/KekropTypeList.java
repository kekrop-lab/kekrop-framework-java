package org.kekrop.model.ast.type.list;

import java.util.Collections;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.collection.list.KekropList;
import org.kekrop.model.collection.list.ReadOnlyKekropList;

/**
 * A list for storing and managing {@link KekropType} instances.
 *
 * @param <T> the specific type of elements stored in the list
 */
public class KekropTypeList<T extends KekropType> extends KekropList<T>
        implements ReadOnlyKekropTypeList<T> {
    private static final KekropTypeList<?> EMPTY_SINGLETON = new ImmutableKekropTypeList<>();

    @NotNull
    @SuppressWarnings("unchecked")
    public static <T extends KekropType> KekropTypeList<T> empty() {
        return (KekropTypeList<T>) EMPTY_SINGLETON;
    }

    @NotNull
    public static <T extends KekropType> KekropTypeList<T> of() {
        return new KekropTypeList<>();
    }

    // javac fails to honor @SafeVarargs when the varargs array carries a TYPE_USE annotation on a
    // non-reifiable component (verified standalone repro, JDK 21); targeted suppression per user
    // decision 2026-08-01.
    @SafeVarargs
    @SuppressWarnings("varargs")
    @NotNull
    public static <T extends KekropType> KekropTypeList<T> of(T @NotNull ... input) {
        return new KekropTypeList<>(input);
    }

    @NotNull
    public static <T extends KekropType> KekropTypeList<T> copyOf(@NotNull List<T> list) {
        return new KekropTypeList<>(list);
    }

    @NotNull
    public static <T extends KekropType> KekropTypeList<T> copyOf(
            @NotNull ReadOnlyKekropTypeList<T> input) {
        return new KekropTypeList<>(input);
    }

    /**
     * Constructs an empty {@code KekropTypeList}.
     */
    KekropTypeList() {}

    /**
     * Constructs a {@code KekropTypeList} from the specified list.
     *
     * @param list the source list
     */
    KekropTypeList(@NotNull List<T> list) {
        super(list);
    }

    /**
     * Constructs a {@code KekropTypeList} from a read-only view.
     *
     * @param input the source list
     */
    KekropTypeList(@NotNull ReadOnlyKekropList<T> input) {
        super(input);
    }

    /**
     * Constructs a {@code KekropTypeList} from the specified varargs.
     *
     * @param input the types to include
     */
    // javac fails to honor @SafeVarargs when the varargs array carries a TYPE_USE annotation on a
    // non-reifiable component (verified standalone repro, JDK 21); targeted suppression per user
    // decision 2026-08-01.
    @SafeVarargs
    @SuppressWarnings("varargs")
    KekropTypeList(T @NotNull ... input) {
        super(input);
    }

    private static final class ImmutableKekropTypeList<E extends KekropType>
            extends KekropTypeList<E> {
        private ImmutableKekropTypeList() {
            super(Collections.emptyList(), true);
        }
    }

    protected KekropTypeList(List<T> list, boolean readOnly) {
        super(list, readOnly);
    }
}
