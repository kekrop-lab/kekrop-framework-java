package org.kekrop.model.ast.exception;

import java.io.Serial;
import org.jetbrains.annotations.NotNull;

/**
 * Exception indicating errors in the logical structure of the model.
 */
public class KekropStructureException extends RuntimeException {

    /**
     * Pinned explicitly rather than left to the compiler: {@link RuntimeException} is {@link
     * java.io.Serializable}, so an implicit UID would be derived from the class shape and would change
     * silently on any edit to it. This class is never actually serialized (it is thrown and read as a
     * message), so the value carries no compatibility history — it exists to keep the declaration stable
     * and the strict-lint build ({@code -Xlint:all}) free of the {@code [serial]} warning.
     */
    @Serial private static final long serialVersionUID = 1L;

    /**
     * Constructs a {@code KekropStructureException} with the specified detail message.
     *
     * @param message the detail message
     */
    public KekropStructureException(@NotNull String message) {
        super(message);
    }
}
