package org.kekrop.web.core.parse;

import java.io.Serial;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.web.ErrorCode;
import org.kekrop.web.KekropBadRequestException;

/**
 * Thrown when a raw string value taken from a path/query/header/cookie parameter cannot be parsed as
 * its declared target type ({@code WEB-CORE-PARSE-5}) —
 * a {@code KekropBadRequestException} ({@code 400}), never a {@code 500}. The route table
 * {@code kekrop-web-handler} generates already knows every parameter's own target type at build time,
 * so a raw value that does not fit it is the request's own fault, never the server's.
 *
 * <p><b>A request does not see this {@code 400} from a generated dispatcher.</b>
 * The generated HTTP dispatcher and socket connect handler validate every
 * bound member up front ({@link ValidatableGroup}) and turn this failure into an {@code INVALID_VALUE}
 * or {@code UNKNOWN_VALUE} violation of a {@code 422} — or a {@code 404} for a path value. The
 * {@code 400 MALFORMED_REQUEST} answer described below is what remains for an accessor called outside
 * that validation, and the backstop catch a validated group cannot reach.
 *
 * <p><b>Two shapes, told apart by {@link #reason()}.</b> {@link Reason#INVALID_VALUE} is the ordinary
 * "not a valid literal of the type" failure; {@link Reason#UNKNOWN_VALUE} is an enum value matching no
 * constant and additionally carries {@link #allowedValues()}, so a response can list what would have
 * been accepted (built through {@link #unknownValue}).
 *
 * <p><b>Belongs to the request-facing hierarchy</b> ({@link org.kekrop.web.KekropWebException}, via
 * {@link KekropBadRequestException}), never {@link org.kekrop.web.core.KekropWebCoreException} — that
 * base is this module's own startup/infrastructure failure base, which happens before any request
 * exists (WEB-CORE-EXCEPTION-4).
 *
 * <p><b>Carries the violated parameter's own name and the expected type structurally</b>, not only
 * baked into the message string, so a caller that wants to react programmatically (a custom error
 * handler, a test) never has to parse this exception's own message back apart.
 *
 * <p><b>Declares its own {@code @ErrorCode("MALFORMED_REQUEST")}</b> —
 * {@code kekrop-web-handler}'s closest-annotation-wins walk makes this declaration win over the
 * inherited {@link KekropBadRequestException}'s own {@code BAD_REQUEST}, so a parameter parse failure
 * answers {@code 400 MALFORMED_REQUEST}, never the generic {@code BAD_REQUEST}.
 */
@ErrorCode("MALFORMED_REQUEST")
public final class KekropValueParseException extends KekropBadRequestException {

    @Serial private static final long serialVersionUID = 1L;

    private final @NotNull String parameterName;
    private final @NotNull String expectedType;
    private final @NotNull Reason reason;
    // ArrayList, not List: the exception is Serializable and -Xlint:serial rejects an
    // interface-typed field.
    private final @NotNull ArrayList<String> allowedValues;

    /**
     * Creates the exception for a parameter whose raw value failed to parse, with no underlying cause
     * (a value that parses to a wrong reading rather than throwing while parsing, e.g. an unrecognized
     * boolean literal).
     *
     * @param parameterName the name of the parameter that failed to parse, never {@code null}
     * @param expectedType  the expected type description (e.g. {@code "int"}, {@code "LocalDate"},
     *                      an enum's own simple name), never {@code null}
     * @param rawValue      the raw value that failed to parse, never {@code null}
     */
    public KekropValueParseException(
            @NotNull String parameterName, @NotNull String expectedType, @NotNull String rawValue) {
        this(parameterName, expectedType, rawValue, null);
    }

    /**
     * Creates the exception for a parameter whose raw value failed to parse, wrapping the underlying
     * parse failure.
     *
     * @param parameterName the name of the parameter that failed to parse, never {@code null}
     * @param expectedType  the expected type description (e.g. {@code "int"}, {@code "LocalDate"},
     *                      an enum's own simple name), never {@code null}
     * @param rawValue      the raw value that failed to parse, never {@code null}
     * @param cause         the underlying parse failure (e.g. {@link NumberFormatException}), or
     *                      {@code null} when there is none to attach
     */
    public KekropValueParseException(
            @NotNull String parameterName,
            @NotNull String expectedType,
            @NotNull String rawValue,
            @Nullable Throwable cause) {
        this(parameterName, expectedType, rawValue, cause, Reason.INVALID_VALUE, List.of());
    }

    private KekropValueParseException(
            @NotNull String parameterName,
            @NotNull String expectedType,
            @NotNull String rawValue,
            @Nullable Throwable cause,
            @NotNull Reason reason,
            @NotNull List<String> allowedValues) {
        super(message(parameterName, expectedType, rawValue), cause);
        this.parameterName = parameterName;
        this.expectedType = expectedType;
        this.reason = reason;
        this.allowedValues = new ArrayList<>(allowedValues);
    }

    /**
     * Creates the exception for an enum parameter whose raw value names no constant of the enum —
     * {@link Reason#UNKNOWN_VALUE}, carrying the enum's constant names so a response can list them.
     *
     * @param parameterName the name of the parameter that failed to parse, never {@code null}
     * @param expectedType  the enum's own simple name, never {@code null}
     * @param rawValue      the raw value that matched no constant, never {@code null}
     * @param allowedValues the enum's constant names in declaration order, never {@code null}; copied
     * @param cause         the underlying failure (e.g. {@link IllegalArgumentException}), or {@code null}
     * @return the new exception, never {@code null}; its {@link #reason()} is {@link Reason#UNKNOWN_VALUE}
     *         and its {@link #allowedValues()} an immutable snapshot of {@code allowedValues}
     */
    public static @NotNull KekropValueParseException unknownValue(
            @NotNull String parameterName,
            @NotNull String expectedType,
            @NotNull String rawValue,
            @NotNull List<String> allowedValues,
            @Nullable Throwable cause) {
        return new KekropValueParseException(
                parameterName, expectedType, rawValue, cause, Reason.UNKNOWN_VALUE, allowedValues);
    }

    /**
     * Why a raw value could not be parsed — which violation code a response reports for it.
     */
    public enum Reason {

        /** The value is not a valid literal of the declared type (numeric, boolean, date, ...). */
        INVALID_VALUE,

        /** The value names no constant of the declared enum; {@link #allowedValues()} lists them. */
        UNKNOWN_VALUE
    }

    /**
     * Why the value failed to parse.
     *
     * @return the reason, never {@code null}
     */
    public @NotNull Reason reason() {
        return reason;
    }

    /**
     * The values that would have been accepted — an enum's constant names in declaration order for
     * {@link Reason#UNKNOWN_VALUE}, empty for {@link Reason#INVALID_VALUE}.
     *
     * @return an immutable list, never {@code null}
     */
    public @NotNull List<String> allowedValues() {
        return Collections.unmodifiableList(allowedValues);
    }

    private static @NotNull String message(
            @NotNull String parameterName, @NotNull String expectedType, @NotNull String rawValue) {
        return "Parameter '"
                + parameterName
                + "' must be a valid "
                + expectedType
                + ", got '"
                + rawValue
                + "'.";
    }

    /**
     * The name of the parameter that failed to parse.
     *
     * @return the parameter name, never {@code null}
     */
    public @NotNull String parameterName() {
        return parameterName;
    }

    /**
     * The expected type description the parameter failed to parse as (e.g. {@code "int"}).
     *
     * @return the expected type description, never {@code null}
     */
    public @NotNull String expectedType() {
        return expectedType;
    }
}
