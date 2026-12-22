package org.kekrop.model.ast.method.list;

import java.util.Collections;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.method.KekropMethod;
import org.kekrop.model.collection.list.KekropList;
import org.kekrop.model.collection.list.ReadOnlyKekropList;

/**
 * A list for storing and managing {@link KekropMethod} instances.
 *
 * @param <T> the type of method stored in the list
 */
public class KekropMethodList<T extends KekropMethod> extends KekropList<T>
        implements ReadOnlyKekropMethodList<T> {
    private static final KekropMethodList<?> EMPTY_SINGLETON = new ImmutableKekropMethodList<>();

    @NotNull
    @SuppressWarnings("unchecked")
    public static <T extends KekropMethod> KekropMethodList<T> empty() {
        return (KekropMethodList<T>) EMPTY_SINGLETON;
    }

    @NotNull
    public static <T extends KekropMethod> KekropMethodList<T> of() {
        return new KekropMethodList<>();
    }

    // javac fails to honor @SafeVarargs when the varargs array carries a TYPE_USE annotation on a
    // non-reifiable component (verified standalone repro, JDK 21); targeted suppression per user
    // decision 2026-08-01.
    @SafeVarargs
    @SuppressWarnings("varargs")
    @NotNull
    public static <T extends KekropMethod> KekropMethodList<T> of(T @NotNull ... input) {
        return new KekropMethodList<>(input);
    }

    @NotNull
    public static <T extends KekropMethod> KekropMethodList<T> copyOf(@NotNull List<T> list) {
        return new KekropMethodList<>(list);
    }

    @NotNull
    public static <T extends KekropMethod> KekropMethodList<T> copyOf(
            @NotNull ReadOnlyKekropMethodList<T> input) {
        return new KekropMethodList<>(input);
    }

    @NotNull
    public static <T extends KekropMethod> KekropMethodList<T> copyOf(
            @NotNull ReadOnlyKekropList<T> input) {
        return new KekropMethodList<>(input);
    }

    KekropMethodList() {
        super();
    }

    KekropMethodList(@NotNull List<T> list) {
        super(list);
    }

    // javac fails to honor @SafeVarargs when the varargs array carries a TYPE_USE annotation on a
    // non-reifiable component (verified standalone repro, JDK 21); targeted suppression per user
    // decision 2026-08-01.
    @SafeVarargs
    @SuppressWarnings("varargs")
    KekropMethodList(T @NotNull ... input) {
        super(input);
    }

    KekropMethodList(@NotNull ReadOnlyKekropList<T> input) {
        super(input);
    }

    private static final class ImmutableKekropMethodList<E extends KekropMethod>
            extends KekropMethodList<E> {
        private ImmutableKekropMethodList() {
            super(Collections.emptyList(), true);
        }
    }

    protected KekropMethodList(List<T> list, boolean readOnly) {
        super(list, readOnly);
    }
}
