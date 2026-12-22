package org.kekrop.engine;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * One resource found on the run's compile classpath by {@link Context#readClasspathResources(String)}: the
 * raw bytes plus the classpath entry (a dependency jar or a reactor module's output directory) it came from.
 *
 * @param origin  the classpath entry holding the resource, as a file-system path (the jar file or the
 *                directory root) — meant for diagnostics that must name the artifact; never {@code null}
 * @param content the resource's raw bytes, never {@code null}
 */
public record ClasspathResource(@NotNull String origin, byte @NotNull [] content) {

    /**
     * Validates the components. The {@code content} array is stored as given, not copied, so the caller must
     * not mutate it afterwards.
     *
     * @throws NullPointerException if {@code origin} or {@code content} is {@code null}
     */
    public ClasspathResource {
        Objects.requireNonNull(origin, "origin");
        Objects.requireNonNull(content, "content");
    }
}
