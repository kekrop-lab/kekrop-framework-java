package org.kekrop.maven;

import java.nio.file.Path;
import java.util.Map;
import org.apache.maven.plugin.MojoExecutionException;
import org.jetbrains.annotations.NotNull;

/**
 * Fails the build when a scanned Kekrop handler's version differs from the plugin's own version
 * (MAVEN-PLUGIN-DISCOVERY-17, -18).
 * <p>
 * <b>Why:</b> a boxed lib built for another Kekrop version would otherwise surface later as an unexplained
 * linkage error or as silently different codegen, far from its cause. Failing before any handler is
 * resolved names the offending dependency and the fix instead.
 * <p>
 * Only handlers whose groupId is {@value #KEKROP_GROUP_ID} are compared; a handler of any other groupId
 * (a third-party feature) is never checked. The comparison is an exact string match, with no version
 * normalisation. Stateless; safe to call from any thread.
 */
final class HandlerVersionCheck {

    /** The groupId of Kekrop's own modules; only handlers with this groupId are version-compared. */
    static final String KEKROP_GROUP_ID = "org.kekrop.framework";

    /**
     * The prefix every mismatch message starts with, followed by a colon. <b>Stable contract:</b> build
     * the integration test pins it (MAVEN-PLUGIN-DISCOVERY-17) and users may match on it in build logs, so
     * changing it is a change of the plugin's public behaviour, not a refactoring. The text after the
     * colon is diagnostic.
     */
    static final String MESSAGE_PREFIX = "Kekrop version mismatch";

    private HandlerVersionCheck() {}

    /**
     * Verifies every scanned handler of the Kekrop groupId against the plugin version. Fails on the first
     * mismatch in the iteration order of {@code scanned}; the scanner's map is ordered by (groupId,
     * artifactId, version), so which mismatch is reported is deterministic.
     *
     * @param scanned       scanned handlers mapped to the jar carrying their descriptor (the jar is named in
     *                      the message so the user can find the offending lib), never {@code null}; may be
     *                      empty, in which case nothing is checked
     * @param pluginVersion the plugin's own version, compared by exact equality, never {@code null}
     * @throws MojoExecutionException if a handler with groupId {@value #KEKROP_GROUP_ID} names a version
     *                                other than {@code pluginVersion}; the message starts with
     *                                {@value #MESSAGE_PREFIX} and names the jar, the handler coordinates
     *                                and both versions
     */
    static void verify(
            @NotNull Map<HandlerCoordinates, Path> scanned, @NotNull String pluginVersion)
            throws MojoExecutionException {
        for (Map.Entry<HandlerCoordinates, Path> entry : scanned.entrySet()) {
            HandlerCoordinates handler = entry.getKey();
            if (KEKROP_GROUP_ID.equals(handler.groupId())
                    && !pluginVersion.equals(handler.version())) {
                throw new MojoExecutionException(
                        MESSAGE_PREFIX
                                + ": the dependency '"
                                + entry.getValue()
                                + "' names the handler '"
                                + handler.groupId()
                                + ":"
                                + handler.artifactId()
                                + ":"
                                + handler.version()
                                + "', but kekrop-maven-plugin is version "
                                + pluginVersion
                                + ". Align the Kekrop versions: use the same version for the plugin and every"
                                + " Kekrop library.");
            }
        }
    }
}
