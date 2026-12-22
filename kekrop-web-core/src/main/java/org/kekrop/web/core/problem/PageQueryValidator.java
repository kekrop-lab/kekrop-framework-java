package org.kekrop.web.core.problem;

import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.web.KekropViolation;
import org.kekrop.web.PageQuery;
import org.kekrop.web.ParameterSource;
import org.kekrop.web.core.parse.KekropValueParseException;

/**
 * The runtime validity check {@code PageQuery} ({@code org.kekrop.web}, WEB-PAGE-3) declares and this
 * module enforces: {@code page >= 0} and {@code 1 <= size <= maxSize}, every violated rule reported at
 * once rather than stopping at the first one. The check reports through the one bound-value contract:
 * a violated rule is an {@value #VIOLATION_CODE_OUT_OF_RANGE} entry with {@code in: query}, and the problem it lands in is {@link ParameterProblem}'s
 * {@value ParameterProblem#CODE_INVALID_PARAMETER}; there is no {@code INVALID_QUERY} code and no alias for it.
 *
 * <p>Two entry points, one rule. {@link #collectViolations(PageQuery, int, List)} is what {@code
 * kekrop-web-handler}'s generated dispatcher calls: it appends to the request's ONE shared violation list,
 * so a bad enum and a bad {@code size} answer a single {@code 422} listing both. {@link #validate(int,
 * int, int)} is the same rule over two already-resolved values, returning the ready problem.
 *
 * <p><b>{@code maxSize} is an explicit parameter, never a {@code KekropWebConfig}.</b> This keeps the
 * check free of a compile-time coupling to whichever configuration type happens to carry the bound, and
 * lets a caller exercise every {@code (page, size, maxSize)} combination directly, with no full config
 * object to build first — the same reasoning {@link org.kekrop.web.core.route.RouteTable} stays generic
 * over its handler type rather than importing one.
 *
 * <p>Not instantiable — every member is static.
 */
public final class PageQueryValidator {

    /**
     * The {@link KekropViolation#code()} every entry this check reports carries — one per offending
     * field, {@code "page"} and/or {@code "size"}.
     */
    public static final @NotNull String VIOLATION_CODE_OUT_OF_RANGE = "OUT_OF_RANGE";

    private PageQueryValidator() {}

    /**
     * Checks {@code page}/{@code size} against the framework's own validity rule — {@code page >= 0} and
     * {@code 1 <= size <= maxSize} — reporting every violated rule at once.
     *
     * @param page    the requested page index, as resolved by the generated {@code PageQuery}
     *                implementation (its own default, {@code 0}, already applied when the request
     *                omitted it)
     * @param size    the requested page size, as resolved the same way (default {@code 25})
     * @param maxSize the configured maximum page size, e.g.
     *                {@link org.kekrop.web.core.config.KekropWebConfig#pageSizeMax()}
     * @return the ready {@code 422} {@link ProblemDetails} (code {@value ParameterProblem#CODE_INVALID_PARAMETER},
     *         one {@value #VIOLATION_CODE_OUT_OF_RANGE} entry per offending field, {@code in: query}) when
     *         at least one rule is violated; {@code null} when both {@code page} and {@code size} are
     *         within range
     */
    public static @Nullable ProblemDetails validate(int page, int size, int maxSize) {
        List<KekropViolation> violations = new ArrayList<>(2);
        if (page < 0) {
            violations.add(ParameterProblem.outOfRange("page", ParameterSource.QUERY));
        }
        if (size < 1 || size > maxSize) {
            violations.add(ParameterProblem.outOfRange("size", ParameterSource.QUERY));
        }
        return violations.isEmpty() ? null : ParameterProblem.invalidParameter(violations);
    }

    /**
     * Appends this check's violations for a bound {@code PageQuery} to {@code violations} — the entry
     * point a generated dispatcher calls after the request's group members were validated, so the range
     * check merges into the SAME collected {@code 422}.
     *
     * <p>A member that could not be resolved at all — {@code page}/{@code size} not a number — is
     * skipped here: it is already in {@code violations} as {@code INVALID_VALUE} from the member
     * validation that ran first, and it has no value to range-check. Both members carry a default, so a
     * missing value cannot occur. <b>Precondition:</b> the group's members were validated into
     * {@code violations} beforehand — called without that, an unparsable member is silently dropped
     * rather than reported.
     * Only a {@link KekropValueParseException} is skipped — the one failure a defaulted member can raise —
     * so any other bad-request failure of an accessor propagates instead of being swallowed.
     *
     * @param query      the bound group, never {@code null}
     * @param maxSize    the configured maximum page size, e.g.
     *                   {@link org.kekrop.web.core.config.KekropWebConfig#pageSizeMax()}
     * @param violations the request's shared violation list, never {@code null}; appended to
     */
    public static void collectViolations(
            @NotNull PageQuery query, int maxSize, @NotNull List<KekropViolation> violations) {
        try {
            if (query.page() < 0) {
                violations.add(ParameterProblem.outOfRange("page", ParameterSource.QUERY));
            }
        } catch (KekropValueParseException alreadyReported) {
            // Unparsable page: reported by the member validation, nothing to range-check.
        }
        try {
            int size = query.size();
            if (size < 1 || size > maxSize) {
                violations.add(ParameterProblem.outOfRange("size", ParameterSource.QUERY));
            }
        } catch (KekropValueParseException alreadyReported) {
            // Unparsable size: same as above.
        }
    }
}
