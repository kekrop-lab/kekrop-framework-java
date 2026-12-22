package org.kekrop.web.idempotency;

import java.io.Serial;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * A failure of the idempotency module that is the application's or the operator's to fix: a bad
 * configuration value (WEB-IDEMPOTENCY-CONFIG-2), a refused argument of the execute operation, or a
 * database that cannot hold the store's table. The message names the violated rule.
 *
 * <p>It is not the base of the module's three client-facing refusals ({@link
 * KekropIdempotencyInProgressException}, {@link KekropIdempotencyKeyReusedException}, {@link
 * KekropIdempotencyCookieException}): those are {@link org.kekrop.web.KekropWebException}s that answer a
 * request, so a {@code catch} of this type does not see them (WEB-IDEMPOTENCY-MODULE-2).
 */
public class KekropIdempotencyException extends RuntimeException {

    @Serial private static final long serialVersionUID = 1L;

    /**
     * @param message the violated rule, never {@code null}
     */
    public KekropIdempotencyException(@NotNull String message) {
        super(message);
    }

    /**
     * @param message the violated rule, never {@code null}
     * @param cause   the underlying failure, may be {@code null}
     */
    public KekropIdempotencyException(@NotNull String message, @Nullable Throwable cause) {
        super(message, cause);
    }
}
