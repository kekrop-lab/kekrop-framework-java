package org.kekrop.web.core.problem;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.web.KekropViolation;

/**
 * Collects the {@code REQUIRED}, {@code UNKNOWN_VALUE}, {@code INVALID_VALUE} and {@code UNKNOWN_MEMBER}
 * violations of a request body while generated validation code descends it. The caller tracks the current
 * member path with plain calls ({@link #enter}, {@link #enterIndex}, {@link #leave}) and records a violation
 * at that path with {@link #required()}, {@link #unknownValue}, {@link #invalidValue()} or
 * {@link #unknownMember}; the path form is WEB-CORE-PROBLEM-20's. Needs no reflection and no lambda.
 *
 * <p>The members are called by name from the code {@code kekrop-web-handler} generates for a body check, so
 * a rename or a signature change here is a change of that generated code's contract too.
 *
 * <p>One instance validates one body; not thread-safe.
 */
public final class BodyViolationCollector {

    private final @NotNull List<String> path = new ArrayList<>();
    private final @NotNull List<KekropViolation> violations = new ArrayList<>();

    /**
     * Descends into a member.
     *
     * @param name the member's name, never {@code null}, blank or containing {@code '.'}
     * @throws NullPointerException     if {@code name} is {@code null}
     * @throws IllegalArgumentException if {@code name} is blank or contains {@code '.'}, which would make
     *                                  the joined path ambiguous
     */
    public void enter(@NotNull String name) {
        Objects.requireNonNull(name, "name");
        if (name.isBlank() || name.indexOf('.') >= 0) {
            throw new IllegalArgumentException(
                    "A member name must be non-blank and must not contain '.', got '"
                            + name
                            + "'; the joined path would be ambiguous.");
        }
        path.add(name);
    }

    /**
     * Descends into a list element.
     *
     * @param index the element's zero-based index, never negative
     * @throws IllegalArgumentException if {@code index} is negative
     */
    public void enterIndex(int index) {
        if (index < 0) {
            throw new IllegalArgumentException(
                    "A list index must not be negative, got " + index + ".");
        }
        path.add(Integer.toString(index));
    }

    /**
     * Undoes exactly one {@link #enter} or {@link #enterIndex}.
     *
     * @throws IllegalStateException if the path is already at the body root
     */
    public void leave() {
        if (path.isEmpty()) {
            throw new IllegalStateException(
                    "leave() without a matching enter(): the path is already at the body root.");
        }
        path.removeLast();
    }

    /**
     * Records a {@code REQUIRED} violation at the current path, the path's segments joined with {@code '.'}.
     * Each call records one violation: the collector does not deduplicate, so the caller records a path once.
     *
     * @throws IllegalStateException if the path is at the body root, which names no member
     */
    public void required() {
        if (path.isEmpty()) {
            throw new IllegalStateException(
                    "required() at the body root: a violation must name a member.");
        }
        violations.add(
                KekropViolation.of(
                        ParameterProblem.VIOLATION_CODE_REQUIRED, String.join(".", path)));
    }

    /**
     * Records an {@code UNKNOWN_VALUE} violation at the current path, listing the values that would have been
     * accepted there (a union's discriminator tags). The violation carries {@code allowed} in the given order
     * and no {@code in}, since a body is not a parameter source (WEB-CORE-PROBLEM-21). Each call records one
     * violation: the collector does not deduplicate. The caller enters the member that holds the refused
     * value first, as {@link #required()} does; the collector keeps no record of the value itself.
     *
     * @param allowed the accepted values, in the order they should be reported, never {@code null}; copied
     *                into the violation, so later changes to the list do not reach it
     * @throws NullPointerException  if {@code allowed} is {@code null} or holds a {@code null} entry
     * @throws IllegalStateException if the path is at the body root, which names no member
     */
    public void unknownValue(@NotNull List<String> allowed) {
        Objects.requireNonNull(allowed, "allowed");
        if (path.isEmpty()) {
            throw new IllegalStateException(
                    "unknownValue() at the body root: a violation must name a member.");
        }
        violations.add(
                KekropViolation.of(
                        ParameterProblem.VIOLATION_CODE_UNKNOWN_VALUE,
                        String.join(".", path),
                        null,
                        allowed));
    }

    /**
     * Records an {@code INVALID_VALUE} violation at the current path: the member holds a JSON value of the
     * wrong type. The violation carries {@code code} and {@code field} only, no {@code in} and no
     * {@code allowed}. Each call records one violation: the collector does not deduplicate. The caller enters
     * the member (and, for a list element, its index) first, as {@link #required()} does.
     *
     * @throws IllegalStateException if the path is at the body root, which names no member
     */
    public void invalidValue() {
        if (path.isEmpty()) {
            throw new IllegalStateException(
                    "invalidValue() at the body root: a violation must name a member.");
        }
        violations.add(
                KekropViolation.of(
                        ParameterProblem.VIOLATION_CODE_INVALID_VALUE, String.join(".", path)));
    }

    /**
     * Records an {@code UNKNOWN_MEMBER} violation for a body member the strict type does not declare: its
     * field is the current path joined with the given JSON member name, and it carries no {@code in} and no
     * {@code allowed}. Unlike {@link #enter}, the name is client data and is never refused: a blank name or
     * one containing {@code '.'} is recorded as sent, so the joined path may read ambiguously (accepted).
     * Valid at the body root, where the field is the name alone. Each call records one violation.
     *
     * @param name the member's JSON name as the client sent it, never {@code null}
     * @throws NullPointerException if {@code name} is {@code null}
     */
    public void unknownMember(@NotNull String name) {
        Objects.requireNonNull(name, "name");
        String field = path.isEmpty() ? name : String.join(".", path) + "." + name;
        violations.add(KekropViolation.of(ParameterProblem.VIOLATION_CODE_UNKNOWN_MEMBER, field));
    }

    /**
     * The recorded violations, in encounter order; empty means the body is valid.
     *
     * @return an unmodifiable snapshot, never {@code null}
     */
    public @NotNull List<KekropViolation> violations() {
        return List.copyOf(violations);
    }
}
