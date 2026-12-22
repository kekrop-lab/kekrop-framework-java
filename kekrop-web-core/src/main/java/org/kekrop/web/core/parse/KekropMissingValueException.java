package org.kekrop.web.core.parse;

import java.io.Serial;
import org.jetbrains.annotations.NotNull;
import org.kekrop.web.KekropBadRequestException;

/**
 * Thrown by a generated group accessor when a mandatory (non-{@code @Nullable}, undefaulted) value is
 * absent from the request — the accessor's own contract can only
 * answer a value or throw, since it may not hand a {@code null} through a declared not-null return.
 *
 * <p><b>It is thrown by the accessor, but a request never sees it from there.</b> The generated
 * dispatcher validates every bound query/header/cookie member up front ({@code ValidatableGroup}) and
 * reports this failure as a {@code REQUIRED} violation of a {@code 422 INVALID_PARAMETER}; the exception
 * itself only surfaces where an accessor is called outside that validation — the generated socket
 * connect handler validates the same way, and the dispatcher's automatic-{@code 400}
 * catch that would map it stays only as a backstop a validated group cannot reach.
 *
 * <p>Deliberately declares no {@code @ErrorCode} of its own: it stays a plain {@link
 * KekropBadRequestException} to every catch clause and error-code resolution (it resolves to the
 * {@code KekropBadRequestException} code).
 */
public final class KekropMissingValueException extends KekropBadRequestException {

    @Serial private static final long serialVersionUID = 1L;

    private final @NotNull String parameterName;

    /**
     * Creates the exception for a mandatory value the request did not supply.
     *
     * @param parameterName the parameter's name — the key it is read under, never {@code null}
     * @param source        a human word for where it is read from ({@code "query"}, {@code "header"},
     *                      {@code "cookie"}), used only in the message, never {@code null}
     */
    public KekropMissingValueException(@NotNull String parameterName, @NotNull String source) {
        super("Missing required " + source + " parameter '" + parameterName + "'");
        this.parameterName = parameterName;
    }

    /**
     * The name of the parameter that was absent.
     *
     * @return the parameter name, never {@code null}
     */
    public @NotNull String parameterName() {
        return parameterName;
    }
}
