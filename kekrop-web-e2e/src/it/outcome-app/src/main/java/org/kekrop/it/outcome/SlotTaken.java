package org.kekrop.it.outcome;

import org.jetbrains.annotations.NotNull;
import org.kekrop.web.ErrorCode;
import org.kekrop.web.StatusCode;

/** The slot is held by someone else. */
@StatusCode(409)
@ErrorCode("SLOT_TAKEN")
public record SlotTaken(@NotNull String slot, int holder) implements SlotRefusal {

    @Override
    public @NotNull String detail() {
        return "The slot " + slot + " is held by " + holder;
    }
}
