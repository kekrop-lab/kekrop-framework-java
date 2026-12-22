package org.kekrop.web;

import java.io.Serial;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The base unchecked exception for every framework web error ({@code WEB-ERROR-6}).
 *
 * <p>Checked exceptions are deliberately rejected across this surface — the {@code SQLException}
 * lesson (mirrored from {@code kekrop-database}'s own exception base): one checked member inside an
 * otherwise unchecked API forces try/catch ceremony everywhere, defeating the point of an otherwise
 * fluent contract.
 *
 * <p>This class itself carries no {@link StatusCode @StatusCode} or {@link ErrorCode @ErrorCode} and is
 * never thrown directly — every concrete subclass declares its own mapped status and code (the six
 * ready-made exceptions in this module do; a consumer's own subclass must do the same). An uncaught
 * exception with no {@code @StatusCode} anywhere in its hierarchy maps to {@code 500}; one with no
 * {@code @ErrorCode} falls back to a code derived from its resolved status.
 *
 * <p><b>Response headers — general mechanism, not a per-status special case.</b> Any
 * thrown {@code KekropWebException} (from a route handler method or an {@link Interceptor}
 * implementation's own {@code before(...)}) may carry response headers, attached via
 * {@link #header(String, String)}; {@code kekrop-web-handler}'s generated dispatcher writes every
 * attached header onto the error response alongside the {@code ProblemDetails} body. {@link #headers()}
 * mirrors {@link Response#headers()}'s own shape (a name may repeat, so a value is never collapsed onto
 * a single-valued map) and the identical append rule: adding a second value under an already-used name
 * adds to that header's own value list rather than replacing the first. {@link #header(String, String)}
 * validates its own arguments at the point they are attached (fail fast) — a header injection attempt
 * (a value carrying {@code CR}/{@code LF}) or an invalid HTTP header-name character is rejected
 * immediately, never silently accepted and discovered later at the wire. {@code errors()}'s own
 * constructors are unaffected — an exception with no attached header simply
 * reports an empty {@link #headers()}, exactly as it already reports an empty {@link #errors()}.
 */
public abstract class KekropWebException extends RuntimeException {

    /**
     * Pinned explicitly rather than left to the compiler: {@link RuntimeException} is {@link
     * java.io.Serializable}, so an implicit UID would be derived from the class shape and would
     * change silently on any edit to it. This class is never actually serialized (it is thrown and
     * read as a message), so the value carries no compatibility history — it exists to keep the
     * declaration stable and the strict-lint build ({@code -Xlint:all}) free of the {@code [serial]}
     * warning.
     */
    @Serial private static final long serialVersionUID = 1L;

    /**
     * {@code transient} for the identical reason {@link #serialVersionUID} is pinned above: this class
     * is never actually serialized, and {@code List}'s own declared type is not {@link
     * java.io.Serializable}, which the strict-lint build ({@code -Xlint:all}) flags on a non-transient
     * field of a serializable class otherwise.
     */
    private final transient @NotNull List<KekropViolation> errors;

    /**
     * {@code transient} for the identical {@code [serial]}-lint reason {@link #errors} already is:
     * {@code Map}'s own declared type is not {@link java.io.Serializable} either. Never reassigned after
     * construction — {@link #header(String, String)} mutates its CONTENTS, never the field itself — so a
     * concrete subclass gains header support with no constructor changes of its own.
     */
    private final transient @NotNull Map<String, List<String>> headers = new LinkedHashMap<>();

    /**
     * The grammar a valid HTTP header NAME must match (RFC 7230 §3.2.6 {@code token}): one or more
     * {@code tchar} characters — letters, digits, and {@code !#$%&'*+-.^_`|~} — which already excludes
     * every separator, whitespace and control character, {@code CR}/{@code LF} included.
     */
    private static final @NotNull Pattern HEADER_NAME_PATTERN =
            Pattern.compile("[!#$%&'*+\\-.^_`|~0-9A-Za-z]+");

    /**
     * Creates the exception with a detail message. {@link #errors()} defaults to an empty list.
     *
     * @param message the addressed failure message
     */
    protected KekropWebException(@NotNull String message) {
        super(message);
        this.errors = List.of();
    }

    /**
     * Creates the exception with a detail message and an underlying cause. {@link #errors()} defaults
     * to an empty list.
     *
     * @param message the addressed failure message
     * @param cause   the underlying cause
     */
    protected KekropWebException(@NotNull String message, @Nullable Throwable cause) {
        super(message, cause);
        this.errors = List.of();
    }

    /**
     * Creates the exception with a detail message and a fixed violation list, exposed back through
     * {@link #errors()}. A subclass whose violations are known up front (e.g. a validation failure
     * collecting them before throwing) passes them here; a subclass whose violations are computed lazily
     * or need a cause alongside them overrides {@link #errors()} instead, over one of the two
     * constructors above. There is no message+cause+errors constructor.
     *
     * @param message the addressed failure message
     * @param errors  the violations this occurrence reports; copied, never retained by reference
     */
    protected KekropWebException(@NotNull String message, @NotNull List<KekropViolation> errors) {
        super(message);
        this.errors = List.copyOf(errors);
    }

    /**
     * The individual violations this occurrence reports, e.g. one entry per rejected field of a failed
     * validation — never exposed on a {@code 5xx} response. Defaults to an empty,
     * immutable list; see the constructors above for how a subclass supplies a non-empty one.
     *
     * @return the violation list, never {@code null}, possibly empty
     */
    public @NotNull List<KekropViolation> errors() {
        return errors;
    }

    /**
     * Attaches one response header value — validated immediately, fail-fast: {@code
     * name} must be a valid RFC 7230 HTTP header-name token, and {@code value} must not contain a
     * {@code CR} or {@code LF} character (header injection). Adding a second value under an
     * already-used name adds to that header's own value list (HTTP headers may legitimately repeat)
     * rather than replacing the first — the identical rule {@link Response#header(String, String)}
     * already documents for the success-path DTO.
     *
     * @param name  the header name, never {@code null}
     * @param value the header value, never {@code null}
     * @return this exception, for fluent chaining at the throw site (e.g. {@code throw new
     *         KekropConflictException("...").header("X-Retry-Token", token)})
     * @throws NullPointerException     if {@code name} or {@code value} is {@code null}
     * @throws IllegalArgumentException if {@code name} is not a valid HTTP header-name token, or if
     *                                   {@code value} contains a {@code CR} or {@code LF} character
     */
    public final @NotNull KekropWebException header(@NotNull String name, @NotNull String value) {
        validateHeaderName(name);
        validateHeaderValue(value);
        headers.computeIfAbsent(name, unused -> new ArrayList<>()).add(value);
        return this;
    }

    /**
     * This exception's attached response headers, each name mapped to its own (possibly multi-valued)
     * list, in the order {@link #header(String, String)} added them — mirroring
     * {@link Response#headers()}'s own shape and defensive-copy contract. Never {@code null}; empty if
     * none were attached.
     *
     * @return an immutable snapshot of the attached response headers
     */
    public final @NotNull Map<String, List<String>> headers() {
        if (headers.isEmpty()) {
            return Map.of();
        }
        Map<String, List<String>> copy = new LinkedHashMap<>();
        for (Map.Entry<String, List<String>> entry : headers.entrySet()) {
            copy.put(entry.getKey(), List.copyOf(entry.getValue()));
        }
        return Map.copyOf(copy);
    }

    private static void validateHeaderName(@NotNull String name) {
        Objects.requireNonNull(name, "name must not be null");
        if (!HEADER_NAME_PATTERN.matcher(name).matches()) {
            throw new IllegalArgumentException(
                    "KekropWebException.header(...): '"
                            + name
                            + "' is not a"
                            + " valid HTTP header name -- only RFC 7230 token characters are allowed (letters,"
                            + " digits, and !#$%&'*+-.^_`|~); no separator, whitespace or control character"
                            + " (CR/LF included) is permitted.");
        }
    }

    private static void validateHeaderValue(@NotNull String value) {
        Objects.requireNonNull(value, "value must not be null");
        if (value.indexOf('\r') >= 0 || value.indexOf('\n') >= 0) {
            throw new IllegalArgumentException(
                    "KekropWebException.header(...): the header value must not"
                            + " contain a CR or LF character (HTTP header injection) -- got '"
                            + value
                            + "'.");
        }
    }
}
