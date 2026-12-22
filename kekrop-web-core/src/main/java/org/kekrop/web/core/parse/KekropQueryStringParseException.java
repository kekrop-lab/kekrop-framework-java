package org.kekrop.web.core.parse;

import java.io.Serial;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.web.ErrorCode;
import org.kekrop.web.KekropBadRequestException;

/**
 * Thrown while building a request when the raw query string is not validly percent-encoded (for example
 * {@code ?name=%ZZ}) — the client's fault, answered as {@code 400} with code {@code MALFORMED_REQUEST}
 * (WEB-CORE-DISPATCH-13).
 *
 * <p>The message is fixed and echoes no client bytes: neither the raw query string nor any token of it
 * reaches the response detail or the server log, since a query string may carry tokens or ids alongside the
 * offending part. Declares {@code @ErrorCode("MALFORMED_REQUEST")} like the other parse faults
 * (WEB-CORE-EXCEPTION-4); it is not a {@link KekropValueParseException} because no single named parameter
 * is at fault.
 */
@ErrorCode("MALFORMED_REQUEST")
public final class KekropQueryStringParseException extends KekropBadRequestException {

    /** The fixed detail answered to the client. */
    public static final @NotNull String DETAIL = "The query string is not validly percent-encoded.";

    @Serial private static final long serialVersionUID = 1L;

    /**
     * Creates the exception with the fixed {@link #DETAIL} as its message.
     *
     * <p>Why a cause is accepted though the message never uses it: the decoding failure stays reachable
     * through {@link #getCause()} for a debugger or a stack trace, while the client-visible text stays
     * constant.
     *
     * @param cause the underlying decoding failure, kept as {@link #getCause()} only and never copied
     *              into the message; may be {@code null}
     */
    public KekropQueryStringParseException(@Nullable Throwable cause) {
        super(DETAIL, cause);
    }
}
