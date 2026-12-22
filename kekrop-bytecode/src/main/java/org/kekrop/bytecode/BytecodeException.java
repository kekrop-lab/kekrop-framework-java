package org.kekrop.bytecode;

import java.io.Serial;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Unchecked exception for any failure during bytecode read, write, or annotation probing in the
 * {@code kekrop-bytecode} translator.
 * <p>
 * Per the module contract this is the <em>only</em> failure type the public facade
 * ({@link BytecodeMapper}, {@link AnnotationProbe}, {@link DeclaredMethodProbe}) throws: a malformed or
 * unsupported class file on read, a class that cannot be probed, or a model that cannot be emitted to
 * valid bytecode on write.
 * When it wraps a lower-level class-file error, the original is carried as the {@link #getCause() cause}.
 */
public class BytecodeException extends RuntimeException {

    /**
     * Pinned explicitly rather than left to the compiler: {@link RuntimeException} is {@link
     * java.io.Serializable}, so an implicit UID would be derived from the class shape and would change
     * silently on any edit to it. This class is never actually serialized (it is thrown and read as a
     * message), so the value carries no compatibility history — it exists to keep the declaration stable
     * and the strict-lint build ({@code -Xlint:all}) free of the {@code [serial]} warning.
     */
    @Serial private static final long serialVersionUID = 1L;

    /**
     * Creates a new exception with a detailed, contract-oriented message.
     *
     * @param message what went wrong, stated so the caller can see which rule was violated
     */
    public BytecodeException(@NotNull String message) {
        super(message);
    }

    /**
     * Creates a new exception wrapping an underlying cause (typically a Class-File API error).
     *
     * @param message what went wrong
     * @param cause   the underlying failure, or {@code null} if none
     */
    public BytecodeException(@NotNull String message, @Nullable Throwable cause) {
        super(message, cause);
    }
}
