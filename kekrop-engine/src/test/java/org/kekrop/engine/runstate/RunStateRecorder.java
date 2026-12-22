package org.kekrop.engine.runstate;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import org.jetbrains.annotations.NotNull;

/**
 * Static, test-only recorder (ServiceLoader builds the handlers itself, so there is no instance to hand a
 * collector to): maps a call label to the holder identity that call saw. Cleared per test via
 * {@link #reset()}. Test fixture only; the engine under test holds no static state.
 */
public final class RunStateRecorder {

    @NotNull
    private static final Map<String, Object> SEEN =
            Collections.synchronizedMap(new LinkedHashMap<>());

    private RunStateRecorder() {}

    public static void reset() {
        SEEN.clear();
    }

    static void record(@NotNull String label, @NotNull Object seen) {
        SEEN.put(label, seen);
    }

    @NotNull
    public static Map<String, Object> seen() {
        return new LinkedHashMap<>(SEEN);
    }
}
