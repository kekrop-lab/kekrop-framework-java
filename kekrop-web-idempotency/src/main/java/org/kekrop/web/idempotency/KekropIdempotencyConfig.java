package org.kekrop.web.idempotency;

import org.jetbrains.annotations.Nullable;

/**
 * The module's configuration (WEB-IDEMPOTENCY-CONFIG-1), read by {@link KekropIdempotencyConfigLoader}.
 *
 * @param databaseName           the name of the {@code KekropDatabase} the store uses, {@code null} for the
 *                               default database; never blank
 * @param waitTimeoutSeconds     how long a concurrent call waits for the first one, from 1 to {@value
 *                               #MAX_WAIT_TIMEOUT_SECONDS}
 * @param cleanupIntervalMinutes the period of the cleanup job, at least 1
 */
public record KekropIdempotencyConfig(
        @Nullable String databaseName, int waitTimeoutSeconds, int cleanupIntervalMinutes) {

    /** The default of {@code wait-timeout-seconds}. */
    public static final int DEFAULT_WAIT_TIMEOUT_SECONDS = 10;

    /**
     * The upper bound of {@code wait-timeout-seconds}: PostgreSQL's {@code lock_timeout} is an int of
     * milliseconds, at most 2147483647 ms, i.e. 2147483 whole seconds.
     */
    public static final int MAX_WAIT_TIMEOUT_SECONDS = 2_147_483;

    /** The default of {@code cleanup-interval-minutes}: hourly. */
    public static final int DEFAULT_CLEANUP_INTERVAL_MINUTES = 60;

    /**
     * Validates the three values.
     *
     * @throws KekropIdempotencyException if {@code databaseName} is blank, the wait timeout is outside 1 to
     *                                    {@value #MAX_WAIT_TIMEOUT_SECONDS}, or the interval is below 1; the
     *                                    message names the key (WEB-IDEMPOTENCY-CONFIG-2)
     */
    public KekropIdempotencyConfig {
        if (databaseName != null && databaseName.isBlank()) {
            throw new KekropIdempotencyException(
                    "Configuration key 'web-idempotency.database-name' must not be "
                            + "blank, got '"
                            + databaseName
                            + "'; leave it out to use the default database.");
        }
        if (waitTimeoutSeconds < 1 || waitTimeoutSeconds > MAX_WAIT_TIMEOUT_SECONDS) {
            throw new KekropIdempotencyException(
                    "Configuration key 'web-idempotency.wait-timeout-seconds' must "
                            + "be between 1 and "
                            + MAX_WAIT_TIMEOUT_SECONDS
                            + ", got '"
                            + waitTimeoutSeconds
                            + "'.");
        }
        if (cleanupIntervalMinutes < 1) {
            throw new KekropIdempotencyException(
                    "Configuration key 'web-idempotency.cleanup-interval-minutes' "
                            + "must be at least 1, got '"
                            + cleanupIntervalMinutes
                            + "'.");
        }
    }
}
