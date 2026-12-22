package org.kekrop.database;

import java.io.Serial;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Thrown when a save-time database constraint is violated ({@code
 * DATABASE-EXCEPTION-3}).
 *
 * <p>v1 trigger: {@code null} written into an {@link Attribute#notNull @Attribute(notNull = true)}
 * column at save-time (the amendment — nullability is annotation-only metadata, enforced here,
 * not at the Java-type or annotation level). Other constraint kinds (e.g. foreign-key or uniqueness
 * violations) attach to this same exception later, additively — this is the closed root for every
 * save-time constraint failure, not a single-trigger leaf.
 */
public class KekropConstraintViolationException extends KekropDatabaseException {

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
    public KekropConstraintViolationException(@NotNull String message) {
        super(message);
    }

    /**
     * Creates the exception with a detail message and an underlying cause.
     *
     * @param message the addressed failure message
     * @param cause   the underlying cause
     */
    public KekropConstraintViolationException(@NotNull String message, @Nullable Throwable cause) {
        super(message, cause);
    }
}
