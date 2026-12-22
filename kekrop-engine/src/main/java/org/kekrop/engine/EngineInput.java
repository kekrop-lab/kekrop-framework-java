package org.kekrop.engine;

import java.nio.file.Path;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * The immutable input to a single {@link KekropEngine#run(EngineInput)} pass.
 * <p>
 * It carries two things, and optionally a {@link WriteListener}:
 * <ul>
 *   <li>{@code classesDir} — the root of the compiled {@code .class} output the engine reads, edits,
 *       and writes back into;</li>
 *   <li>{@code classLoader} — one loader that serves two roles: handlers are discovered through it
 *       ({@link java.util.ServiceLoader}, including its parents), and a class absent from {@code classesDir} is read
 *       through it as a plain resource ({@code getResourceAsStream}), never classloaded. In production
 *       (the Maven plugin) it is a {@link java.net.URLClassLoader} over the project's compile or test
 *       classpath whose parent chain is the resolved handler modules and then the plugin's own class
 *       realm, so handlers come from the parents and the project's types from the leaf, and codegen never
 *       leaks into the user application's runtime classpath. In a test it is typically the test classpath
 *       loader, where the test {@code Handler} is registered.</li>
 * </ul>
 * There is deliberately <b>no</b> target field: the engine reads every class under {@code classesDir}
 * and matches each by annotation name against the loaded handlers (the cheap {@code AnnotationProbe}
 * pre-filter), so the input needs no per-class selection.
 */
public final class EngineInput {

    @NotNull private final Path classesDir;

    @NotNull private final ClassLoader classLoader;

    @NotNull private final WriteListener writeListener;

    /**
     * Creates an engine input over a compiled-output folder and the loader its handlers live in.
     *
     * @param classesDir  the root folder of compiled {@code .class} files, never {@code null}
     * @param classLoader the loader handlers are discovered from, never {@code null}
     * @throws NullPointerException if either argument is {@code null} (fail-fast: a missing input is a
     *                              programming error, not a recoverable runtime condition)
     */
    public EngineInput(@NotNull Path classesDir, @NotNull ClassLoader classLoader) {
        this(classesDir, classLoader, (file, content) -> {});
    }

    /**
     * Creates an engine input whose run tells {@code writeListener} about each file before writing it.
     *
     * @param classesDir    the root folder of compiled {@code .class} files, never {@code null}
     * @param classLoader   the loader handlers are discovered from, never {@code null}
     * @param writeListener told about each file about to be written, never {@code null}
     * @throws NullPointerException if any argument is {@code null}
     */
    public EngineInput(
            @NotNull Path classesDir,
            @NotNull ClassLoader classLoader,
            @NotNull WriteListener writeListener) {
        this.classesDir = Objects.requireNonNull(classesDir, "classesDir");
        this.classLoader = Objects.requireNonNull(classLoader, "classLoader");
        this.writeListener = Objects.requireNonNull(writeListener, "writeListener");
    }

    /**
     * Returns the listener told about each file before it is written.
     *
     * @return the write listener, never {@code null}
     */
    @NotNull
    public WriteListener writeListener() {
        return writeListener;
    }

    /**
     * Returns the root folder of compiled {@code .class} files the engine processes.
     *
     * @return the compiled-output root, never {@code null}
     */
    @NotNull
    public Path classesDir() {
        return classesDir;
    }

    /**
     * Returns the class loader handlers are discovered from.
     *
     * @return the handler class loader, never {@code null}
     */
    @NotNull
    public ClassLoader classLoader() {
        return classLoader;
    }
}
