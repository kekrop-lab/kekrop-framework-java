package org.kekrop.paging;

import java.io.Serial;
import org.jetbrains.annotations.NotNull;

/**
 * The unchecked exception this module throws when a paging argument or a {@link KekropPage} holds an
 * out-of-range value (PAGING-EXCEPTION-1, PAGING-EXCEPTION-2). It carries a message and no cause, and
 * extends neither feature's own exception.
 */
public class KekropPagingException extends RuntimeException {

    /**
     * Pinned explicitly rather than left to the compiler: {@link RuntimeException} is {@link
     * java.io.Serializable}, so an implicit UID would change silently on any edit to this class. It is
     * never actually serialized; the value only keeps the strict-lint build ({@code -Xlint:all}) free of
     * the {@code [serial]} warning.
     */
    @Serial private static final long serialVersionUID = 1L;

    /**
     * Creates the exception with a detail message.
     *
     * @param message the addressed failure message
     */
    public KekropPagingException(@NotNull String message) {
        super(message);
    }
}
