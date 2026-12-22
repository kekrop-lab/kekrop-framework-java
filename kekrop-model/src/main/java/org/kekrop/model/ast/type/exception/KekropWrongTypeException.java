package org.kekrop.model.ast.type.exception;

import java.io.Serial;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Thrown when an operation is performed on a type with an incorrect or unexpected value.
 */
public class KekropWrongTypeException extends RuntimeException {

    /**
     * Pinned explicitly rather than left to the compiler: {@link RuntimeException} is {@link
     * java.io.Serializable}, so an implicit UID would be derived from the class shape and would change
     * silently on any edit to it. This class is never actually serialized (it is thrown and read as a
     * message), so the value carries no compatibility history — it exists to keep the declaration stable
     * and the strict-lint build ({@code -Xlint:all}) free of the {@code [serial]} warning.
     */
    @Serial private static final long serialVersionUID = 1L;

    /**
     * Constructs a {@code KekropWrongTypeException} with the specified detail message.
     *
     * @param message the detail message
     */
    public KekropWrongTypeException(@NotNull String message) {
        super(message);
    }

    /**
     * Constructs a {@code KekropWrongTypeException} with the specified detail message and cause.
     *
     * @param message the detail message
     * @param cause   the cause of the exception, or {@code null} if none
     */
    public KekropWrongTypeException(@NotNull String message, @Nullable Throwable cause) {
        super(message, cause);
    }
}
