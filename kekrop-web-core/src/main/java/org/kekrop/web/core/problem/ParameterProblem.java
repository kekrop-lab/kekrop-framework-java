package org.kekrop.web.core.problem;

import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.web.KekropBadRequestException;
import org.kekrop.web.KekropViolation;
import org.kekrop.web.ParameterSource;
import org.kekrop.web.core.parse.KekropMissingValueException;
import org.kekrop.web.core.parse.KekropValueParseException;

/**
 * The one home of the bound-value validation contract's codes and its {@code 422} problem factory:
 * the problem code {@value #CODE_INVALID_PARAMETER}, the
 * violation codes a query/header/cookie value can be reported under, and the factory that turns a list
 * of violations into the response body. {@code kekrop-web-handler}'s generated dispatchers call this
 * class; nothing else in the framework spells these strings.
 *
 * <p>The violation codes are also the codes of a request-body violation, which {@link BodyViolationCollector}
 * records under {@link BodyProblem}'s own problem code: {@link #VIOLATION_CODE_REQUIRED},
 * {@link #VIOLATION_CODE_UNKNOWN_VALUE}, {@link #VIOLATION_CODE_INVALID_VALUE} and
 * {@link #VIOLATION_CODE_UNKNOWN_MEMBER}. The last is reported for a body member only, never for a parameter.
 *
 * <p>{@link #VIOLATION_CODE_OUT_OF_RANGE} is the same value {@link PageQueryValidator} already reports —
 * re-exposed here so the violation codes have one home, not defined a second time.
 *
 * <p>Not instantiable — every member is static.
 */
public final class ParameterProblem {

    /**
     * The fixed {@link ProblemDetails#code()} of every bound query/header/cookie value problem —
     * missing, unconvertible, unknown enum constant or out of range.
     */
    public static final @NotNull String CODE_INVALID_PARAMETER = "INVALID_PARAMETER";

    /** The violation code of a mandatory value that is absent from the request (a body member included). */
    public static final @NotNull String VIOLATION_CODE_REQUIRED = "REQUIRED";

    /**
     * The violation code of a value that cannot be converted to its declared type; for a request-body member,
     * one whose JSON value has the wrong type.
     */
    public static final @NotNull String VIOLATION_CODE_INVALID_VALUE = "INVALID_VALUE";

    /**
     * The violation code of a value that names no constant of its declared enum; for a request-body member, also
     * a {@code @Variants} discriminator tag that names no variant.
     */
    public static final @NotNull String VIOLATION_CODE_UNKNOWN_VALUE = "UNKNOWN_VALUE";

    /** The violation code of a value outside its declared range; see {@link PageQueryValidator}. */
    public static final @NotNull String VIOLATION_CODE_OUT_OF_RANGE =
            PageQueryValidator.VIOLATION_CODE_OUT_OF_RANGE;

    /**
     * The violation code of a request-body member that a {@code @StrictBody} type does not declare. It is
     * reported for a body only; no query, header or cookie value is ever reported under it.
     */
    public static final @NotNull String VIOLATION_CODE_UNKNOWN_MEMBER = "UNKNOWN_MEMBER";

    /**
     * The fixed {@link ProblemDetails#detail()} of the {@code 422} this class builds — the per-value
     * information lives in {@link ProblemDetails#errors()}, never in the detail text.
     */
    public static final @NotNull String DETAIL =
            "One or more request parameters are missing or invalid.";

    private ParameterProblem() {}

    /**
     * Builds the {@code 422 Unprocessable Entity} {@code INVALID_PARAMETER} problem reporting every
     * given violation at once.
     *
     * @param violations the violations of the request, in the order they should be reported, never
     *                   {@code null} and never empty — a problem with no violation has nothing to report
     * @return the new problem, never {@code null}
     * @throws NullPointerException     if {@code violations} is {@code null}
     * @throws IllegalArgumentException if {@code violations} is empty
     */
    public static @NotNull ProblemDetails invalidParameter(
            @NotNull List<KekropViolation> violations) {
        Objects.requireNonNull(violations, "violations");
        if (violations.isEmpty()) {
            throw new IllegalArgumentException(
                    "ParameterProblem.invalidParameter requires at least one violation; an empty list means the "
                            + "request is valid and no problem must be built.");
        }
        return ProblemDetails.of(
                422, "Unprocessable Entity", DETAIL, CODE_INVALID_PARAMETER, violations);
    }

    /**
     * The violation for a mandatory value absent from the request.
     *
     * @param field the parameter's name, never {@code null}
     * @param in    the request source it is read from, never {@code null}
     * @return the {@value #VIOLATION_CODE_REQUIRED} violation, never {@code null}
     * @throws NullPointerException if {@code field} or {@code in} is {@code null}
     */
    public static @NotNull KekropViolation required(
            @NotNull String field, @NotNull ParameterSource in) {
        Objects.requireNonNull(field, "field");
        Objects.requireNonNull(in, "in");
        return KekropViolation.of(VIOLATION_CODE_REQUIRED, field, in);
    }

    /**
     * The violation for a value out of its declared range.
     *
     * @param field the parameter's name, never {@code null}
     * @param in    the request source it is read from, never {@code null}
     * @return the {@value #VIOLATION_CODE_OUT_OF_RANGE} violation, never {@code null}
     * @throws NullPointerException if {@code field} or {@code in} is {@code null}
     */
    public static @NotNull KekropViolation outOfRange(
            @NotNull String field, @NotNull ParameterSource in) {
        Objects.requireNonNull(field, "field");
        Objects.requireNonNull(in, "in");
        return KekropViolation.of(VIOLATION_CODE_OUT_OF_RANGE, field, in);
    }

    /**
     * The standard {@code 404} a path value that cannot be converted to its declared type answers:
     * the very same problem the router answers for a path no
     * route matches, with no hint of what was wrong — a path is not a parameter the client can correct.
     *
     * @param path the request's path, never {@code null}
     * @return the {@code 404 Not Found} problem, never {@code null}
     * @throws NullPointerException if {@code path} is {@code null}
     */
    public static @NotNull ProblemDetails unresolvablePath(@NotNull String path) {
        Objects.requireNonNull(path, "path");
        return ProblemDetails.notFound("No route matches '" + path + "'.");
    }

    /**
     * The violation for a generated group accessor's failure — the one entry point the generated
     * {@code ValidatableGroup#collectViolations} calls per member. Takes the source as its wire name
     * ({@code "query"}, {@code "header"}, {@code "cookie"}) so generated code never has to reference
     * the {@link ParameterSource} enum; {@code null} for a path group, whose entries carry no {@code in}
     * (the caller only counts them).
     *
     * <p>Only the two failures a group accessor raises are converted: a {@link KekropMissingValueException}
     * ({@value #VIOLATION_CODE_REQUIRED}) and a {@link KekropValueParseException} ({@link
     * #fromParseFailure}). Any other exception is not a bound-value violation and is rethrown untouched.
     *
     * @param failure the exception the accessor threw, never {@code null}
     * @param in      the source's wire name, or {@code null} for a path group
     * @return the violation, never {@code null}; for a {@link KekropMissingValueException} or a
     *         {@link KekropValueParseException} its {@code in} is the resolved source, or {@code null}
     *         when {@code in} is {@code null}
     * @throws NullPointerException      if {@code failure} is {@code null}
     * @throws KekropBadRequestException {@code failure} itself, when it is neither of the two
     * @throws IllegalArgumentException  if {@code in} is neither {@code null} nor a source's wire name
     */
    public static @NotNull KekropViolation fromBindingFailure(
            @NotNull KekropBadRequestException failure, @Nullable String in) {
        Objects.requireNonNull(failure, "failure");
        ParameterSource source = null;
        if (in != null) {
            source = ParameterSource.fromWireName(in);
            if (source == null) {
                throw new IllegalArgumentException(
                        "Unknown parameter source '"
                                + in
                                + "'; expected one of "
                                + "query, header, cookie.");
            }
        }
        if (failure instanceof KekropMissingValueException missing) {
            return KekropViolation.of(VIOLATION_CODE_REQUIRED, missing.parameterName(), source);
        }
        if (failure instanceof KekropValueParseException parseFailure) {
            return parseViolation(parseFailure, source);
        }
        throw failure;
    }

    /**
     * The violation for a value that failed to parse: {@value #VIOLATION_CODE_UNKNOWN_VALUE} with the
     * enum's constant names as {@code allowed} when the failure is an unknown enum constant, otherwise
     * {@value #VIOLATION_CODE_INVALID_VALUE} with none.
     *
     * @param failure the parse failure, never {@code null}; its {@link KekropValueParseException#parameterName()
     *                parameter name} becomes the violation's field
     * @param in      the request source the value was read from, never {@code null}
     * @return the violation, never {@code null}
     * @throws NullPointerException if {@code failure} or {@code in} is {@code null}
     */
    public static @NotNull KekropViolation fromParseFailure(
            @NotNull KekropValueParseException failure, @NotNull ParameterSource in) {
        Objects.requireNonNull(failure, "failure");
        Objects.requireNonNull(in, "in");
        return parseViolation(failure, in);
    }

    // The single reason-to-code mapping behind both public entry points, so they cannot drift
    // apart.
    private static @NotNull KekropViolation parseViolation(
            @NotNull KekropValueParseException failure, @Nullable ParameterSource in) {
        return switch (failure.reason()) {
            case UNKNOWN_VALUE ->
                    KekropViolation.of(
                            VIOLATION_CODE_UNKNOWN_VALUE,
                            failure.parameterName(),
                            in,
                            failure.allowedValues());
            case INVALID_VALUE ->
                    KekropViolation.of(VIOLATION_CODE_INVALID_VALUE, failure.parameterName(), in);
        };
    }
}
