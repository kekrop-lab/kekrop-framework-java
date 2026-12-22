package org.kekrop.scheduler;

import java.util.function.Consumer;
import org.jetbrains.annotations.NotNull;

/** A second hand-written registrar, so a test can contribute to the shared builder from two providers. */
public final class SecondTestRegistrar implements KekropJobRegistrar {

    static final ThreadLocal<Consumer<KekropJobBuilder>> SCRIPT = new ThreadLocal<>();

    public SecondTestRegistrar() {
        // ServiceLoader needs a public no-argument constructor.
    }

    @Override
    public void register(@NotNull KekropJobBuilder jobs) {
        Consumer<KekropJobBuilder> script = SCRIPT.get();
        if (script != null) {
            script.accept(jobs);
        }
    }
}
