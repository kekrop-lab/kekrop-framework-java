package org.kekrop.web.handler.route;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.engine.Context;

/**
 * The routes one engine run's verb handlers gathered, and the run-end whole-set work over them
 * (WEB-HANDLER-ROUTETABLE-15, -16, -17).
 *
 * <p>A live verb handler sees one controller at a time, and the seven verb handlers are separate
 * instances, so the module's whole route set can only be assembled in state they share. That state
 * lives in {@link Context#runState(Class, java.util.function.Supplier)}, keyed by this class: it exists
 * exactly as long as one run and is never static, so a route from one run (one Maven module) can never
 * reach another.
 *
 * <p>The {@code entries} list and the {@code completed} flag are unsynchronised on purpose: the engine
 * drives every handler of one run sequentially on a single thread, and the run-scoped store is documented
 * as single-threaded and not safe for concurrent use ({@link Context#runState}, ENGINE-RUNSTATE-1 to -5).
 * The {@code completed} once-guard is therefore not a race.
 */
final class RunRoutes {

    @NotNull private final List<RouteEntry> entries = new ArrayList<>();

    private boolean completed;

    private RunRoutes() {}

    /**
     * The run-scoped holder for {@code ctx}'s run, created empty on first use. Every call within one run
     * answers the same instance, which is how the seven verb handlers share it.
     *
     * @param ctx the run's shared mediator, never {@code null}
     * @return the holder of this run, never {@code null}; mutable, and valid only for the duration of the run
     * @throws NullPointerException if {@code ctx} is {@code null}
     */
    @NotNull
    static RunRoutes of(@NotNull Context ctx) {
        Objects.requireNonNull(ctx, "ctx");
        return ctx.runState(RunRoutes.class, RunRoutes::new);
    }

    /**
     * Records one live dispatch's route for the run-end check. Must be called before {@link #complete}
     * of the same run: a route added after completion is never checked or printed.
     *
     * @param entry the route of one controller method, never {@code null}
     * @throws NullPointerException if {@code entry} is {@code null}
     */
    void add(@NotNull RouteEntry entry) {
        entries.add(Objects.requireNonNull(entry, "entry"));
    }

    /**
     * The run-end work, called from every verb handler's {@code runComplete}; only the first call of a
     * run does anything, because the engine calls each of the seven handlers once and the whole set is
     * already complete by then. Checks the gathered routes for a cross-controller duplicate with {@link
     * RouteTableBuilder}'s own rule, then prints the table once through {@link RouteTable#logTo}. A run
     * without a controller prints nothing.
     *
     * <p>Why at run end: a live handler sees one controller at a time, so a duplicate spread over two
     * controllers can only be seen once every handler has recorded its routes.
     *
     * @param ctx the run's shared mediator, never {@code null}; its log receives the table
     * @throws NullPointerException if {@code ctx} is {@code null}
     * @throws RouteTableException  when two gathered routes share a verb and a path; the table is then
     *                              not printed
     */
    static void complete(@NotNull Context ctx) {
        RunRoutes routes = of(ctx);
        if (routes.completed) {
            return;
        }
        routes.completed = true;
        if (routes.entries.isEmpty()) {
            return;
        }
        RouteTableBuilder.checkDuplicates(routes.entries);
        new RouteTable(routes.entries).logTo(ctx.log());
    }
}
