package org.kekrop.web.idempotency;

import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.lifecycle.KekropConfigSource;

/**
 * Reads the three keys of {@link KekropIdempotencyConfig} at the prefix {@value #PREFIX} from the shared
 * config source (WEB-IDEMPOTENCY-CONFIG-1): the file value, overridden by an environment variable such as
 * {@code WEB_IDEMPOTENCY_WAIT_TIMEOUT_SECONDS}. A bad value fails with a {@link KekropIdempotencyException}
 * naming the key and the raw value and is never replaced by the default (WEB-IDEMPOTENCY-CONFIG-2).
 */
public final class KekropIdempotencyConfigLoader {

    /** The config prefix of the module. */
    public static final @NotNull String PREFIX = "web-idempotency";

    static final String KEY_DATABASE_NAME = "database-name";
    static final String KEY_WAIT_TIMEOUT_SECONDS = "wait-timeout-seconds";
    static final String KEY_CLEANUP_INTERVAL_MINUTES = "cleanup-interval-minutes";

    private KekropIdempotencyConfigLoader() {}

    /**
     * Loads the configuration through {@code classLoader} and the real process environment.
     *
     * @param classLoader the class loader that sees the application's {@code kekrop.properties}
     * @return the validated configuration, the defaults standing for absent keys
     * @throws KekropIdempotencyException if a value is not an integer or breaks a bound of {@link
     *                                    KekropIdempotencyConfig}
     */
    public static @NotNull KekropIdempotencyConfig load(@NotNull ClassLoader classLoader) {
        Objects.requireNonNull(classLoader, "classLoader");
        return fromSource(KekropConfigSource.load(classLoader, PREFIX));
    }

    /**
     * Loads the configuration through {@code classLoader} and an explicit environment.
     *
     * @param classLoader the class loader that sees the application's {@code kekrop.properties}
     * @param environment the environment variables that override the file
     * @return the validated configuration, the defaults standing for absent keys
     * @throws KekropIdempotencyException as {@link #load(ClassLoader)}
     */
    public static @NotNull KekropIdempotencyConfig load(
            @NotNull ClassLoader classLoader, @NotNull Map<String, String> environment) {
        Objects.requireNonNull(classLoader, "classLoader");
        Objects.requireNonNull(environment, "environment");
        return fromSource(KekropConfigSource.load(classLoader, PREFIX, environment));
    }

    private static @NotNull KekropIdempotencyConfig fromSource(@NotNull KekropConfigSource source) {
        // Absent selects the default database; a present-but-blank value reaches the record
        // unchanged
        // and is refused there, naming the key.
        String databaseName = source.get(KEY_DATABASE_NAME).orElse(null);
        int waitTimeoutSeconds =
                parseInt(
                        source,
                        KEY_WAIT_TIMEOUT_SECONDS,
                        KekropIdempotencyConfig.DEFAULT_WAIT_TIMEOUT_SECONDS);
        int cleanupIntervalMinutes =
                parseInt(
                        source,
                        KEY_CLEANUP_INTERVAL_MINUTES,
                        KekropIdempotencyConfig.DEFAULT_CLEANUP_INTERVAL_MINUTES);
        return new KekropIdempotencyConfig(
                databaseName, waitTimeoutSeconds, cleanupIntervalMinutes);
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
            throw new KekropIdempotencyException(
                    "Configuration key '"
                            + PREFIX
                            + "."
                            + key
                            + "' must be an integer, got '"
                            + value
                            + "'.",
                    e);
        }
    }
}
