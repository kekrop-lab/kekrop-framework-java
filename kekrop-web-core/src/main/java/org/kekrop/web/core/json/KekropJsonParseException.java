package org.kekrop.web.core.json;

import java.io.Serial;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.web.ErrorCode;
import org.kekrop.web.KekropBadRequestException;

/**
 * Thrown when {@link KekropJson} fails to deserialize a request body into its declared target type.
 *
 * <p>Always a {@code 400}, never a {@code 500} — a malformed or ill-shaped request body is the
 * request's own fault, exactly the reasoning {@link org.kekrop.web.core.parse.KekropValueParseException}
 * already applies to a parameter parse failure. Belongs to the request-facing hierarchy
 * ({@link org.kekrop.web.KekropWebException}, via {@link KekropBadRequestException}), never
 * {@link org.kekrop.web.core.KekropWebCoreException} ({@code WEB-CORE-EXCEPTION-4}).
 * Compare {@link KekropJsonWriteException}, the write-side sibling that is deliberately NOT
 * request-facing, because a serialization failure is the server's own fault.
 *
 * <p><b>Declares its own {@code @ErrorCode("MALFORMED_REQUEST")}</b> —
 * {@code kekrop-web-handler}'s closest-annotation-wins walk makes this declaration win over the
 * inherited {@link KekropBadRequestException}'s own {@code BAD_REQUEST}, so a body parse failure answers
 * {@code 400 MALFORMED_REQUEST}, never the generic {@code BAD_REQUEST}.
 *
 * <p><b>Two shapes, one type.</b> Every failure carries {@link #targetType()}. A refused
 * {@link org.kekrop.web.Variants @Variants} discriminator (missing, not a JSON string, or naming no permitted
 * variant) additionally carries {@link #discriminator()} and {@link #allowedTags()}, so a caller can report
 * the accepted tags without parsing the message ({@code WEB-CORE-JSON-16}); for every other failure those two
 * accessors are {@code null} and empty.
 *
 * <p>The state this class adds is fixed at construction: {@code targetType()}, {@code discriminator()} and
 * the list {@code allowedTags()} returns never change.
 */
@ErrorCode("MALFORMED_REQUEST")
public final class KekropJsonParseException extends KekropBadRequestException {

    @Serial private static final long serialVersionUID = 1L;

    private final @NotNull Class<?> targetType;
    private final @Nullable String discriminator;
    // An ArrayList, not a List: the exception is Serializable and the serial lint rejects a
    // non-serializable field type.
    private final @NotNull ArrayList<String> allowedTags;

    /**
     * Creates the exception for a request body that failed to deserialize as {@code targetType}, with
     * no underlying Jackson failure to attach (e.g. the body was the literal JSON {@code null}).
     *
     * @param targetType the type the body failed to deserialize as, never {@code null}
     * @param reason     a human-readable reason, never {@code null}
     * @throws NullPointerException if {@code targetType} is {@code null}
     */
    public KekropJsonParseException(@NotNull Class<?> targetType, @NotNull String reason) {
        super(message(targetType, reason));
        this.targetType = targetType;
        this.discriminator = null;
        this.allowedTags = new ArrayList<>();
    }

    /**
     * Creates the exception for a request body that failed to deserialize as {@code targetType},
     * wrapping the underlying Jackson failure.
     *
     * @param targetType the type the body failed to deserialize as, never {@code null}
     * @param cause      the underlying Jackson failure, never {@code null}; its message becomes the reason,
     *                   or {@code malformed JSON.} when it has none
     * @throws NullPointerException if {@code targetType} or {@code cause} is {@code null}
     */
    public KekropJsonParseException(@NotNull Class<?> targetType, @NotNull Throwable cause) {
        super(
                message(
                        targetType,
                        cause.getMessage() == null ? "malformed JSON." : cause.getMessage()),
                cause);
        this.targetType = targetType;
        this.discriminator = null;
        this.allowedTags = new ArrayList<>();
    }

    /**
     * Creates the exception for a {@link org.kekrop.web.Variants} union whose discriminator was missing, not a
     * JSON string, or named no permitted variant ({@code WEB-CORE-JSON-16}). The message names the union, the
     * discriminator property and the allowed tags; the same two are kept as typed accessors.
     *
     * @param union         the union interface the body failed to bind to, never {@code null}
     * @param discriminator the discriminator property, never {@code null}
     * @param allowedTags   the tags of the permitted variants, in permits order, never {@code null}; copied,
     *                      never retained by reference
     * @param reason        why the discriminator was refused, never {@code null}
     * @param cause         the underlying Jackson failure, or {@code null} when there is none
     * @throws NullPointerException if {@code union}, {@code discriminator} or {@code allowedTags} is
     *                              {@code null}
     */
    public KekropJsonParseException(
            @NotNull Class<?> union,
            @NotNull String discriminator,
            @NotNull List<String> allowedTags,
            @NotNull String reason,
            @Nullable Throwable cause) {
        super(
                message(
                        union,
                        reason
                                + " Discriminator property '"
                                + Objects.requireNonNull(discriminator, "discriminator")
                                + "', allowed tags: "
                                + String.join(", ", allowedTags)
                                + "."),
                cause);
        this.targetType = union;
        this.discriminator = discriminator;
        this.allowedTags = new ArrayList<>(allowedTags);
    }

    private static @NotNull String message(@NotNull Class<?> targetType, @NotNull String reason) {
        return "Request body could not be parsed as '"
                + targetType.getSimpleName()
                + "': "
                + reason;
    }

    /**
     * The type the request body failed to deserialize as: the declared target, or for a refused union
     * discriminator the union interface, however deep in the body the union stood.
     *
     * @return the target type, never {@code null}
     */
    public @NotNull Class<?> targetType() {
        return targetType;
    }

    /**
     * The discriminator property of the union whose binding failed, as {@code @Variants#by()} names it.
     *
     * @return the property name, or {@code null} when the failure is not a union discriminator refusal
     *         (the one accessor of this class that may be {@code null})
     */
    public @Nullable String discriminator() {
        return discriminator;
    }

    /**
     * The tags of the permitted variants of the union whose binding failed, in the permits order of the
     * interface. The list is every tag that would have been accepted, whatever the refused one was.
     *
     * @return an unmodifiable list, empty when the failure is not a union discriminator refusal, never {@code null}
     */
    public @NotNull List<String> allowedTags() {
        return Collections.unmodifiableList(allowedTags);
    }
}
