package org.kekrop.web.core.multipart;

import java.io.Serial;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.web.ErrorCode;
import org.kekrop.web.KekropWebException;
import org.kekrop.web.StatusCode;

/**
 * Thrown by {@link MultipartParser} when a request's {@code Content-Type} does not name {@code
 * multipart/form-data} at all, or names it with no {@code boundary} parameter (a content-type
 * mismatch is a 415, {@code WEB-CORE-MULTIPART-1}).
 *
 * <p><b>Always a {@code 415}, deliberately never a {@code 400}</b> — a wrong content type and a
 * malformed body are different failures with different meanings: the
 * client declared a media type this parser was never asked to accept, which is not the same claim as
 * "the multipart body itself is broken" (see {@link KekropMultipartParseException} for that one).
 * There is no ready-made {@code 415} exception in {@code kekrop-web} — this class declares
 * {@link StatusCode @StatusCode} directly on {@link KekropWebException} itself, exactly the extension
 * point that annotation exists for (a consumer's own exception class carries it the same way); {@code kekrop-web-core} already depends on {@code
 * kekrop-web} (WEB-CORE-STRUCTURE-1), so this needs no new class in that module.
 *
 * <p><b>Declares {@code @ErrorCode("UNSUPPORTED_MEDIA_TYPE")}</b> — this class
 * has no {@code @StatusCode}-carrying superclass to inherit a code from (it extends
 * {@link KekropWebException} directly), so this is the sole declaration a build-time handler ever
 * resolves for it.
 */
@StatusCode(415)
@ErrorCode("UNSUPPORTED_MEDIA_TYPE")
public final class KekropUnsupportedMediaTypeException extends KekropWebException {

    @Serial private static final long serialVersionUID = 1L;

    /**
     * Creates the exception with a detail message.
     *
     * @param message the addressed failure message
     */
    public KekropUnsupportedMediaTypeException(@NotNull String message) {
        super(message);
    }

    /**
     * Creates the exception with a detail message and an underlying cause.
     *
     * @param message the addressed failure message
     * @param cause   the underlying cause
     */
    public KekropUnsupportedMediaTypeException(@NotNull String message, @Nullable Throwable cause) {
        super(message, cause);
    }
}
