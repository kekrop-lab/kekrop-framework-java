package org.kekrop.database.testkit;

import java.io.File;
import java.util.Arrays;
import java.util.List;
import org.jetbrains.annotations.NotNull;

/**
 * Reads the entries of the classpath the current test JVM is actually running on — the raw fact behind
 * the two Testcontainers-presence checks that sit on either side of this module's two surefire
 * executions ({@code TestkitWithoutTestcontainersTest}, {@code KekropDatabaseExtensionModeTest}).
 *
 * <p><b>Why a classpath read at all, when a {@code Class.forName} probe already exists.</b> The
 * {@code without-testcontainers} execution excludes Testcontainers artifact by artifact
 * ({@code classpathDependencyExcludes} matches {@code groupId:artifactId} literally, never
 * transitively), and its guard historically checked one named class per named artifact. Both lists are
 * hand-maintained, and neither can see an artifact nobody wrote down: an {@code org.testcontainers}
 * module entering the tree through a version bump of {@code org.testcontainers:postgresql} is added to
 * no list by anyone, stays on the stripped classpath, and leaves that execution measuring a classpath no
 * consumer has — silently, and green. Asking the classpath what is on it needs no list to be kept in
 * step with anything.
 *
 * <p><b>Deliberately package-private and not named {@code Test*}</b>: surefire's default includes would
 * pick a {@code Test*}-named class up as a suite of its own.
 */
final class ClasspathEntries {

    /** The Maven local-repository path segment every artifact of the Testcontainers group sits under. */
    static final @NotNull String TESTCONTAINERS_GROUP_PATH = "/org/testcontainers/";

    private ClasspathEntries() {}

    /**
     * @return the current JVM's classpath entries, separators normalised to {@code /} so a path test
     *         reads the same on either OS
     */
    static @NotNull List<String> current() {
        return Arrays.stream(System.getProperty("java.class.path", "").split(File.pathSeparator))
                .filter(entry -> !entry.isBlank())
                .map(entry -> entry.replace('\\', '/'))
                .toList();
    }

    /**
     * @return every classpath entry that is an artifact of the {@code org.testcontainers} group
     */
    static @NotNull List<String> testcontainersArtifacts() {
        return current().stream()
                .filter(entry -> entry.contains(TESTCONTAINERS_GROUP_PATH))
                .toList();
    }

    /**
     * Whether {@code java.class.path} genuinely holds this module's own test classpath.
     *
     * <p>Asserted by both callers before they read anything into its contents, because the failure mode
     * otherwise is the silent one: a surefire configuration that hands the forked JVM a manifest-only
     * booter jar would leave this property naming one jar, no Testcontainers entry would be found, and
     * "nothing from that group is here" would read exactly like a measurement while measuring nothing.
     *
     * @return {@code true} if the module's own {@code target/test-classes} is on the classpath
     */
    static boolean isTheRealTestClasspath() {
        return current().stream().anyMatch(entry -> entry.endsWith("/target/test-classes"));
    }
}
