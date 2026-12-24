package org.kekrop.logger.handler;

import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.kekrop.logger.Loggable;

/** Methods typed by a type variable only inside type arguments, each wrapped by {@code @Loggable}. */
public class LoggableGenericArgumentsTarget<T> {

    @Loggable
    public int sizeOf(@NotNull List<T> items) {
        return items.size();
    }

    @NotNull
    @Loggable
    public List<T> same(@NotNull List<T> items) {
        return items;
    }

    @Loggable
    public <U> int count(@NotNull List<U> items) {
        return items.size();
    }

    @Loggable
    public int nested(@NotNull Map<String, List<T>> groups) {
        return groups.size();
    }

    @Loggable
    public int wildcard(@NotNull List<? extends T> items) {
        return items.size();
    }
}
