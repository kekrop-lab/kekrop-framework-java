package org.kekrop.maven;

import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;
import org.jetbrains.annotations.NotNull;

/**
 * The plugin's own version, read from a resource the build stamps by resource filtering
 * ({@code org/kekrop/maven/kekrop-plugin.properties}, key {@code version}), never hand-typed
 * (MAVEN-PLUGIN-DISCOVERY-19).
 * <p>
 * <b>Why a stamped resource:</b> the value is taken from the project version at build time, so it cannot
 * drift from the artifact actually running, and the version check is only as trustworthy as its reference
 * value. The reader fails closed: an unstamped build stops the plugin instead of comparing against a
 * placeholder. Stateless; safe to call from any thread.
 */
final class KekropPluginVersion {

    private static final String RESOURCE = "kekrop-plugin.properties";

    private KekropPluginVersion() {}

    /**
     * Returns the plugin's own version, read from the stamped resource on every call (nothing is cached).
     *
     * @return the version with surrounding whitespace stripped, never {@code null} or blank
     * @throws IllegalStateException if the resource is missing from the plugin jar, cannot be read, has no
     *                               {@code version} key, has a blank one, or still holds an unresolved
     *                               {@code ${...}} placeholder (the build did not filter it)
     */
    @NotNull
    static String get() {
        try (InputStream in = KekropPluginVersion.class.getResourceAsStream(RESOURCE)) {
            if (in == null) {
                throw new IllegalStateException(
                        "Build-stamped resource '" + RESOURCE + "' is missing");
            }
            Properties properties = new Properties();
            properties.load(in);
            String version = properties.getProperty("version");
            // An unfiltered build would leave the literal placeholder behind.
            if (version == null || version.isBlank() || version.contains("${")) {
                throw new IllegalStateException(
                        "Resource '" + RESOURCE + "' carries no resolved version");
            }
            return version.strip();
        } catch (IOException e) {
            throw new IllegalStateException(
                    "Could not read build-stamped resource '" + RESOURCE + "'", e);
        }
    }
}
