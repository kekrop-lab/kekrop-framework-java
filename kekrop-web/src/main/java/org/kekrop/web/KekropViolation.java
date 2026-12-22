package org.kekrop.web;

import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * One machine-readable violation entry, the per-occurrence sibling of {@link ErrorCode @ErrorCode},
 * carried by {@link KekropWebException#errors()} and, on
 * the response side, by {@code kekrop-web-core}'s {@code ProblemDetails} (which this module
 * does not depend on — {@code ProblemDetails} depends on this type, never the reverse).
 *
 * <p><b>The one violation type of the framework.</b> No duplicate/parallel violation shape exists
 * anywhere else in {@code kekrop-web*} — a value produced here is carried through unchanged.
 *
 * <p><b>{@link #field()} is optional and unvalidated.</b> When present it is a plain member name or a
 * dot path for a nested member (e.g. {@code "address.city"}) — never a JSON Pointer. This is a
 * documented convention for {@code errors()} callers, not a rule this type enforces: unlike {@link
 * #code()}, a dot-path member name has no single closed grammar worth rejecting values against.
 *
 * <p><b>{@link #in()} and {@link #allowed()} are optional and absent by default</b>. {@code in}
 * says which request source a bound value came from; {@code allowed}
 * lists the accepted values when the violation is an unknown enum constant. Both are {@code null} on
 * every violation built through the one- and two-argument forms, so a violation that predates them is
 * unchanged, and both are omitted from a serialized response body when absent.
 *
 * @param code    the machine-readable violation code, {@code UPPER_SNAKE} ({@code [A-Z][A-Z0-9_]*}),
 *                never {@code null}; a blank value fails that pattern
 * @param field   the violated member — a plain name or a dot path for a nested member — or {@code null}
 *                when the violation is not attributable to a single member
 * @param in      the request source of the violated value, or {@code null} when not applicable
 * @param allowed the accepted values (an enum's constant names, in declaration order), or {@code null}
 *                when the violation carries none; an immutable copy, never retained by reference
 */
public record KekropViolation(
        @NotNull String code,
        @Nullable String field,
        @Nullable ParameterSource in,
        @Nullable List<String> allowed) {

    /**
     * The {@link #code()} format rule — {@code UPPER_SNAKE}, one leading letter then any run of
     * uppercase letters, digits or underscores. The same convention {@link ErrorCode#value()} declares
     * for a class-level code, enforced here at construction time since a violation is created directly
     * by application code, never resolved by a build-time handler.
     */
    public static final @NotNull Pattern CODE_PATTERN = Pattern.compile("[A-Z][A-Z0-9_]*");

    /**
     * Canonical constructor: validates {@code code} and takes an immutable copy of {@code allowed}.
     *
     * @throws NullPointerException     if {@code code} is {@code null}, or {@code allowed} holds a
     *                                  {@code null} entry
     * @throws IllegalArgumentException if {@code code} does not match {@link #CODE_PATTERN}
     */
    public KekropViolation {
        Objects.requireNonNull(code, "code");
        if (!CODE_PATTERN.matcher(code).matches()) {
            throw new IllegalArgumentException(
                    "KekropViolation.code must match "
                            + CODE_PATTERN.pattern()
                            + " (UPPER_SNAKE), got \""
                            + code
                            + "\".");
        }
        // Defensive immutable copy: the list is part of a value type that travels into a response
        // body,
        // so a caller mutating its own list afterwards must never change an already-built
        // violation.
        // List.copyOf also rejects a null entry, which has no JSON-array meaning here.
        allowed = allowed == null ? null : List.copyOf(allowed);
    }

    /**
     * Creates a violation with a code and a member only, no source and no allowed values — the shape
     * every violation had before {@link #in()} and {@link #allowed()} existed.
     *
     * @param code  the machine-readable violation code, {@code UPPER_SNAKE} per {@link #CODE_PATTERN}, never {@code null}
     * @param field the violated member, or {@code null} when not attributable to a single member
     * @throws NullPointerException     if {@code code} is {@code null}
     * @throws IllegalArgumentException if {@code code} does not match {@link #CODE_PATTERN}
     */
    public KekropViolation(@NotNull String code, @Nullable String field) {
        this(code, field, null, null);
    }

    /**
     * Creates a violation with no attributable member.
     *
     * @param code the machine-readable violation code, {@code UPPER_SNAKE} per {@link #CODE_PATTERN}, never {@code null}
     * @return the new instance, never {@code null}
     * @throws NullPointerException     if {@code code} is {@code null}
     * @throws IllegalArgumentException if {@code code} does not match {@link #CODE_PATTERN}
     */
    public static @NotNull KekropViolation of(@NotNull String code) {
        return new KekropViolation(code, null);
    }

    /**
     * Creates a violation attributed to one member.
     *
     * @param code  the machine-readable violation code, {@code UPPER_SNAKE} per {@link #CODE_PATTERN}, never {@code null}
     * @param field the violated member — a plain name or a dot path for a nested member
     * @return the new instance, never {@code null}
     * @throws NullPointerException     if {@code code} is {@code null}
     * @throws IllegalArgumentException if {@code code} does not match {@link #CODE_PATTERN}
     */
    public static @NotNull KekropViolation of(@NotNull String code, @Nullable String field) {
        return new KekropViolation(code, field);
    }

    /**
     * Creates a violation attributed to one member of one request source.
     *
     * @param code  the machine-readable violation code, {@code UPPER_SNAKE} per {@link #CODE_PATTERN}, never {@code null}
     * @param field the violated member, or {@code null} when not attributable to a single member
     * @param in    the request source of the violated value, or {@code null}
     * @return the new instance, never {@code null}
     * @throws NullPointerException     if {@code code} is {@code null}
     * @throws IllegalArgumentException if {@code code} does not match {@link #CODE_PATTERN}
     */
    public static @NotNull KekropViolation of(
            @NotNull String code, @Nullable String field, @Nullable ParameterSource in) {
        return new KekropViolation(code, field, in, null);
    }

    /**
     * Creates a violation attributed to one member of one request source, listing the values that
     * would have been accepted (e.g. the constants of an enum a request value failed to match).
     *
     * @param code    the machine-readable violation code, {@code UPPER_SNAKE} per {@link #CODE_PATTERN}, never {@code null}
     * @param field   the violated member, or {@code null} when not attributable to a single member
     * @param in      the request source of the violated value, or {@code null}
     * @param allowed the accepted values, in the order they should be reported, or {@code null}; copied,
     *                never retained by reference
     * @return the new instance, never {@code null}
     * @throws NullPointerException     if {@code code} is {@code null}, or {@code allowed} holds a
     *                                  {@code null} entry
     * @throws IllegalArgumentException if {@code code} does not match {@link #CODE_PATTERN}
     */
    public static @NotNull KekropViolation of(
            @NotNull String code,
            @Nullable String field,
            @Nullable ParameterSource in,
            @Nullable List<String> allowed) {
        return new KekropViolation(code, field, in, allowed);
    }
}
