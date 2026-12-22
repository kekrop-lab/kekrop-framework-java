package org.kekrop.web.core.multipart;

import java.io.Serial;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.web.ErrorCode;
import org.kekrop.web.KekropBadRequestException;

/**
 * Thrown by {@link MultipartParser} when a request declares {@code multipart/form-data} (with a usable
 * boundary) but the body itself does not honour that framing — a part with no header/body separator or
 * no {@code Content-Disposition} {@code name} parameter, a body that ends before its framing completes,
 * or a read failure while consuming the body stream.
 *
 * <p><b>Always a {@code 400}, never a {@code 415} or a {@code 500}</b> — the same reasoning
 * {@link org.kekrop.web.core.json.KekropJsonParseException} already applies to a malformed JSON body
 * ({@code WEB-CORE-EXCEPTION-4}): a body that does not honour the framing it claims is
 * the request's own fault, not a content-type mismatch ({@link KekropUnsupportedMediaTypeException})
 * and not the server's own fault. Belongs to the request-facing hierarchy
 * ({@link org.kekrop.web.KekropWebException}, via {@link KekropBadRequestException}), reusing the
 * ready-made {@code 400} rather than declaring a new {@code @StatusCode} — unlike the 413/415 cases,
 * this failure genuinely is "the request is malformed", the exact case {@link KekropBadRequestException}
 * already exists for.
 *
 * <p><b>Declares its own {@code @ErrorCode("MALFORMED_REQUEST")}</b> —
 * {@code kekrop-web-handler}'s closest-annotation-wins walk makes this declaration win over the
 * inherited {@link KekropBadRequestException}'s own {@code BAD_REQUEST}, so a multipart framing failure
 * answers {@code 400 MALFORMED_REQUEST}, never the generic {@code BAD_REQUEST}.
 */
@ErrorCode("MALFORMED_REQUEST")
public final class KekropMultipartParseException extends KekropBadRequestException {

    @Serial private static final long serialVersionUID = 1L;

    /**
     * Creates the exception with a detail message.
     *
     * @param message the addressed failure message
     */
    public KekropMultipartParseException(@NotNull String message) {
        super(message);
    }

    /**
     * Creates the exception with a detail message and an underlying cause.
     *
     * @param message the addressed failure message
     * @param cause   the underlying cause
     */
    public KekropMultipartParseException(@NotNull String message, @Nullable Throwable cause) {
        super(message, cause);
    }
}
