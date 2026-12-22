package org.kekrop.web.core.parse;

import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.kekrop.web.KekropViolation;

/**
 * The seam that lets a generated dispatcher validate a bound group ({@code @PathGroup}/{@code
 * @QueryGroup}/{@code @HeaderGroup}/{@code @CookieGroup}) eagerly and collect EVERY violation, instead
 * of the group's lazy accessors failing on the first one the route method happens to touch.
 *
 * <p><b>Implemented by generated code only.</b> {@code kekrop-web-handler} makes every group
 * implementation it generates implement this interface next to the consumer's own group interface — the
 * consumer's interface is never touched, and its accessors keep their exact contract (a value or a
 * throw). The generated {@link #collectViolations(List)} calls each accessor once and turns a failure
 * into a violation; the accessors stay pure functions of the request's raw values, so a group that
 * validated clean can never fail later.
 *
 * <p>Lives in this module because the generated dispatcher can only reference {@code kekrop-web-core}
 * by qualified name, exactly as it references {@link ValueParsers}.
 */
public interface ValidatableGroup {

    /**
     * Resolves every member of the group once and appends one violation per member that fails — a
     * missing mandatory value as {@code REQUIRED}, an unconvertible value as {@code INVALID_VALUE} or,
     * for an unknown enum constant, {@code UNKNOWN_VALUE} with its {@code allowed} constants. A member
     * that resolves cleanly appends nothing.
     *
     * <p>For a query/header/cookie group each entry carries its {@code in}; for a path group it does
     * not (a path value has no violation detail — the caller answers {@code 404} on any entry and never
     * reports the entries themselves).
     *
     * @param violations the request's shared violation list, never {@code null}; appended to
     */
    void collectViolations(@NotNull List<KekropViolation> violations);
}
