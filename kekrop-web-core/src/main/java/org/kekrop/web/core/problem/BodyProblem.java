package org.kekrop.web.core.problem;

import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.web.KekropViolation;

/**
 * The one home of the request-body validation contract: the problem code {@value #CODE_INVALID_BODY}
 * and the {@code 422} factory for a body with violations of any body violation code (required, unknown
 * value, invalid value, unknown member). Mirrors {@link ParameterProblem} for the body; the violation
 * codes are the {@code ParameterProblem.VIOLATION_CODE_*} constants, never spelled twice.
 * {@code kekrop-web-handler}'s generated code calls this class, usually with the violations of a
 * {@link BodyViolationCollector}.
 *
 * <p>Not instantiable — every member is static.
 */
public final class BodyProblem {

    /** The fixed {@link ProblemDetails#code()} of a request body with a violation. */
    public static final @NotNull String CODE_INVALID_BODY = "INVALID_BODY";

    /**
     * The fixed {@link ProblemDetails#detail()} of the {@code 422} this class builds — the per-member
     * information lives in {@link ProblemDetails#errors()}, never in the detail text.
     */
    public static final @NotNull String DETAIL = "The request body failed validation.";

    private BodyProblem() {}

    /**
     * Builds the {@code 422 Unprocessable Entity} {@code INVALID_BODY} problem reporting every given
     * violation at once.
     *
     * @param violations the violations of the body, in the order they should be reported, never
     *                   {@code null} and never empty — a problem with no violation has nothing to report
     * @return the new problem, never {@code null}
     * @throws NullPointerException     if {@code violations} is {@code null}
     * @throws IllegalArgumentException if {@code violations} is empty
     */
    public static @NotNull ProblemDetails invalidBody(@NotNull List<KekropViolation> violations) {
        Objects.requireNonNull(violations, "violations");
        if (violations.isEmpty()) {
            throw new IllegalArgumentException(
                    "BodyProblem.invalidBody requires at least one violation; an empty list means the "
                            + "body is valid and no problem must be built.");
        }
        return ProblemDetails.of(
                422, ProblemDetails.titleFor(422), DETAIL, CODE_INVALID_BODY, violations);
    }
}
