package org.kekrop.database.handler;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;
import org.jetbrains.annotations.NotNull;
import org.kekrop.engine.EngineInput;
import org.kekrop.engine.EngineLog;
import org.kekrop.engine.KekropEngine;

/**
 * Runs a real {@code KekropEngine} in tests: the engine reads dependency resources only from a
 * {@link URLClassLoader}'s own entries ({@code ENGINE-RESOURCE-21}), so each run gets a URL loader with no
 * entries of its own, whose parent supplies the test classpath for class lookups. The loader is opened and
 * closed around the run, so no test leaks it.
 */
public final class EngineTestClassLoaders {

    private EngineTestClassLoaders() {}

    /**
     * Runs a default {@link KekropEngine} over {@code classesDir}; the run's loader is closed afterwards.
     *
     * @param classesDir the compiled-classes directory to weave, never {@code null}
     */
    public static void runEngine(@NotNull Path classesDir) {
        runEngine(new KekropEngine(), classesDir);
    }

    /**
     * Runs a {@link KekropEngine} logging through {@code log} over {@code classesDir}; the run's loader is
     * closed afterwards.
     *
     * @param log        the engine log, never {@code null}
     * @param classesDir the compiled-classes directory to weave, never {@code null}
     */
    public static void runEngine(@NotNull EngineLog log, @NotNull Path classesDir) {
        runEngine(new KekropEngine(log), classesDir);
    }

    /**
     * Runs a default {@link KekropEngine} over {@code classesDir} with a caller-built {@code loader}; the
     * loader is closed afterwards, so the caller must not use it past this call.
     *
     * @param classesDir the compiled-classes directory to weave, never {@code null}
     * @param loader     the run's loader, closed by this call, never {@code null}
     */
    public static void runEngine(@NotNull Path classesDir, @NotNull URLClassLoader loader) {
        runEngine(new KekropEngine(), classesDir, loader);
    }

    /**
     * Same as {@link #runEngine(Path, URLClassLoader)}, with the engine logging through {@code log}.
     *
     * @param log        the engine log, never {@code null}
     * @param classesDir the compiled-classes directory to weave, never {@code null}
     * @param loader     the run's loader, closed by this call, never {@code null}
     */
    public static void runEngine(
            @NotNull EngineLog log, @NotNull Path classesDir, @NotNull URLClassLoader loader) {
        runEngine(new KekropEngine(log), classesDir, loader);
    }

    private static void runEngine(@NotNull KekropEngine engine, @NotNull Path classesDir) {
        runEngine(
                engine,
                classesDir,
                new URLClassLoader(new URL[0], EngineTestClassLoaders.class.getClassLoader()));
    }

    private static void runEngine(
            @NotNull KekropEngine engine,
            @NotNull Path classesDir,
            @NotNull URLClassLoader runLoader) {
        try (URLClassLoader loader = runLoader) {
            engine.run(new EngineInput(classesDir, loader));
        } catch (IOException e) {
            throw new UncheckedIOException("closing the engine-run class loader failed", e);
        }
    }
}
