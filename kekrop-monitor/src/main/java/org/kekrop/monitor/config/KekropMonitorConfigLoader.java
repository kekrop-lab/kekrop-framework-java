package org.kekrop.monitor.config;

import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.lifecycle.KekropConfigSource;
import org.kekrop.monitor.KekropMonitorException;

/**
 * Loads a {@link KekropMonitorConfig} from the shared, application-wide config source ({@code
 * KekropConfigSource}, {@code kekrop-lifecycle}) at the {@value #PREFIX} prefix (MONITOR-CONFIG-4,
 * MONITOR-CONFIG-5). Recognized keys: {@value #KEY_ENABLED} (exactly {@code "true"} or {@code "false"},
 * case-insensitive), {@value #KEY_PORT} and {@value #KEY_CHECK_TIMEOUT_SECONDS} (integers); a value is
 * trusted structurally only here, the {@link KekropMonitorConfig} constructor enforces the invariants.
 *
 * <p>Not instantiable: every member is static (MONITOR-CONFIG-9).
 */
public final class KekropMonitorConfigLoader {

    /** This module's own {@link KekropConfigSource} prefix. */
    public static final @NotNull String PREFIX = "monitor";

    static final String KEY_ENABLED = "enabled";
    static final String KEY_PORT = "port";
    static final String KEY_CHECK_TIMEOUT_SECONDS = "check-timeout-seconds";

    private KekropMonitorConfigLoader() {}

    /**
     * Loads {@value KekropConfigSource#RESOURCE_NAME} from {@code classLoader}'s classpath (through the
     * shared {@link KekropConfigSource}, prefix {@value #PREFIX}) and builds the resulting
     * {@link KekropMonitorConfig}.
     *
     * @param classLoader the class loader to resolve {@value KekropConfigSource#RESOURCE_NAME} from,
     *                    never {@code null}
     * @return the loaded configuration, never {@code null}
     * @throws KekropMonitorException if a present value fails to parse as its target type, or fails
     *                                 {@link KekropMonitorConfig}'s own construction-time validation
     * @throws org.kekrop.lifecycle.KekropLifecycleException if the shared config source refuses to load (for
     *                                 example more than one distinct {@value KekropConfigSource#RESOURCE_NAME}
     *                                 is visible on the classpath)
     */
    public static @NotNull KekropMonitorConfig load(@NotNull ClassLoader classLoader) {
        Objects.requireNonNull(classLoader, "classLoader");
        return fromSource(KekropConfigSource.load(classLoader, PREFIX));
    }

    /**
     * Like {@link #load(ClassLoader)}, but resolves the override half against a caller-supplied
     * {@code environment} rather than {@link System#getenv()}, so a test controls the override half
     * without touching the process environment. Production code calls {@link #load(ClassLoader)}.
     *
     * @param classLoader the class loader to resolve {@value KekropConfigSource#RESOURCE_NAME} from,
     *                    never {@code null}
     * @param environment the environment to resolve overrides from instead of {@link System#getenv()},
     *                    never {@code null}
     * @return the loaded configuration, never {@code null}
     * @throws KekropMonitorException if a present value fails to parse as its target type, or fails
     *                                 {@link KekropMonitorConfig}'s own construction-time validation
     * @throws org.kekrop.lifecycle.KekropLifecycleException if the shared config source refuses to load (for
     *                                 example more than one distinct {@value KekropConfigSource#RESOURCE_NAME}
     *                                 is visible on the classpath)
     */
    public static @NotNull KekropMonitorConfig load(
            @NotNull ClassLoader classLoader, @NotNull Map<String, String> environment) {
        Objects.requireNonNull(classLoader, "classLoader");
        Objects.requireNonNull(environment, "environment");
        return fromSource(KekropConfigSource.load(classLoader, PREFIX, environment));
    }

    /**
     * Package-private test seam: builds the {@link KekropMonitorConfig} from an already-built
     * {@link KekropConfigSource}, without touching the classpath.
     *
     * @param source the already-built source scoped to {@value #PREFIX}, never {@code null}
     * @return the built configuration, never {@code null}
     * @throws KekropMonitorException if a present value fails to parse as its target type, or fails
     *                                 {@link KekropMonitorConfig}'s own construction-time validation
     */
    static @NotNull KekropMonitorConfig fromSource(@NotNull KekropConfigSource source) {
        Objects.requireNonNull(source, "source");

        boolean enabled = parseBoolean(source, KEY_ENABLED, KekropMonitorConfig.DEFAULT_ENABLED);
        int port = parseInt(source, KEY_PORT, KekropMonitorConfig.DEFAULT_PORT);
        int checkTimeoutSeconds =
                parseInt(
                        source,
                        KEY_CHECK_TIMEOUT_SECONDS,
                        KekropMonitorConfig.DEFAULT_CHECK_TIMEOUT_SECONDS);

        return new KekropMonitorConfig(enabled, port, checkTimeoutSeconds);
    }

    private static int parseInt(
            @NotNull KekropConfigSource source, @NotNull String key, int defaultValue) {
        String value = source.get(key).orElse(null);
        if (value == null) {
            return defaultValue;
        }
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            throw new KekropMonitorException(
                    "Monitor configuration key '"
                            + key
                            + "' must be an integer, got '"
                            + value
                            + "'.",
                    e);
        }
    }

    @SuppressWarnings("SameParameterValue") // mirrors parseInt above, a general key/default parsing
    // helper whose only current caller happens to pass one key/default pair
    private static boolean parseBoolean(
            @NotNull KekropConfigSource source, @NotNull String key, boolean defaultValue) {
        String value = source.get(key).orElse(null);
        if (value == null) {
            return defaultValue;
        }
        String trimmed = value.trim();
        if (trimmed.equalsIgnoreCase("true")) {
            return true;
        }
        if (trimmed.equalsIgnoreCase("false")) {
            return false;
        }
        throw new KekropMonitorException(
                "Monitor configuration key '"
                        + key
                        + "' must be 'true' or 'false', got '"
                        + value
                        + "'.");
    }
}
