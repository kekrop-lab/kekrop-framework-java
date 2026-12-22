package org.kekrop.web.core;

import java.io.Serial;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The base unchecked exception for this module's own <b>startup/infrastructure</b> failures
 * ({@code WEB-CORE-EXCEPTION-1}) — a rejected configuration value is the first thrower
 * ({@link org.kekrop.web.core.config.KekropWebConfig}'s own compact constructor).
 *
 * <p><b>Deliberately distinct from, and NOT a subtype of, {@link org.kekrop.web.KekropWebException}.</b> The two name genuinely
 * different things and must not be merged into one hierarchy:
 * <ul>
 *   <li>{@link org.kekrop.web.KekropWebException} — <b>request-facing</b>: an abstract base whose every
 *   concrete subclass maps to an HTTP status ({@code @StatusCode}), part of the published contract a
 *   consumer catches or subclasses while handling a request.</li>
 *   <li>{@code KekropWebCoreException} (this class) — this module's own <b>startup/infrastructure</b>
 *   failure base. A rejected configuration value is not an HTTP response: it happens before any request
 *   exists, and has no status to map to. This class is therefore concrete, not abstract, and does not
 *   extend {@link org.kekrop.web.KekropWebException} — that base is abstract precisely because every
 *   concrete subclass declares its own mapped status, which a startup failure has none of.</li>
 * </ul>
 *
 * <p>Checked exceptions are deliberately rejected across this surface — the same {@code SQLException}
 * lesson {@code KekropDatabaseException} and {@link org.kekrop.web.KekropWebException} already document
 * for their own surfaces: one checked member inside an otherwise unchecked API forces try/catch
 * ceremony everywhere. Naming follows the recorded cross-module convention: the
 * {@code Kekrop}-prefixed name on the app-facing runtime surface, where a bare, unprefixed name risks a
 * simple-name collision in a user's own catch block — the {@code Core} suffix disambiguates this
 * class's own simple name from {@link org.kekrop.web.KekropWebException}'s, both of which sit on one
 * consumer's classpath at once ({@code kekrop-web-core} depends on {@code kekrop-web}).
 */
public class KekropWebCoreException extends RuntimeException {

    /**
     * Pinned explicitly rather than left to the compiler — same reasoning as {@code
     * KekropDatabaseException}'s own field: this class is never actually serialized, so an implicit,
     * shape-derived UID would only cost the strict-lint build's {@code [serial]} warning for no benefit.
     */
    @Serial private static final long serialVersionUID = 1L;

    /**
     * Creates the exception with a detail message.
     *
     * @param message the addressed failure message
     */
    public KekropWebCoreException(@NotNull String message) {
        super(message);
    }

    /**
     * Creates the exception with a detail message and an underlying cause.
     *
     * @param message the addressed failure message
     * @param cause   the underlying cause
     */
    public KekropWebCoreException(@NotNull String message, @Nullable Throwable cause) {
        super(message, cause);
    }
}
