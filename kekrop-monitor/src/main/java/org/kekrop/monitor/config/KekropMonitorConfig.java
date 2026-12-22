package org.kekrop.monitor.config;

import org.jetbrains.annotations.NotNull;
import org.kekrop.monitor.KekropMonitorException;

/**
 * {@code kekrop-monitor}'s own configuration carrier (MONITOR-CONFIG-1): the three settings the service
 * port needs to start.
 *
 * <p>A record whose canonical constructor only <b>validates</b>; it never fills in a default for an omitted
 * value, that is {@link KekropMonitorConfigLoader}'s job (MONITOR-CONFIG-9).
 *
 * <p>The canonical constructor throws {@link KekropMonitorException} if {@code port} is outside
 * {@code 0..65535} or {@code checkTimeoutSeconds} is not strictly positive (MONITOR-CONFIG-2,
 * MONITOR-CONFIG-3).
 *
 * @param enabled                whether the service port is opened at all. Defaults to
 *                                {@value #DEFAULT_ENABLED}.
 * @param port                   the TCP port the service listens on. {@code 0} is accepted and means
 *                                "let the OS pick a free ephemeral port" — used by tests and parallel
 *                                e2e forks; any other value must be in the valid TCP port range
 *                                {@code 1..65535}. Defaults to {@value #DEFAULT_PORT}.
 * @param checkTimeoutSeconds    how long, in seconds, a single module's {@code ready()} call is given
 *                                before the readiness probe reports it DOWN; must be strictly positive.
 *                                Defaults to {@value #DEFAULT_CHECK_TIMEOUT_SECONDS}.
 */
public record KekropMonitorConfig(boolean enabled, int port, int checkTimeoutSeconds) {

    /** Whether {@link #enabled()} defaults to when not overridden. */
    public static final boolean DEFAULT_ENABLED = true;

    /** The TCP port {@link #port()} defaults to when not overridden. */
    public static final int DEFAULT_PORT = 8081;

    /** The per-module check timeout {@link #checkTimeoutSeconds()} defaults to when not overridden. */
    public static final int DEFAULT_CHECK_TIMEOUT_SECONDS = 2;

    /**
     * Validates the three settings; no value is defaulted or adjusted.
     *
     * @throws KekropMonitorException if {@code port} is outside {@code 0..65535}, or
     *                                {@code checkTimeoutSeconds} is not strictly positive
     */
    public KekropMonitorConfig {
        if (port < 0 || port > 65535) {
            throw new KekropMonitorException(
                    "KekropMonitorConfig.port must be 0 (any free port) or in range 1..65535, got "
                            + port
                            + ".");
        }
        if (checkTimeoutSeconds <= 0) {
            throw new KekropMonitorException(
                    "KekropMonitorConfig.checkTimeoutSeconds must be strictly positive, got "
                            + checkTimeoutSeconds
                            + ".");
        }
    }

    /**
     * Builds a configuration from the three defaults, for a caller that does not go through
     * {@link KekropMonitorConfigLoader}.
     *
     * @return a new instance of {@link #DEFAULT_ENABLED}/{@link #DEFAULT_PORT}/{@link
     * #DEFAULT_CHECK_TIMEOUT_SECONDS}, never {@code null}
     */
    public static @NotNull KekropMonitorConfig defaults() {
        return new KekropMonitorConfig(
                DEFAULT_ENABLED, DEFAULT_PORT, DEFAULT_CHECK_TIMEOUT_SECONDS);
    }
}
