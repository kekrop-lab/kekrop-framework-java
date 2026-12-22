package org.kekrop.engine.gap3b;

import org.jetbrains.annotations.NotNull;

/** A method that wants a {@code Number}, for a generated body that passes a captured value on. */
public final class NumberSink {

    private NumberSink() {}

    public static int take(@NotNull Number number) {
        return number.intValue();
    }
}
