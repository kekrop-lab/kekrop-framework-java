package org.kekrop.scheduler;

import java.util.function.Consumer;
import org.jetbrains.annotations.NotNull;

/** A hand-written registrar whose jobs the running test supplies on its own thread. */
public final class FirstTestRegistrar implements KekropJobRegistrar {

    static final ThreadLocal<Consumer<KekropJobBuilder>> SCRIPT = new ThreadLocal<>();

    public FirstTestRegistrar() {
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
