package org.kekrop.database;

import java.io.Serial;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The base unchecked exception for every framework database error ({@code
 * DATABASE-EXCEPTION-1}).
 *
 * <p>Checked exceptions are deliberately rejected across this surface — the {@code SQLException}
 * lesson: one checked member inside an otherwise unchecked API forces try/catch ceremony
 * everywhere, defeating the point of an otherwise fluent contract. This is also the exception thrown
 * by the {@link KekropEntity} default methods when a user's entity class was not processed by the
 * kekrop build: the message names the concrete class so the failure is immediately addressed.
 */
public class KekropDatabaseException extends RuntimeException {

    /**
     * Pinned explicitly rather than left to the compiler: {@link RuntimeException} is {@link
     * java.io.Serializable}, so an implicit UID would be derived from the class shape and would
     * change silently on any edit to it. This class is never actually serialized (it is thrown and
     * read as a message), so the value carries no compatibility history — it exists to keep the
     * declaration stable and the strict-lint build ({@code -Xlint:all}) free of the {@code [serial]}
     * warning.
     */
    @Serial private static final long serialVersionUID = 1L;

    /**
     * Creates the exception with a detail message.
     *
     * @param message the addressed failure message
     */
    public KekropDatabaseException(@NotNull String message) {
        super(message);
    }

    /**
     * Creates the exception with a detail message and an underlying cause.
     *
     * @param message the addressed failure message
     * @param cause   the underlying cause
     */
    public KekropDatabaseException(@NotNull String message, @Nullable Throwable cause) {
        super(message, cause);
    }
}
