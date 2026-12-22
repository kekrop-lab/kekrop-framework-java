package org.kekrop.engine.e5;

import java.lang.annotation.Annotation;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNull;
import org.kekrop.engine.Context;
import org.kekrop.engine.Handler;
import org.kekrop.engine.e4.FeatureA;

/**
 * A read-only handler for the never-classload neighbor oracle: it owns {@link FeatureA} and, on the handled
 * class, only <b>reads</b> two neighbors through {@link Context#neighbor(String)} — {@code Outer$Inner}
 * (staged under the classes folder by the test) and {@code Outer$Inner$Deep} (left out of the classes folder,
 * so it resolves only from the compile classpath). It never edits anything. Public with a public no-arg
 * constructor so {@code ServiceLoader} can instantiate it.
 */
public final class ReadNeighborsHandler implements Handler {

    /** The neighbor the test stages under the classes folder. */
    @NotNull public static final String CLASSES_DIR_NEIGHBOR = Outer.Inner.class.getName();

    /** The neighbor the test does NOT stage, so only the classpath fallback can resolve it. */
    @NotNull public static final String CLASSPATH_ONLY_NEIGHBOR = Outer.Inner.Deep.class.getName();

    /** Counts the neighbor reads that completed; reset by the test before a run. */
    @NotNull public static final AtomicInteger NEIGHBORS_READ = new AtomicInteger();

    public ReadNeighborsHandler() {
        // ServiceLoader requires an accessible public no-arg constructor.
    }

    @NotNull
    @Override
    public Class<? extends Annotation> handles() {
        return FeatureA.class;
    }

    @Override
    public void handle(@NotNull Context ctx) {
        ctx.neighbor(CLASSES_DIR_NEIGHBOR);
        NEIGHBORS_READ.incrementAndGet();
        ctx.neighbor(CLASSPATH_ONLY_NEIGHBOR);
        NEIGHBORS_READ.incrementAndGet();
    }
}
