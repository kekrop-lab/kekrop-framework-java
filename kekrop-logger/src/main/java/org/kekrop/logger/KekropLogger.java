package org.kekrop.logger;

import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReferenceArray;
import java.util.function.BiConsumer;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Logging facade that adapts to the logging library on the user's classpath, so the framework needs
 * no logging dependency of its own.
 * <p>
 * If SLF4J with a provider or Log4j2 is present, that library is used; otherwise the facade falls
 * back to {@link java.util.logging.Logger} (JUL), so no line is lost for lack of a provider
 * (LOGGER-FACADE-3). SLF4J without a provider counts as absent. The backend is detected by reflection
 * (LOGGER-FACADE-2).
 * <p>
 * A logging call never throws to its caller for an {@link Exception} (LOGGER-FACADE-6); an
 * {@link Error} from the backend is not caught (LOGGER-FACADE-7). Instances are obtained only through
 * {@link #getLogger(Class)}.
 */
public final class KekropLogger {

    private final BiConsumer<LogLevel, String> logDelegate;

    private KekropLogger(String name) {
        this.logDelegate = createLogDelegate(name);
    }

    /**
     * Creates a logger instance bound to the given class (LOGGER-FACADE-1). Every call resolves the
     * backend anew (LOGGER-FACADE-2); callers that log often should keep the instance in a field.
     *
     * @param clazz the class whose name becomes the underlying logger name, never {@code null}
     * @return a new {@code KekropLogger}, never {@code null}
     * @throws NullPointerException if {@code clazz} is {@code null}
     */
    public static @NotNull KekropLogger getLogger(@NotNull Class<?> clazz) {
        return new KekropLogger(clazz.getName());
    }

    /**
     * Logs a message at the given {@link LogLevel}; the message reaches the backend unchanged
     * (LOGGER-FACADE-5). The level is mapped to the backend's own scale (LOGGER-LEVEL-2, LOGGER-LEVEL-3).
     * Never throws, even for a {@code null} argument (LOGGER-FACADE-6).
     *
     * @param level the log level to use, never {@code null}
     * @param msg   the message to log, never {@code null}
     */
    public void log(@NotNull LogLevel level, @NotNull String msg) {
        logDelegate.accept(level, msg);
    }

    /**
     * Logs a method-entry event: {@code <label> invoked}, followed by the argument list when both arrays
     * are non-{@code null} (LOGGER-MESSAGE-1, LOGGER-MESSAGE-2,
     * LOGGER-MESSAGE-3). The text is logged at {@code level} unchanged (LOGGER-MESSAGE-6).
     *
     * <p>The text is assembled here, not in woven bytecode, so the generated wrapper makes one call
     * (LOGGER-MESSAGE-1). Never throws (LOGGER-FACADE-6); the text logged for unusable arguments, such as
     * mismatched array lengths or a throwing {@code toString()}, is unspecified.
     *
     * @param level     the log level to use, never {@code null}
     * @param label     the compile-time method label (e.g. {@code "Owner.foo()"}), never {@code null}
     * @param argNames  the parameter names, in declaration order, or {@code null} when argument logging is off
     * @param argValues the parameter values, in declaration order (each primitive already boxed), or
     *                  {@code null} when argument logging is off; an individual element may be
     *                  {@code null} (a {@code null} argument renders as the text {@code null})
     */
    public void logEntry(
            @NotNull LogLevel level,
            @NotNull String label,
            String @Nullable [] argNames,
            @Nullable Object @Nullable [] argValues) {
        // Message assembly sits under the same never-propagate guard as the backend call
        // (LOGGER-FACADE-6): a length mismatch or a throwing toString() must not reach the caller.
        try {
            StringBuilder message = new StringBuilder(label).append(" invoked");
            if (argNames != null && argValues != null) {
                message.append(" Args: [");
                for (int i = 0; i < argNames.length; i++) {
                    if (i > 0) {
                        message.append(", ");
                    }
                    message.append(argNames[i]).append('=').append(argValues[i]);
                }
                message.append(']');
            }
            log(level, message.toString());
        } catch (Exception ignored) {
        }
    }

    /**
     * Logs a method-exit event: the bare {@code label}, optionally followed by the elapsed-time and the
     * return-value suffix (LOGGER-MESSAGE-1, LOGGER-MESSAGE-5). The text is logged at {@code level}
     * unchanged (LOGGER-MESSAGE-6).
     *
     * <p>Never throws (LOGGER-FACADE-6); the text logged when rendering the result fails, such as a
     * throwing {@code toString()}, is unspecified.
     *
     * @param level        the log level to use, never {@code null}
     * @param label        the compile-time method label (e.g. {@code "Owner.foo()"}), never {@code null}
     * @param logDuration  whether to append the elapsed-time suffix ({@code @Loggable(duration=true)})
     * @param elapsedNanos the elapsed time in nanoseconds; ignored when {@code logDuration} is {@code false}
     * @param hasResult    whether to append the return-value suffix ({@code @Loggable(result=true)} on a non-void method)
     * @param result       the return value (already boxed for a primitive return); ignored when
     *                     {@code hasResult} is {@code false}
     */
    public void logExit(
            @NotNull LogLevel level,
            @NotNull String label,
            boolean logDuration,
            long elapsedNanos,
            boolean hasResult,
            @Nullable Object result) {
        // Same guard as logEntry (LOGGER-FACADE-6): a throwing result.toString() must not reach the
        // caller.
        try {
            StringBuilder message = new StringBuilder(label);
            if (logDuration) {
                message.append(" execution time: ").append(elapsedNanos / 1_000_000L).append("ms");
            }
            if (hasResult) {
                message.append(" Returned: ").append(result);
            }
            log(level, message.toString());
        } catch (Exception ignored) {
        }
    }

    /**
     * Logs a message at {@link LogLevel#INFO} (LOGGER-FACADE-4).
     *
     * @param msg the message to log, never {@code null}
     */
    public void info(@NotNull String msg) {
        log(LogLevel.INFO, msg);
    }

    /**
     * Logs a message at {@link LogLevel#FINE}, which SLF4J and Log4j2 receive as {@code debug}
     * (LOGGER-FACADE-4, LOGGER-LEVEL-3).
     *
     * @param msg the message to log, never {@code null}
     */
    public void debug(@NotNull String msg) {
        log(LogLevel.FINE, msg);
    }

    /**
     * Logs a message at {@link LogLevel#WARNING} (LOGGER-FACADE-4).
     *
     * @param msg the message to log, never {@code null}
     */
    public void warn(@NotNull String msg) {
        log(LogLevel.WARNING, msg);
    }

    /**
     * Logs a message at {@link LogLevel#SEVERE}, which SLF4J and Log4j2 receive as {@code error}
     * (LOGGER-FACADE-4, LOGGER-LEVEL-3).
     *
     * @param msg the message to log, never {@code null}
     */
    public void error(@NotNull String msg) {
        log(LogLevel.SEVERE, msg);
    }

    /**
     * Creates a logging delegate for the backend available at runtime, trying SLF4J (with a provider),
     * then Log4j2, then JUL (LOGGER-FACADE-2, LOGGER-FACADE-3). A detection step that throws falls
     * through to the next one; so does an SLF4J without a provider, or one that returns no logger. The
     * Log4j2 step accepts whatever logger {@code LogManager} returns.
     *
     * <p>Each returned delegate swallows any {@link Exception} the backend throws (LOGGER-FACADE-6).
     *
     * @param loggerName the logger name to use for the underlying implementation, also the source
     *                   class of a JUL record
     * @return a {@link BiConsumer} accepting a {@link LogLevel} and a message, never {@code null}
     */
    private static BiConsumer<LogLevel, String> createLogDelegate(String loggerName) {
        // 1. Try to detect SLF4J. The API alone is no backend: without a provider it hands out
        // its no-operation logger, which swallows every line (LOGGER-FACADE-2). The class is
        // recognised by name because the facade has no compile dependency on SLF4J.
        try {
            Object slf4jLogger =
                    Class.forName("org.slf4j.LoggerFactory")
                            .getMethod("getLogger", String.class)
                            .invoke(null, loggerName);

            if (slf4jLogger != null
                    && !"org.slf4j.helpers.NOPLogger".equals(slf4jLogger.getClass().getName())) {
                return new ReflectiveLevelDelegate(slf4jLogger);
            }
        } catch (Exception ignored) {
        }

        // 2. Try to detect Log4j2.
        try {
            Object log4jLogger =
                    Class.forName("org.apache.logging.log4j.LogManager")
                            .getMethod("getLogger", String.class)
                            .invoke(null, loggerName);

            return new ReflectiveLevelDelegate(log4jLogger);
        } catch (Exception ignored) {
        }

        // 3. Fall back to java.util.logging (JUL).
        final Logger julLogger = Logger.getLogger(loggerName);
        return (level, msg) -> {
            // A logging call must never propagate a failure to the caller.
            try {
                Level julLevel = mapToJulLevel(level);
                // logp goes through the JDK's own path: the level check comes first (a disabled
                // level builds no record), then the logger name and the effective, parent-inherited
                // resource bundle. The explicit source class stops the stack walk that would name
                // this facade's lambda; the null method makes SimpleFormatter print the class
                // alone (LOGGER-FACADE-3).
                julLogger.logp(julLevel, loggerName, null, msg);
            } catch (Exception ignored) {
            }
        };
    }

    /**
     * The SLF4J / Log4j2 delegate: calls the backend logger's level method by reflection, resolving that
     * method once per level and keeping it, so a log call does no reflective lookup (LOGGER-FACADE-8).
     * Package-private so the lookup count can be verified without a logging library.
     */
    static final class ReflectiveLevelDelegate implements BiConsumer<LogLevel, String> {

        private final Object backend;
        // Indexed by LogLevel ordinal. A racing first call may resolve the same method twice; the
        // result is identical, so the benign race needs no lock.
        private final AtomicReferenceArray<Method> methods =
                new AtomicReferenceArray<>(LogLevel.values().length);
        private final AtomicInteger lookups = new AtomicInteger();

        ReflectiveLevelDelegate(Object backend) {
            this.backend = backend;
        }

        @Override
        public void accept(LogLevel level, String msg) {
            // A logging call must never propagate a failure to the caller (LOGGER-FACADE-6).
            try {
                int index = level.ordinal();
                Method method = methods.get(index);
                if (method == null) {
                    method = backend.getClass().getMethod(levelToMethodName(level), String.class);
                    lookups.incrementAndGet();
                    methods.set(index, method);
                }
                method.invoke(backend, msg);
            } catch (Exception ignored) {
            }
        }

        /**
         * Returns how many reflective lookups this delegate has performed so far.
         *
         * @return the lookup count, never negative
         */
        int lookupCount() {
            return lookups.get();
        }
    }

    /**
     * Maps a {@link LogLevel} to the SLF4J / Log4j2 method name (LOGGER-LEVEL-3). Package-private so the
     * mapping can be verified without a logging library.
     *
     * @param level the level to map, never {@code null}
     * @return the backend method name, never {@code null}
     */
    static String levelToMethodName(LogLevel level) {
        return switch (level) {
            case SEVERE -> "error";
            case WARNING -> "warn";
            case FINE -> "debug";
            case FINER, FINEST -> "trace";
            default -> "info";
        };
    }

    /**
     * Maps a {@link LogLevel} to the corresponding {@link java.util.logging.Level} (LOGGER-LEVEL-2).
     * Package-private so the mapping can be verified without a logging library.
     *
     * @param level the level to map, never {@code null}
     * @return the JUL level, never {@code null}
     */
    static Level mapToJulLevel(LogLevel level) {
        return switch (level) {
            case SEVERE -> Level.SEVERE;
            case WARNING -> Level.WARNING;
            case CONFIG -> Level.CONFIG;
            case FINE -> Level.FINE;
            case FINER -> Level.FINER;
            case FINEST -> Level.FINEST;
            default -> Level.INFO;
        };
    }
}
