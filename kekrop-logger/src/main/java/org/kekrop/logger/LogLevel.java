package org.kekrop.logger;

/**
 * Framework-neutral logging levels used by {@link KekropLogger} and by the {@code level} parameter of
 * {@link Loggable}, declared from most verbose ({@code FINEST}) to most severe ({@code SEVERE}). How each
 * level reaches the backend is LOGGER-LEVEL-2 to LOGGER-LEVEL-4.
 */
public enum LogLevel {
    FINEST,
    FINER,
    FINE,
    CONFIG,
    INFO,
    WARNING,
    SEVERE
}
