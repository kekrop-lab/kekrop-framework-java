package org.kekrop.web;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Declares the machine-readable problem code a thrown exception maps to (the declaration half of
 * RFC 9457 error codes and extension members).
 *
 * <p><b>Resolved exactly like {@link StatusCode @StatusCode}.</b> A build-time handler reads this
 * annotation, never the runtime — same {@link RetentionPolicy#CLASS} retention, same "not {@code
 * @Inherited}" rule (a subclass that wants its own recognized code must redeclare this annotation), and
 * the same closest-wins superclass-chain resolution a handler walks when it is not declared directly on
 * the thrown class ({@code kekrop-web-handler}'s own build-time concern,
 * not a guarantee this annotation makes on its own). The code is declared statically on the class,
 * never derived from an instance ({@code WEB-ERROR-5}).
 *
 * <p><b>Format.</b> {@link #value()} MUST match {@code [A-Z][A-Z0-9_]*} (upper-snake-case) — the same
 * convention {@link KekropViolation#code()} enforces at construction time, enforced here at build time
 * by the handler that reads this annotation (this module only declares the contract).
 *
 * <p><b>Fallback.</b> An exception with no {@code @ErrorCode} anywhere in its hierarchy falls back to a
 * code derived from its resolved HTTP status (any {@code 5xx} falls back to {@code INTERNAL_ERROR}) —
 * again the handler's own concern, not enforced here.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.CLASS)
public @interface ErrorCode {

    /**
     * The machine-readable problem code the annotated exception class maps to, {@code UPPER_SNAKE}
     * ({@code [A-Z][A-Z0-9_]*}).
     *
     * @return the mapped error code
     */
    String value();
}
