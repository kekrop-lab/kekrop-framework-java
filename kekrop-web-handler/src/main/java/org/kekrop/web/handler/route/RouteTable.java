package org.kekrop.web.handler.route;

import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.engine.EngineLog;

/**
 * The whole application's route table — every {@link RouteEntry} built and validated by
 * {@link RouteTableBuilder}, in a stable, printable order. Immutable.
 */
public final class RouteTable {

    /**
     * Stable print/iteration order: path first (so neighbouring routes on the same resource read
     * together), then verb (so a resource's own verbs read in a fixed order), then declaring class —
     * deterministic regardless of the order controllers were scanned in, so the printed log and any
     * assertion against it never depends on file-system iteration order.
     */
    private static final Comparator<RouteEntry> PRINT_ORDER =
            Comparator.comparing(RouteEntry::path)
                    .thenComparing(RouteEntry::verb)
                    .thenComparing(RouteEntry::declaringClass)
                    .thenComparing(RouteEntry::declaringMethod);

    @NotNull private final List<RouteEntry> entries;

    /**
     * Creates the table from the given entries, sorted into {@link #PRINT_ORDER} once here so every
     * reader (the log, a test assertion) sees the identical, stable order.
     *
     * @param entries every route this run's controllers declared, never {@code null}
     */
    public RouteTable(@NotNull List<RouteEntry> entries) {
        Objects.requireNonNull(entries, "entries must not be null");
        List<RouteEntry> sorted = new java.util.ArrayList<>(entries);
        sorted.sort(PRINT_ORDER);
        this.entries = List.copyOf(sorted);
    }

    /**
     * Every route in this table, in the stable print order.
     *
     * @return an unmodifiable, ordered view of the routes, never {@code null}
     */
    @NotNull
    public List<RouteEntry> entries() {
        return entries;
    }

    /**
     * How many routes this table holds.
     *
     * @return the route count
     */
    public int size() {
        return entries.size();
    }

    /**
     * Prints the whole route table into the build log ("the whole route table is printed
     * into the build log — no route is ever invisible") — one {@link EngineLog#info(String)} line per
     * route, naming its path, verb, declaring class and method, in {@link #PRINT_ORDER}.
     *
     * @param log the build-time log to print to, never {@code null}
     */
    public void logTo(@NotNull EngineLog log) {
        Objects.requireNonNull(log, "log must not be null");
        log.info("kekrop-web route table: " + entries.size() + " route(s)");
        for (RouteEntry entry : entries) {
            log.info(
                    entry.verb()
                            + " "
                            + entry.path()
                            + " -> "
                            + entry.declaringClass()
                            + "#"
                            + entry.declaringMethod()
                            + "()");
        }
    }
}
