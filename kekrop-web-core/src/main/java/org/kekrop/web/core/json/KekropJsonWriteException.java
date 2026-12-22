package org.kekrop.web.core.json;

import java.io.Serial;
import org.jetbrains.annotations.NotNull;

/**
 * Thrown when {@link KekropJson} fails to serialize a value to JSON.
 *
 * <p>Always the <b>server's own</b> fault — the value itself (produced by generated code or the
 * application's own handler) is not JSON-representable — never the client's, and therefore
 * deliberately <b>not</b> part of the request-facing, {@code @StatusCode}-mapped hierarchy
 * ({@link org.kekrop.web.KekropWebException}, {@code WEB-CORE-EXCEPTION-5}'s distinction,
 * applied here): an exception with no {@code @StatusCode} anywhere in its hierarchy already maps to
 * {@code 500}, which is exactly the outcome a write failure deserves.
 * Compare {@link KekropJsonParseException}, the read-side sibling that IS request-facing, because a
 * malformed request body is the request's own fault.
 */
public final class KekropJsonWriteException extends RuntimeException {

    @Serial private static final long serialVersionUID = 1L;

    /**
     * Creates the exception for a value of {@code valueType} that failed to serialize.
     *
     * @param valueType the runtime class of the value that failed to serialize, never {@code null}
     * @param cause     the underlying Jackson failure, never {@code null}
     */
    public KekropJsonWriteException(@NotNull Class<?> valueType, @NotNull Throwable cause) {
        super("Failed to serialize a value of type '" + valueType.getName() + "' to JSON.", cause);
    }

    /**
     * Creates the exception for a value of {@code valueType} that cannot be serialized because of a defect
     * in its own type, with no underlying Jackson failure.
     *
     * @param valueType the class of the value that cannot be serialized, never {@code null}
     * @param reason    what is wrong with the type, never {@code null}
     */
    public KekropJsonWriteException(@NotNull Class<?> valueType, @NotNull String reason) {
        super(
                "Failed to serialize a value of type '"
                        + valueType.getName()
                        + "' to JSON: "
                        + reason);
    }
}
