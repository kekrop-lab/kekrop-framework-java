package org.kekrop.model.collection.list;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import org.jetbrains.annotations.NotNull;

/**
 * A generic implementation of {@link KekropList} for storing arbitrary objects.
 */
public final class KekropGenericList<T> extends KekropList<T> {

    @NotNull
    @SuppressWarnings("unchecked")
    public static <T> ReadOnlyKekropList<T> empty() {
        return (ReadOnlyKekropList<T>) KekropList.SHARED_EMPTY;
    }

    @NotNull
    public static <T> KekropGenericList<T> of() {
        return new KekropGenericList<>();
    }

    // javac fails to honor @SafeVarargs when the varargs array carries a TYPE_USE annotation on a
    // non-reifiable component (verified standalone repro, JDK 21); targeted suppression per user
    // decision 2026-08-01.
    @SafeVarargs
    @SuppressWarnings("varargs")
    @NotNull
    public static <T> KekropGenericList<T> of(T @NotNull ... elements) {
        return new KekropGenericList<>(elements);
    }

    @NotNull
    public static <T> KekropGenericList<T> copyOf(@NotNull List<T> list) {
        return new KekropGenericList<>(list);
    }

    @NotNull
    public static <T> KekropGenericList<T> copyOf(@NotNull Collection<T> collection) {
        return new KekropGenericList<>(collection);
    }

    @NotNull
    public static <T> KekropGenericList<T> copyOf(@NotNull ReadOnlyKekropList<? extends T> input) {
        return new KekropGenericList<>(input);
    }

    KekropGenericList() {
        super();
    }

    // javac fails to honor @SafeVarargs when the varargs array carries a TYPE_USE annotation on a
    // non-reifiable component (verified standalone repro, JDK 21); targeted suppression per user
    // decision 2026-08-01.
    @SafeVarargs
    @SuppressWarnings("varargs")
    KekropGenericList(T @NotNull ... elements) {
        super(elements);
    }

    KekropGenericList(@NotNull List<T> list) {
        super(new ArrayList<>(list));
    }

    KekropGenericList(@NotNull Collection<T> collection) {
        super(collection);
    }

    KekropGenericList(@NotNull ReadOnlyKekropList<? extends T> input) {
        super(input);
    }
}
