package org.kekrop.engine.runcomplete;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.jetbrains.annotations.NotNull;

/**
 * A tiny, static, test-only recorder for the {@code runComplete} ordering oracle
 * ({@code KekropEngineRunCompleteTest}): {@link FirstOrderHandler}/{@link SecondOrderHandler} each append
 * their own name to this shared list from inside {@code Handler#runComplete(Context)}, so the test can
 * assert the calls actually happened in chain order. Static because {@code ServiceLoader} constructs each
 * handler itself (no test-controlled instance to hand a per-test collector to); {@link #reset()} clears the
 * list at the start of each test that uses it, so no state leaks between tests.
 */
final class RunCompleteOrderRecorder {

    @NotNull
    private static final List<String> CALLS = Collections.synchronizedList(new ArrayList<>());

    private RunCompleteOrderRecorder() {}

    static void reset() {
        CALLS.clear();
    }

    static void record(@NotNull String name) {
        CALLS.add(name);
    }

    @NotNull
    static List<String> calls() {
        return new ArrayList<>(CALLS);
    }
}
