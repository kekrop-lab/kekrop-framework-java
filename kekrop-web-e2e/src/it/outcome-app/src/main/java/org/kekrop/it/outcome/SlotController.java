package org.kekrop.it.outcome;

import org.jetbrains.annotations.NotNull;
import org.kekrop.web.Body;
import org.kekrop.web.Delete;
import org.kekrop.web.Idempotent;
import org.kekrop.web.Outcome;
import org.kekrop.web.Post;
import org.kekrop.web.Response;
import org.kekrop.web.Route;
import org.kekrop.web.Status;

/**
 * The routes of the sandbox, each returning {@code Outcome}: a success of a slot route answers 201, a success of
 * a route without a success body 204, a refusal its own 409. All are static: a controller is a routing table.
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

    /**
     * The route without a success body: slot 13 is refused, slot 7 succeeds with a header, any other with
     * nothing.
     */
    @Delete("/{id}")
    public static @NotNull Outcome<Void, SlotRefusal> delete(@NotNull SlotPath path) {
        if (path.id() == 13) {
            return Outcome.refuse(new SlotTaken("13", 7));
        }
        if (path.id() == 7) {
            return Outcome.ok(Response.<Void>of(null).header("X-Released", "7"));
        }
        return Outcome.ok();
    }

    /** The {@code @Idempotent} route without a success body: its 204 and its refusal are stored and replayed. */
    @Post("/release")
    @Idempotent
    public static @NotNull Outcome<Void, SlotRefusal> release(@NotNull @Body ReserveRequest body) {
        Probes.RELEASE_RUNS.incrementAndGet();
        if (Slots.TAKEN.equals(body.slot())) {
            return Outcome.refuse(new SlotTaken(body.slot(), 7));
        }
        return Outcome.ok();
    }
}
