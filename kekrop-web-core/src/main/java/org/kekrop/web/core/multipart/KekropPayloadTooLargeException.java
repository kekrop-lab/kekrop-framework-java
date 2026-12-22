package org.kekrop.web.core.multipart;

import java.io.Serial;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.web.ErrorCode;
import org.kekrop.web.KekropWebException;
import org.kekrop.web.StatusCode;

/**
 * Thrown when a request body exceeds a configured size limit: by {@link MultipartParser} when an
 * upload exceeds one of {@link org.kekrop.web.core.config.KekropWebConfig}'s two hard size limits — per
 * file ({@code maxUploadSizePerFileBytes}) or for the whole request ({@code maxUploadSizePerRequestBytes})
 * — and by the Jetty adapter when a non-multipart body exceeds {@code maxBodySizeBytes} or its route's
 * own cap.
 *
 * <p><b>{@code 413 Payload Too Large}, deliberately not {@code 400}.</b> A request that is too big is
 * not the same failure as one that is malformed ({@link KekropMultipartParseException}) or wrongly typed
 * ({@link KekropUnsupportedMediaTypeException}) — RFC 9110 §15.5.14 names {@code 413} for exactly this
 * condition. There is no ready-made exception for it in {@code kekrop-web}; this class declares {@link StatusCode @StatusCode} directly on {@link KekropWebException}
 * itself, the same extension point {@link KekropUnsupportedMediaTypeException} uses for {@code 415}.
 *
 * <p><b>Fails while the oversized content is still streaming in, never after it has already been fully
 * buffered.</b> The hard limit exists precisely so a client cannot force this parser to hold more than
 * the configured amount in memory at once (twenty concurrent ten-megabyte uploads are two hundred
 * megabytes of peak heap). {@link MultipartParser} checks the running
 * per-request total after every chunk it reads, and — separately — the bytes accumulated for the file
 * part currently being decoded against the per-file limit after every chunk too, the instant its own
 * terminating boundary is known to be either present (an exact check) or still missing (a safe lower
 * bound, since content already read can only grow, never shrink, before that boundary finally appears).
 * A single oversized file is therefore rejected within roughly one read chunk of crossing the per-file
 * limit — never once the request has grown all the way to the (typically much larger) per-request limit.
 *
 * <p><b>Declares {@code @ErrorCode("CONTENT_TOO_LARGE")}</b> — this class has no
 * {@code @StatusCode}-carrying superclass to inherit a code from (it extends {@link KekropWebException}
 * directly), so this is the sole declaration a build-time handler ever resolves for it.
 */
@StatusCode(413)
@ErrorCode("CONTENT_TOO_LARGE")
public final class KekropPayloadTooLargeException extends KekropWebException {

    @Serial private static final long serialVersionUID = 1L;

    /**
     * Creates the exception with a detail message.
     *
     * @param message the addressed failure message
     */
    public KekropPayloadTooLargeException(@NotNull String message) {
        super(message);
    }

    /**
     * Creates the exception with a detail message and an underlying cause.
     *
     * @param message the addressed failure message
     * @param cause   the underlying cause
     */
    public KekropPayloadTooLargeException(@NotNull String message, @Nullable Throwable cause) {
        super(message, cause);
    }
}
