package org.kekrop.it.web;

import java.io.Serial;

import org.kekrop.web.KekropWebException;
import org.kekrop.web.StatusCode;

/**
 * Carries {@code @StatusCode(403)} and NO {@code @ErrorCode} anywhere in its hierarchy — the status-
 * derived-fallback fixture.
 * Declared alone on its own dedicated route ({@link ItemController#blocked}), never combined with any
 * other new throwable, so the fallback resolution this fixture proves is never entangled with the
 * catch-ordering walk {@link ReservedItemNameException} exercises instead. Both walks previously
 * crashed with an identical {@code NullPointerException} at {@code java.lang.Throwable} —
 * fixed the underlying {@code kekrop-web-handler} defect; see WEB-E2E-SAMPLE-24.
 */
@StatusCode(403)
public final class BlockedItemNameException extends KekropWebException {

    @Serial
    private static final long serialVersionUID = 1L;

    BlockedItemNameException() {
        super("This item name is permanently blocked.");
    }
}
