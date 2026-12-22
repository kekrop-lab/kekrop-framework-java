package org.kekrop.engine.chain;

import java.lang.annotation.Annotation;
import org.jetbrains.annotations.NotNull;
import org.kekrop.engine.Context;
import org.kekrop.engine.Handler;

/**
 * A second handler that also owns {@link OrderZ}, used only to drive the duplicate-{@code handles()}
 * fail-fast scenario: with both this and {@link AppendAHandler} loaded, two handlers claim the same
 * annotation, which {@code HandlerChain} must reject <b>before any class file is read or written</b>.
 * <p>
 * Its {@link #handle(Context)} is a no-op because it must never be reached: the run is expected to abort
 * during chain construction. Public with a public no-arg constructor so {@code ServiceLoader} can
 * instantiate it.
 */
public final class DuplicateAHandler implements Handler {

    public DuplicateAHandler() {
        // ServiceLoader requires an accessible public no-arg constructor.
    }

    @NotNull
    @Override
    public Class<? extends Annotation> handles() {
        return OrderZ.class;
    }

    @Override
    public void handle(@NotNull Context ctx) {
        throw new AssertionError(
                "DuplicateAHandler.handle must never run: the duplicate handles() "
                        + "must abort the chain before any class is processed.");
    }
}
