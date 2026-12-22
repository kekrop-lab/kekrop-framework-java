package org.kekrop.engine.e5;

import java.lang.annotation.Annotation;
import org.jetbrains.annotations.NotNull;
import org.kekrop.engine.Context;
import org.kekrop.engine.Handler;
import org.kekrop.engine.e4.FeatureA;

/**
 * A handler that reaches two neighbors without changing either: it only <b>reads</b> {@code Outer$Inner}
 * through {@link Context#neighbor(String)}, and <b>requests the builder</b> of {@code Outer$Inner$Deep}
 * through {@link Context#editNeighbor(String)} without calling any mutator on it. Public with a public
 * no-arg constructor so {@code ServiceLoader} can instantiate it.
 */
public final class ReadAndDeclineNeighborsHandler implements Handler {

    /** The neighbor that is only read. */
    @NotNull public static final String READ_ONLY_NEIGHBOR = Outer.Inner.class.getName();

    /** The neighbor whose builder is requested and then declined. */
    @NotNull public static final String DECLINED_NEIGHBOR = Outer.Inner.Deep.class.getName();

    public ReadAndDeclineNeighborsHandler() {
        // ServiceLoader requires an accessible public no-arg constructor.
    }

    @NotNull
    @Override
    public Class<? extends Annotation> handles() {
        return FeatureA.class;
    }

    @Override
    public void handle(@NotNull Context ctx) {
        ctx.neighbor(READ_ONLY_NEIGHBOR);
        ctx.editNeighbor(DECLINED_NEIGHBOR);
    }
}
