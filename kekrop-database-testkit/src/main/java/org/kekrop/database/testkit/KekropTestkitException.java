package org.kekrop.database.testkit;

import java.io.Serial;
import org.jetbrains.annotations.NotNull;

/**
 * The testkit's own unchecked failure type: a misconfigured or unusable test database, never
 * a failure of the database itself.
 *
 * <p>Why its own type: {@code DATABASE-TESTKIT-EXCEPTION-1}.
 *
 * <p>It carries the {@code Kekrop} prefix because it sits on a consumer-facing surface — an external
 * project's test code catches it — whereas build-time internals use bare names.
 */
public class KekropTestkitException extends RuntimeException {

    @Serial private static final long serialVersionUID = 1L;

    /**
     * @param message what is misconfigured, and — where a remedy exists — what to do about it
     */
    public KekropTestkitException(@NotNull String message) {
        super(message);
    }

    /**
     * @param message what is misconfigured, and — where a remedy exists — what to do about it
     * @param cause   the underlying failure this one wraps, never discarded
     */
    public KekropTestkitException(@NotNull String message, @NotNull Throwable cause) {
        super(message, cause);
    }
}
