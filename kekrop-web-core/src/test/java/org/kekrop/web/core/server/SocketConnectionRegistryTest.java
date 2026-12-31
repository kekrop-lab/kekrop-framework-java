package org.kekrop.web.core.server;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.SoftAssertions.assertSoftly;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

/**
 * Exercises {@link SocketConnectionRegistry}'s own contract — "everyone connected to {@code /game/42}
 * is one set; {@code /game/43} is another", add on connect, remove on disconnect — directly against
 * the pure-logic registry, with no Jetty type or live connection
 * involved (mirroring how {@link org.kekrop.web.core.server.KekropSocketConnectionTest} exercises its
 * own sibling).
 *
 * <p>Pins {@code WEB-CORE-SOCKET-5}, {@code WEB-CORE-SOCKET-6}, {@code WEB-CORE-METRICS-6}.
 */
class SocketConnectionRegistryTest {

    private static final int RACE_ROUNDS = 50_000;

    @Test
    void anAddressWithNoConnectionsReportsAnEmptySet() {
        SocketConnectionRegistry registry = new SocketConnectionRegistry();

        assertThat(registry.connectionsAt("/game/42")).isEmpty();
    }

    @Test
    void addRegistersAConnectionUnderItsOwnAddress() {
        SocketConnectionRegistry registry = new SocketConnectionRegistry();
        KekropSocketConnection connection = new KekropSocketConnection("/game/42", body -> {});

        registry.add("/game/42", connection);

        assertThat(registry.connectionsAt("/game/42")).containsExactly(connection);
    }

    @Test
    void twoConnectionsAtTheSameAddressAreBothTracked() {
        SocketConnectionRegistry registry = new SocketConnectionRegistry();
        KekropSocketConnection first = new KekropSocketConnection("/game/42", body -> {});
        KekropSocketConnection second = new KekropSocketConnection("/game/42", body -> {});

        registry.add("/game/42", first);
        registry.add("/game/42", second);

        assertThat(registry.connectionsAt("/game/42")).containsExactlyInAnyOrder(first, second);
    }

    @Test
    void differentAddressesAreDifferentSets() {
        SocketConnectionRegistry registry = new SocketConnectionRegistry();
        KekropSocketConnection atFortyTwo = new KekropSocketConnection("/game/42", body -> {});
        KekropSocketConnection atFortyThree = new KekropSocketConnection("/game/43", body -> {});

        registry.add("/game/42", atFortyTwo);
        registry.add("/game/43", atFortyThree);

        assertThat(registry.connectionsAt("/game/42")).containsExactly(atFortyTwo);
        assertThat(registry.connectionsAt("/game/43")).containsExactly(atFortyThree);
    }

    @Test
    void removeDeregistersOnlyTheNamedConnection() {
        SocketConnectionRegistry registry = new SocketConnectionRegistry();
        KekropSocketConnection first = new KekropSocketConnection("/game/42", body -> {});
        KekropSocketConnection second = new KekropSocketConnection("/game/42", body -> {});
        registry.add("/game/42", first);
        registry.add("/game/42", second);

        registry.remove("/game/42", first);

        assertThat(registry.connectionsAt("/game/42")).containsExactly(second);
    }

    @Test
    void removingTheLastConnectionAtAnAddressLeavesItEmpty() {
        SocketConnectionRegistry registry = new SocketConnectionRegistry();
        KekropSocketConnection connection = new KekropSocketConnection("/game/42", body -> {});
        registry.add("/game/42", connection);

        registry.remove("/game/42", connection);

        assertThat(registry.connectionsAt("/game/42")).isEmpty();
    }

    @Test
    void removingAConnectionNeverRegisteredIsANoOp() {
        SocketConnectionRegistry registry = new SocketConnectionRegistry();
        KekropSocketConnection connection = new KekropSocketConnection("/game/42", body -> {});

        registry.remove("/game/42", connection);

        assertThat(registry.connectionsAt("/game/42")).isEmpty();
    }

    @Test
    void removingTwiceIsIdempotent() {
        SocketConnectionRegistry registry = new SocketConnectionRegistry();
        KekropSocketConnection connection = new KekropSocketConnection("/game/42", body -> {});
        registry.add("/game/42", connection);

        registry.remove("/game/42", connection);
        registry.remove("/game/42", connection);

        assertThat(registry.connectionsAt("/game/42")).isEmpty();
    }

    private static double activeConnections() {
        java.util.regex.Matcher matcher =
                java.util.regex.Pattern.compile(
                                "^ws_connections_active (\\S+)$", java.util.regex.Pattern.MULTILINE)
                        .matcher(org.kekrop.metrics.KekropMetrics.scrape());
        return matcher.find() ? Double.parseDouble(matcher.group(1)) : 0.0;
    }

    @Test
    void addingTheSameConnectionTwiceTracksItOnce() {
        SocketConnectionRegistry registry = new SocketConnectionRegistry();
        KekropSocketConnection connection = new KekropSocketConnection("/game/42", body -> {});

        registry.add("/game/42", connection);
        registry.add("/game/42", connection);

        assertThat(registry.connectionsAt("/game/42")).containsExactly(connection);
    }

    @Test
    void theReadIsAnImmutableSnapshotNeverALiveView() {
        SocketConnectionRegistry registry = new SocketConnectionRegistry();
        KekropSocketConnection first = new KekropSocketConnection("/game/42", body -> {});
        registry.add("/game/42", first);

        java.util.Set<KekropSocketConnection> snapshot = registry.connectionsAt("/game/42");
        registry.add("/game/42", new KekropSocketConnection("/game/42", body -> {}));

        assertThat(snapshot).containsExactly(first);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> addTo(snapshot, first))
                .isInstanceOf(UnsupportedOperationException.class);
        org.assertj.core.api.Assertions.assertThatThrownBy(
                        () -> addTo(registry.connectionsAt("/nowhere"), first))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void theOpenConnectionsGaugeMovesOnlyWhenMembershipActuallyChanged() {
        SocketConnectionRegistry registry = new SocketConnectionRegistry();
        KekropSocketConnection connection = new KekropSocketConnection("/gauge/1", body -> {});
        double baseline = activeConnections();

        registry.add("/gauge/1", connection);
        registry.add("/gauge/1", connection);
        assertThat(activeConnections()).isEqualTo(baseline + 1.0);

        registry.remove("/gauge/1", connection);
        registry.remove("/gauge/1", connection);
        registry.remove("/gauge/other", connection);
        assertThat(activeConnections()).isEqualTo(baseline);
    }

    @Test
    void concurrentConnectAndDisconnectNeverLoseAConnection() throws Exception {
        SocketConnectionRegistry registry = new SocketConnectionRegistry();
        int threads = 8;
        int perThread = 500;
        java.util.List<KekropSocketConnection> all =
                new java.util.concurrent.CopyOnWriteArrayList<>();
        try (java.util.concurrent.ExecutorService pool =
                java.util.concurrent.Executors.newFixedThreadPool(threads)) {
            try {
                java.util.List<java.util.concurrent.Future<?>> futures =
                        new java.util.ArrayList<>();
                for (int t = 0; t < threads; t++) {
                    futures.add(
                            pool.submit(() -> {
                                for (int i = 0; i < perThread; i++) {
                                    KekropSocketConnection connection =
                                            new KekropSocketConnection("/busy", body -> {});
                                    all.add(connection);
                                    registry.add("/busy", connection);
                                }
                            }));
                }
                for (java.util.concurrent.Future<?> future : futures) {
                    future.get(20, java.util.concurrent.TimeUnit.SECONDS);
                }
                assertThat(registry.connectionsAt("/busy")).hasSize(threads * perThread);

                futures.clear();
                for (int t = 0; t < threads; t++) {
                    int from = t * perThread;
                    futures.add(
                            pool.submit(() -> {
                                for (int i = from; i < from + perThread; i++) {
                                    registry.remove("/busy", all.get(i));
                                }
                            }));
                }
                for (java.util.concurrent.Future<?> future : futures) {
                    future.get(20, java.util.concurrent.TimeUnit.SECONDS);
                }
            } finally {
                // close() would wait forever for a stuck worker; end it here so the timeout above
                // fails the test.
                pool.shutdownNow();
            }
        }

        assertThat(registry.connectionsAt("/busy")).isEmpty();
    }

    @Test
    void aConnectionAddedWhileTheLastOneOfItsAddressIsRemovedStaysRegisteredAndReachable()
            throws Exception {
        String address = "/race/last-leaves";
        SocketConnectionRegistry registry = new SocketConnectionRegistry();
        KekropSocketAddress handle = new KekropSocketAddress(address, registry);
        double baseline = activeConnections();
        AtomicInteger arrivals = new AtomicInteger();
        AtomicReference<KekropSocketConnection> leaving = new AtomicReference<>();
        boolean listed = true;
        boolean reached = true;
        int rounds = 0;

        try (ExecutorService remover = Executors.newSingleThreadExecutor()) {
            try {
                Future<?> removals =
                        remover.submit(() -> {
                            for (int round = 0; round < RACE_ROUNDS; round++) {
                                meet(arrivals, 4 * round + 2);
                                registry.remove(address, leaving.get());
                                meet(arrivals, 4 * round + 4);
                            }
                        });
                for (int round = 0; round < RACE_ROUNDS && listed && reached; round++) {
                    rounds = round + 1;
                    AtomicBoolean received = new AtomicBoolean();
                    KekropSocketConnection resident =
                            new KekropSocketConnection(address, body -> {});
                    KekropSocketConnection newcomer =
                            new KekropSocketConnection(address, body -> received.set(true));
                    registry.add(address, resident);
                    leaving.set(resident);

                    meet(arrivals, 4 * round + 2);
                    registry.add(address, newcomer);
                    meet(arrivals, 4 * round + 4);

                    listed = registry.connectionsAt(address).contains(newcomer);
                    handle.send("ping");
                    reached = received.get();
                    registry.remove(address, newcomer);
                }
                if (listed && reached) {
                    removals.get(20, TimeUnit.SECONDS);
                }
            } finally {
                remover.shutdownNow();
            }
        }

        boolean stillListed = listed;
        boolean stillReached = reached;
        int raced = rounds;
        assertSoftly(softly -> {
            softly.assertThat(stillListed)
                    .as(
                            "connection added, not removed, is returned by connectionsAt (round %d)",
                            raced)
                    .isTrue();
            softly.assertThat(stillReached)
                    .as(
                            "connection added, not removed, is reached by an address send (round %d)",
                            raced)
                    .isTrue();
            softly.assertThat(activeConnections())
                    .as("ws.connections.active after every connection is removed")
                    .isEqualTo(baseline);
        });
    }

    /**
     * A two-party spin barrier: returns once {@code target} arrivals are counted. It spins because a
     * parking barrier wakes its parties too far apart to hit the few instructions the race needs, and
     * yields after a while so that a loaded machine still schedules the other party.
     */
    private static void meet(AtomicInteger arrivals, int target) {
        arrivals.incrementAndGet();
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        for (int spins = 0; arrivals.get() < target; spins++) {
            if (spins < 10_000) {
                Thread.onSpinWait();
            } else if (System.nanoTime() > deadline || Thread.currentThread().isInterrupted()) {
                throw new IllegalStateException("the other racing thread never arrived");
            } else {
                Thread.yield();
            }
        }
    }

    /**
     * Adds through the {@code Set} contract so the immutability the snapshot promises is what the test exercises,
     * not a fact the data-flow inspection derives from the registry's implementation.
     */
    private static <E> boolean addTo(java.util.Set<E> set, E element) {
        return set.add(element);
    }
}
