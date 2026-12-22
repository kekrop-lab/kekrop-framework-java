package org.kekrop.it.idempotent;

import java.io.Serial;

import org.jetbrains.annotations.NotNull;
import org.kekrop.web.ErrorCode;
import org.kekrop.web.KekropWebException;
import org.kekrop.web.StatusCode;

/** The {@code If-Match} of a request does not match the current tag of the row: {@code 412 Precondition Failed}. */
@StatusCode(412)
@ErrorCode("PRECONDITION_FAILED")
public final class StaleEntityTag extends KekropWebException {

    @Serial
    private static final long serialVersionUID = 1L;

    public StaleEntityTag(@NotNull String message) {
        super(message);
    }
}
