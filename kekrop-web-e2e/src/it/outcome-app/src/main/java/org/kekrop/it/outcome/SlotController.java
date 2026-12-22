package org.kekrop.it.outcome;

import org.jetbrains.annotations.NotNull;
import org.kekrop.web.Body;
import org.kekrop.web.Idempotent;
import org.kekrop.web.Outcome;
import org.kekrop.web.Post;
import org.kekrop.web.Route;
import org.kekrop.web.Status;

/**
 * The routes of the sandbox, each returning {@code Outcome}: a success answers 201, a refusal its own 409. All
 * are static: a controller is a routing table.
 */
@Route("/slots")
public final class SlotController {

    private SlotController() {
    }

    /** The {@code @Idempotent} route: a refusal is the response the store records and replays. */
    @Post("/reserve")
    @Status(201)
    @Idempotent
    public static @NotNull Outcome<Slot, SlotRefusal> reserve(@NotNull @Body ReserveRequest body) {
        Probes.RESERVE_RUNS.incrementAndGet();
        return Slots.decide(body.slot());
    }

    /** The same decision without {@code @Idempotent}: nothing is stored and every call runs the route. */
    @Post("/book")
    @Status(201)
    public static @NotNull Outcome<Slot, SlotRefusal> book(@NotNull @Body ReserveRequest body) {
        Probes.BOOK_RUNS.incrementAndGet();
        return Slots.decide(body.slot());
    }
}
