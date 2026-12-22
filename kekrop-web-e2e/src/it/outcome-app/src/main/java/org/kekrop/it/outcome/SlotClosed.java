package org.kekrop.it.outcome;

import org.jetbrains.annotations.NotNull;
import org.kekrop.web.ErrorCode;
import org.kekrop.web.StatusCode;

/** The venue is closed, so no slot can be reserved. */
@StatusCode(409)
@ErrorCode("SLOT_CLOSED")
public record SlotClosed(@NotNull String reason) implements SlotRefusal {

    @Override
    public @NotNull String detail() {
        return "Closed: " + reason;
    }
}
