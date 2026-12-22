package org.kekrop.engine.chain;

import java.lang.annotation.Annotation;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.kekrop.engine.Context;
import org.kekrop.engine.Handler;

/**
 * A handler owning {@link OrderZ} that declares {@code after(}{@link OrderB}{@code )}, used only to drive
 * the cycle fail-fast scenario: paired with {@link AppendBHandler} (which owns {@link OrderB} and is
 * {@code after(}{@link OrderZ}{@code )}) it forms the 2-cycle {@code Z -> B -> Z}, which
 * {@code HandlerChain} must reject <b>before any class file is read or written</b>.
 * <p>
 * Its {@link #handle(Context)} is a no-op because it must never be reached: the run is expected to abort
 * during chain construction. Public with a public no-arg constructor so {@code ServiceLoader} can
 * instantiate it.
 */
public final class CyclicAHandler implements Handler {

    public CyclicAHandler() {
        // ServiceLoader requires an accessible public no-arg constructor.
    }

    @NotNull
    @Override
    public Class<? extends Annotation> handles() {
        return OrderZ.class;
    }

    @NotNull
    @Override
    public Set<Class<? extends Annotation>> after() {
        return Set.of(OrderB.class);
    }

    @Override
    public void handle(@NotNull Context ctx) {
        throw new AssertionError(
                "CyclicAHandler.handle must never run: the cycle must abort the chain "
                        + "before any class is processed.");
    }
}
