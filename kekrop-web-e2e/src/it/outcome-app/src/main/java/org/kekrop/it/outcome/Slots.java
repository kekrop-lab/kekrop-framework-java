package org.kekrop.it.outcome;

import org.jetbrains.annotations.NotNull;
import org.kekrop.web.Outcome;
import org.kekrop.web.Response;

/** What the slot routes decide: the slot {@code taken} and the slot {@code closed} are refused, any other succeeds. */
final class Slots {

    static final @NotNull String TAKEN = "taken";
    static final @NotNull String CLOSED = "closed";

    private Slots() {
    }

    static @NotNull Outcome<Slot, SlotRefusal> decide(@NotNull String slot) {
        if (TAKEN.equals(slot)) {
            return Outcome.refuse(new SlotTaken(slot, 7));
        }
        if (CLOSED.equals(slot)) {
            return Outcome.refuse(new SlotClosed("the venue is closed"));
        }
        return Outcome.ok(Response.of(new Slot(slot)).header("Location", "/slots/" + slot));
    }
}
