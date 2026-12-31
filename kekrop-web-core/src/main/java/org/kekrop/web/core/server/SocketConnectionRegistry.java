package org.kekrop.web.core.server;

import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNull;
import org.kekrop.metrics.KekropMetrics;

/**
 * The address-keyed connection registry: everyone connected to {@code /game/42} is one set,
 * {@code /game/43} is another. {@link SocketDispatchHandler} is the sole writer: it {@link #add}s a
 * connection when it opens and {@link #remove}s it when it ends, or already when the server closes
 * it (see that class's own Javadoc for how an unclean disconnect is still cleaned up). {@link
 * KekropSocketAddress} is the sole reader, broadcasting to whatever {@link #connectionsAt}
 * currently returns.
 *
 * <p><b>No Jetty type, and no identity-keyed entry</b> ({@code WEB-CORE-SOCKET-13}): the registry is keyed
 * by address only.
 *
 * <p><b>Thread-safe by construction, never by discipline.</b> A connect/disconnect pair can race an
 * unrelated broadcast from another thread ({@code KekropWeb.address(...).send(...)}, an out-of-band
 * send) at any moment — {@link ConcurrentHashMap} plus {@link
 * ConcurrentHashMap#newKeySet()} give every read/write here a safe, lock-free view with no external
 * synchronization asked of either caller.
 *
 * <p><b>{@link #OPEN_CONNECTIONS} — the {@code ws.connections.active}
 * gauge, through {@code kekrop-metrics} only.</b> A single JVM-wide counter, deliberately, not a per-
 * instance field: the identical "avoid {@code KekropMetrics#gauge}'s own first-supplier-wins trap"
 * reasoning {@link RequestDispatchHandler}'s own {@code http.server.requests.active} gauge already
 * applies (see that class's own Javadoc) — this registry, like that handler, is re-created on every
 * {@code KekropWeb#prepare}, so a per-instance counter would leave the gauge stuck reading the FIRST
 * server's own (possibly long-closed) count after any restart. {@link #add}/{@link #remove} only ever
 * adjust it when the underlying {@link Set#add}/{@link Set#remove} call actually changed membership —
 * never on the connection-already-present/already-absent no-op paths this class's own idempotency
 * guarantees describe — so the count never drifts from the true number of distinct open connections.
 */
class SocketConnectionRegistry {

    private static final @NotNull String METRIC_WS_CONNECTIONS_ACTIVE = "ws.connections.active";

    private static final @NotNull AtomicInteger OPEN_CONNECTIONS = new AtomicInteger();

    static {
        KekropMetrics.gauge(METRIC_WS_CONNECTIONS_ACTIVE, OPEN_CONNECTIONS::get);
    }

    private final @NotNull ConcurrentHashMap<String, Set<KekropSocketConnection>>
            connectionsByAddress = new ConcurrentHashMap<>();

    /**
     * Registers {@code connection} under {@code address} — called exactly once per accepted connection,
     * at the point its handshake completes.
     */
    void add(@NotNull String address, @NotNull KekropSocketConnection connection) {
        Objects.requireNonNull(address, "address must not be null");
        Objects.requireNonNull(connection, "connection must not be null");
        // The add and the count happen inside the atomic step of the map: otherwise a concurrent
        // remove() of the last connection could drop the set before this one lands in it.
        connectionsByAddress.compute(
                address,
                (ignoredAddress, existing) -> {
                    Set<KekropSocketConnection> connections =
                            existing != null ? existing : ConcurrentHashMap.newKeySet();
                    if (connections.add(connection)) {
                        OPEN_CONNECTIONS.incrementAndGet();
                    }
                    return connections;
                });
    }

    /**
     * Deregisters {@code connection} from {@code address} — called when it ends
     * (clean or not) and, for a server close, already at that call (see {@link
     * SocketDispatchHandler}). Idempotent: removing an already-absent connection, or from an
     * already-empty/never-registered address, is a no-op, never a failure — the guaranteed-cleanup
     * path this registry exists to support may legitimately race a concurrent close callback that
     * already ran the same removal.
     */
    void remove(@NotNull String address, @NotNull KekropSocketConnection connection) {
        Objects.requireNonNull(address, "address must not be null");
        Objects.requireNonNull(connection, "connection must not be null");
        boolean[] removed = {false};
        connectionsByAddress.computeIfPresent(
                address,
                (ignoredAddress, connections) -> {
                    removed[0] = connections.remove(connection);
                    return connections.isEmpty() ? null : connections;
                });
        if (removed[0]) {
            OPEN_CONNECTIONS.decrementAndGet();
        }
    }

    /**
     * Every connection currently registered at {@code address} — the read {@link KekropSocketAddress}
     * broadcasts over. A live view is never handed out: the returned set is a snapshot, so a concurrent
     * connect/disconnect during iteration never surfaces as a {@link
     * java.util.ConcurrentModificationException}.
     *
     * @return an immutable, possibly empty snapshot, never {@code null}
     */
    @NotNull
    Set<KekropSocketConnection> connectionsAt(@NotNull String address) {
        Objects.requireNonNull(address, "address must not be null");
        return Set.copyOf(connectionsByAddress.getOrDefault(address, Set.of()));
    }
}
