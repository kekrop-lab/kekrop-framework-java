package org.kekrop.engine;

import java.nio.file.Path;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * The fixed set of release-time inputs a {@link ReleaseAction} receives: the project base directory, its
 * resources directory and the project's own version string, verbatim (ENGINE-RELEASE-3). A {@code null}
 * component is rejected with {@link NullPointerException}.
 * <p>
 * <b>Deliberately minimal, and NOT a build directory or a compiled-classes folder (ENGINE-RELEASE-4).</b> A
 * concrete action that needs this project's prior build output (e.g. a current-model snapshot a normal
 * {@code compile}/{@code process-classes} already produced) derives that path itself from
 * {@link #projectBaseDir()} under the standard Maven {@code target/} convention — see the concrete action's
 * own Javadoc for how, and for the clear-error contract when that prior output is absent.
 *
 * @param projectBaseDir the project's own base directory (Maven's {@code ${project.basedir}}), never
 *                        {@code null}
 * @param resourcesDir   the project's main resources directory (ordinarily
 *                        {@code <projectBaseDir>/src/main/resources}), never {@code null} — a release
 *                        action reads/writes here directly, never through {@link Context}, which is
 *                        scoped to a live {@link KekropEngine} run this action is never part of
 * @param projectVersion the project's own version string, exactly as Maven resolves it (a {@code
 *                        -SNAPSHOT} suffix included when present — a concrete action decides for itself
 *                        whether that is a refusal), never {@code null}
 */
public record ReleaseActionContext(
        @NotNull Path projectBaseDir, @NotNull Path resourcesDir, @NotNull String projectVersion) {

    /**
     * Validates the components; none is further checked or normalized.
     *
     * @throws NullPointerException if any component is {@code null}
     */
    public ReleaseActionContext {
        Objects.requireNonNull(projectBaseDir, "projectBaseDir");
        Objects.requireNonNull(resourcesDir, "resourcesDir");
        Objects.requireNonNull(projectVersion, "projectVersion");
    }
}
