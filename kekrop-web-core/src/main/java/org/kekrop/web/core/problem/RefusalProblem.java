package org.kekrop.web.core.problem;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.web.KekropRefusal;
import org.kekrop.web.core.json.KekropJson;

/**
 * Builds the JSON body of a returned refusal ({@code WEB-CORE-REFUSAL-1}): {@code status}, {@code title},
 * {@code detail}, {@code code}, then one member per record component, with no {@code errors}. The
 * generated dispatcher reaches it through {@code KekropWebResponse.writeRefusal}, which is the usual
 * caller; the status and the code are resolved at build time and handed in, never read from the refusal.
 *
 * <p>Not instantiable — every member is static; stateless and thread-safe.
 */
public final class RefusalProblem {

    private RefusalProblem() {}

    /**
     * Builds the refusal body. Every argument is checked before any byte is produced, so a refusal that is
     * refused here leaves no partial result for the caller to undo.
     *
     * @param refusal the refusal value, never {@code null}; its record components become the members after
     *                {@code code}
     * @param status  its status, resolved at build time, {@code 400..499}
     * @param code    its problem code, resolved at build time, never blank
     * @return the finished JSON bytes, a new array on every call, never {@code null}
     * @throws NullPointerException     if {@code refusal} or {@code code} is {@code null}
     * @throws IllegalArgumentException if {@code status} is outside {@code 400..499} or {@code code} is blank
     * @throws IllegalStateException    if {@code refusal.detail()} is {@code null} or blank
     * @throws org.kekrop.web.core.json.KekropJsonWriteException if the refusal cannot be serialized
     */
    @SuppressWarnings("ConstantValue") // a consumer may break the @NotNull contract of detail();
    // WEB-CORE-REFUSAL-3 requires the throw
    public static byte @NotNull [] body(
            @NotNull KekropRefusal refusal, int status, @NotNull String code) {
        Objects.requireNonNull(refusal, "refusal must not be null");
        Objects.requireNonNull(code, "code must not be null");
        if (status < 400 || status > 499) {
            throw new IllegalArgumentException(
                    "A refusal status must be within 400..499 (WEB-CORE-REFUSAL-2), got "
                            + status
                            + ".");
        }
        if (code.isBlank()) {
            throw new IllegalArgumentException(
                    "A refusal code must not be blank (WEB-CORE-REFUSAL-2).");
        }
        String detail = refusal.detail();
        if (detail == null || detail.isBlank()) {
            throw new IllegalStateException(
                    "detail() of refusal "
                            + refusal.getClass().getName()
                            + " returned null or blank; a refusal must state its detail (WEB-CORE-REFUSAL-3).");
        }
        // One serialization pass: the refusal is unwrapped after the four standard members, so
        // every
        // component is written by the module's mapping exactly as a DTO member is (a BigDecimal
        // keeps its
        // scale, a long its precision, a null is omitted, WEB-CORE-JSON-1). A parse-and-rewrite of
        // the
        // component bytes would turn numbers into doubles.
        return KekropJson.writeValueAsBytes(
                new Body(status, ProblemDetails.titleFor(status), detail, code, refusal));
    }

    @JsonPropertyOrder({"status", "title", "detail", "code"})
    private record Body(
            int status,
            @NotNull String title,
            @NotNull String detail,
            @NotNull String code,
            @JsonUnwrapped @NotNull KekropRefusal components) {}
}
