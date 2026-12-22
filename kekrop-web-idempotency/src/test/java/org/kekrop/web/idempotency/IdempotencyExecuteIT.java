package org.kekrop.web.idempotency;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.core.KekropDatabase;
import org.kekrop.database.testkit.KekropDatabaseExtension;

/**
 * The execute operation against a live PostgreSQL: the claim, the one transaction around the claim, the
 * route and the response record, the replay, the replacement of an expired row, the rollback on any
 * {@code Throwable} and the joining of a transaction the route opens itself.
 *
 * <p>The tests run the route as a lambda passed straight to {@code execute}, so they fit any functional
 * interface for the route invocation that takes no argument and returns an {@link IdempotentResponse}.
 */
// Pins WEB-IDEMPOTENCY-EXECUTE-1
// Pins WEB-IDEMPOTENCY-EXECUTE-2
// Pins WEB-IDEMPOTENCY-EXECUTE-3
// Pins WEB-IDEMPOTENCY-EXECUTE-4
// Pins WEB-IDEMPOTENCY-EXECUTE-5
// Pins WEB-IDEMPOTENCY-EXECUTE-6
// Pins WEB-IDEMPOTENCY-EXECUTE-7
// Pins WEB-IDEMPOTENCY-EXECUTE-9
// Pins WEB-IDEMPOTENCY-EXECUTE-10
// Pins WEB-IDEMPOTENCY-TABLE-2
// Pins WEB-IDEMPOTENCY-TABLE-6
class IdempotencyExecuteIT {

    @RegisterExtension static final KekropDatabaseExtension DATABASE = ItSupport.extension();

    private static final String ROUTE = "POST /orders";
    private static final Duration KEEP = Duration.ofHours(1);

    private KekropIdempotencyStore store;

    @BeforeEach
    void openStoreAndUserTable(KekropDatabase database) {
        database.execute("CREATE TABLE idem_orders (id int)");
        store =
                KekropIdempotencyStore.open(
                        new KekropIdempotencyConfig(
                                null,
                                KekropIdempotencyConfig.DEFAULT_WAIT_TIMEOUT_SECONDS,
                                KekropIdempotencyConfig.DEFAULT_CLEANUP_INTERVAL_MINUTES));
    }

    private long orders() {
        return ItSupport.count(DATABASE.settings(), "idem_orders");
    }

    private long keyRecords() {
        return ItSupport.count(DATABASE.settings(), ItSupport.KEY_TABLE);
    }

    @Test
    @DisplayName("a first call runs the route once, returns its response and stores one key record")
    void firstCallRunsTheRouteOnceAndStoresItsResponse() {
        AtomicInteger runs = new AtomicInteger();
        IdempotentResponse created =
                ItSupport.response(201, "{\"id\":7}", "application/json", "/orders/7");

        IdempotentResponse result =
                ItSupport.execute(
                        store,
                        ROUTE,
                        "alice",
                        UUID.randomUUID(),
                        KEEP,
                        () -> {
                            runs.incrementAndGet();
                            return created;
                        });

        assertThat(result).isEqualTo(created);
        assertThat(runs).hasValue(1);
        assertThat(keyRecords()).isEqualTo(1L);
    }

    @Test
    @DisplayName(
            "a repeat of a committed, unexpired key returns the stored status, body, Content-Type and "
                    + "Location and does not run the route")
    void repeatReplaysTheStoredResponseWithoutRunningTheRoute() {
        UUID key = UUID.randomUUID();
        AtomicInteger runs = new AtomicInteger();
        IdempotentResponse created =
                ItSupport.response(201, "{\"id\":7}", "application/json", "/orders/7");
        ItSupport.execute(
                store,
                ROUTE,
                "alice",
                key,
                KEEP,
                () -> {
                    runs.incrementAndGet();
                    return created;
                });

        IdempotentResponse replay =
                ItSupport.execute(
                        store,
                        ROUTE,
                        "alice",
                        key,
                        KEEP,
                        () -> {
                            runs.incrementAndGet();
                            return ItSupport.response(200, "{\"id\":8}", "text/plain", "/orders/8");
                        });

        assertThat(replay).isEqualTo(ItSupport.replayOf(created));
        assertThat(runs).as("the route ran only for the first call").hasValue(1);
        assertThat(keyRecords()).isEqualTo(1L);
    }

    @Test
    @DisplayName("a header the response did not carry is stored as absent and replayed as absent")
    void absentHeadersAndBodyAreReplayedAsAbsent() {
        UUID key = UUID.randomUUID();
        IdempotentResponse noContent = ItSupport.response(204, null, null, null);
        ItSupport.execute(store, ROUTE, "alice", key, KEEP, () -> noContent);

        IdempotentResponse replay =
                ItSupport.execute(
                        store,
                        ROUTE,
                        "alice",
                        key,
                        KEEP,
                        () -> {
                            throw new AssertionError("the route must not run on a replay");
                        });

        assertThat(replay).isEqualTo(ItSupport.replayOf(noContent));
        assertThat(replay.body()).isNull();
        assertThat(replay.headers()).isEmpty();
    }

    @Test
    @DisplayName(
            "a replay neither extends the keep-until of the stored row nor rewrites it: the record still "
                    + "expires at the instant the first call set")
    void replayDoesNotExtendTheKeepUntil(KekropDatabase database) {
        UUID key = UUID.randomUUID();
        AtomicInteger runs = new AtomicInteger();
        String stored =
                "SELECT keep_until::text || '/' || created_at::text FROM " + ItSupport.KEY_TABLE;
        ItSupport.execute(
                store,
                ROUTE,
                "alice",
                key,
                KEEP,
                () -> {
                    runs.incrementAndGet();
                    return ItSupport.response(200, "first", null, null);
                });
        List<String> afterFirstCall = ItSupport.firstColumn(DATABASE.settings(), stored);

        ItSupport.execute(
                store,
                ROUTE,
                "alice",
                key,
                KEEP,
                () -> {
                    runs.incrementAndGet();
                    return ItSupport.response(200, "must not run", null, null);
                });
        List<String> afterReplay = ItSupport.firstColumn(DATABASE.settings(), stored);
        // Time passing is simulated, not slept: moving the stored instants back by more than the
        // keep puts
        // the original expiry in the past without any wall-clock wait that a stalled machine could
        // skew.
        database.execute(
                "UPDATE "
                        + ItSupport.KEY_TABLE
                        + " SET keep_until = keep_until - interval '2 hours', created_at = created_at - interval '2 hours'");
        IdempotentResponse afterOriginalExpiry =
                ItSupport.execute(
                        store,
                        ROUTE,
                        "alice",
                        key,
                        KEEP,
                        () -> {
                            runs.incrementAndGet();
                            return ItSupport.response(200, "second", null, null);
                        });

        assertThat(afterReplay)
                .as("the replay neither extended the keep-until nor rewrote the row")
                .hasSize(1)
                .isEqualTo(afterFirstCall);
        assertThat(afterOriginalExpiry.body())
                .as("once the keep-until the first call set has passed the record is expired")
                .isEqualTo("second");
        assertThat(runs).hasValue(2);
    }

    @Test
    @DisplayName("the same key under another scope is another record and runs the route")
    void anotherScopeWithTheSameKeyRunsTheRoute() {
        UUID key = UUID.randomUUID();
        AtomicInteger runs = new AtomicInteger();
        ItSupport.execute(
                store,
                ROUTE,
                "alice",
                key,
                KEEP,
                () -> {
                    runs.incrementAndGet();
                    return ItSupport.response(201, "alice's", null, null);
                });

        IdempotentResponse bobs =
                ItSupport.execute(
                        store,
                        ROUTE,
                        "bob",
                        key,
                        KEEP,
                        () -> {
                            runs.incrementAndGet();
                            return ItSupport.response(201, "bob's", null, null);
                        });

        assertThat(bobs.body()).isEqualTo("bob's");
        assertThat(runs).hasValue(2);
        assertThat(keyRecords()).isEqualTo(2L);
    }

    @Test
    @DisplayName("the same key under another route is another record and runs the route")
    void anotherRouteWithTheSameKeyRunsTheRoute() {
        UUID key = UUID.randomUUID();
        AtomicInteger runs = new AtomicInteger();
        ItSupport.execute(
                store,
                ROUTE,
                "alice",
                key,
                KEEP,
                () -> {
                    runs.incrementAndGet();
                    return ItSupport.response(201, "orders", null, null);
                });

        IdempotentResponse payments =
                ItSupport.execute(
                        store,
                        "POST /payments",
                        "alice",
                        key,
                        KEEP,
                        () -> {
                            runs.incrementAndGet();
                            return ItSupport.response(201, "payments", null, null);
                        });

        assertThat(payments.body()).isEqualTo("payments");
        assertThat(runs).hasValue(2);
        assertThat(keyRecords()).isEqualTo(2L);
    }

    @Test
    @DisplayName(
            "a row whose keep-until has passed counts as absent: the route runs, the row is replaced "
                    + "and the new response is the one replayed afterwards")
    void expiredRowIsTreatedAsAbsentAndReplaced() throws InterruptedException {
        UUID key = UUID.randomUUID();
        AtomicInteger runs = new AtomicInteger();
        ItSupport.execute(
                store,
                ROUTE,
                "alice",
                key,
                Duration.ofMillis(200),
                () -> {
                    runs.incrementAndGet();
                    return ItSupport.response(200, "old", null, null);
                });
        Thread.sleep(600);

        IdempotentResponse fresh =
                ItSupport.execute(
                        store,
                        ROUTE,
                        "alice",
                        key,
                        KEEP,
                        () -> {
                            runs.incrementAndGet();
                            return ItSupport.response(200, "new", null, null);
                        });
        IdempotentResponse replay =
                ItSupport.execute(
                        store,
                        ROUTE,
                        "alice",
                        key,
                        KEEP,
                        () -> {
                            runs.incrementAndGet();
                            return ItSupport.response(200, "must not run", null, null);
                        });

        assertThat(fresh.body()).isEqualTo("new");
        assertThat(replay.body())
                .as("the replaced row, with its new keep-until, is replayed")
                .isEqualTo("new");
        assertThat(runs).hasValue(2);
        assertThat(keyRecords()).as("the expired row was replaced, not duplicated").isEqualTo(1L);
    }

    @Test
    @DisplayName(
            "when the route throws, the replacement of an expired row is rolled back with the rest: the "
                    + "expired row stays as it was")
    void rollbackLeavesTheExpiredRowAsItWas() throws InterruptedException {
        UUID key = UUID.randomUUID();
        ItSupport.execute(
                store,
                ROUTE,
                "alice",
                key,
                Duration.ofMillis(200),
                () -> ItSupport.response(200, "old", null, null));
        Thread.sleep(600);

        assertThatThrownBy(() ->
                        ItSupport.execute(
                                store,
                                ROUTE,
                                "alice",
                                key,
                                KEEP,
                                () -> {
                                    throw new IllegalStateException("route failed");
                                }))
                .isInstanceOf(IllegalStateException.class);

        assertThat(keyRecords())
                .as("the expired row is neither deleted nor duplicated")
                .isEqualTo(1L);
        AtomicInteger runs = new AtomicInteger();
        IdempotentResponse retry =
                ItSupport.execute(
                        store,
                        ROUTE,
                        "alice",
                        key,
                        KEEP,
                        () -> {
                            runs.incrementAndGet();
                            return ItSupport.response(200, "after", null, null);
                        });
        assertThat(retry.body())
                .as("the row is still expired, so a retry runs the route")
                .isEqualTo("after");
        assertThat(runs).hasValue(1);
    }

    @Test
    @DisplayName(
            "a route that writes a row and then throws leaves neither the row nor a key record, the "
                    + "exception is rethrown unchanged, and a retry with the same key runs the route again")
    void throwingRouteRollsBackTheEffectAndTheClaimAndARetryRunsTheRouteAgain(
            KekropDatabase database) {
        UUID key = UUID.randomUUID();
        IllegalStateException failure = new IllegalStateException("route failed");

        assertThatThrownBy(() ->
                        ItSupport.execute(
                                store,
                                ROUTE,
                                "alice",
                                key,
                                KEEP,
                                () -> {
                                    database.execute("INSERT INTO idem_orders (id) VALUES (?)", 1);
                                    throw failure;
                                }))
                .isSameAs(failure);

        assertThat(orders()).as("the route's own write is rolled back").isZero();
        assertThat(keyRecords()).as("the claim is rolled back").isZero();

        AtomicInteger runs = new AtomicInteger();
        IdempotentResponse retry =
                ItSupport.execute(
                        store,
                        ROUTE,
                        "alice",
                        key,
                        KEEP,
                        () -> {
                            runs.incrementAndGet();
                            database.execute("INSERT INTO idem_orders (id) VALUES (?)", 1);
                            return ItSupport.response(201, "ok", null, null);
                        });

        assertThat(retry.body()).isEqualTo("ok");
        assertThat(runs).as("the retry ran the route").hasValue(1);
        assertThat(orders()).isEqualTo(1L);
        assertThat(keyRecords()).isEqualTo(1L);
    }

    @Test
    @DisplayName("an Error, not only an Exception, rolls everything back and is rethrown unchanged")
    void errorFromTheRouteRollsBackEverything(KekropDatabase database) {
        UUID key = UUID.randomUUID();
        Error failure = new Error("fatal");

        assertThatThrownBy(() ->
                        ItSupport.execute(
                                store,
                                ROUTE,
                                "alice",
                                key,
                                KEEP,
                                () -> {
                                    database.execute("INSERT INTO idem_orders (id) VALUES (?)", 1);
                                    throw failure;
                                }))
                .isSameAs(failure);

        assertThat(orders()).isZero();
        assertThat(keyRecords()).isZero();
    }

    @Test
    @DisplayName(
            "a response that signals an error without throwing is stored like any other and replayed")
    void errorStatusResponseIsStoredLikeAnyOtherResponse() {
        UUID key = UUID.randomUUID();
        AtomicInteger runs = new AtomicInteger();
        IdempotentResponse unprocessable =
                ItSupport.response(
                        422, "{\"code\":\"INVALID_BODY\"}", "application/problem+json", null);
        ItSupport.execute(
                store,
                ROUTE,
                "alice",
                key,
                KEEP,
                () -> {
                    runs.incrementAndGet();
                    return unprocessable;
                });

        IdempotentResponse replay =
                ItSupport.execute(
                        store,
                        ROUTE,
                        "alice",
                        key,
                        KEEP,
                        () -> {
                            runs.incrementAndGet();
                            return ItSupport.response(201, "must not run", null, null);
                        });

        assertThat(replay).isEqualTo(ItSupport.replayOf(unprocessable));
        assertThat(runs).hasValue(1);
    }

    @Test
    @DisplayName(
            "the route's write and the key record commit together: neither is visible to another "
                    + "connection while the route runs, both are after execute returns")
    void routeEffectAndKeyRecordCommitTogether(KekropDatabase database) {
        AtomicLong ordersWhileRunning = new AtomicLong(-1);
        AtomicLong keyRecordsWhileRunning = new AtomicLong(-1);

        ItSupport.execute(
                store,
                ROUTE,
                "alice",
                UUID.randomUUID(),
                KEEP,
                () -> {
                    database.execute("INSERT INTO idem_orders (id) VALUES (?)", 1);
                    ordersWhileRunning.set(orders());
                    keyRecordsWhileRunning.set(keyRecords());
                    return ItSupport.response(201, "ok", null, null);
                });

        assertThat(ordersWhileRunning).as("the write is invisible before the commit").hasValue(0);
        assertThat(keyRecordsWhileRunning)
                .as("the claimed row is invisible before the commit")
                .hasValue(0);
        assertThat(orders()).isEqualTo(1L);
        assertThat(keyRecords()).isEqualTo(1L);
    }

    @Test
    @DisplayName(
            "a transaction the route opens on the store's database joins the execute transaction: its "
                    + "write is invisible before the commit and committed together with the key record")
    void routeOwnTransactionJoinsTheExecuteTransaction(KekropDatabase database) {
        AtomicLong ordersAfterInnerCompleted = new AtomicLong(-1);

        IdempotentResponse result =
                ItSupport.execute(
                        store,
                        ROUTE,
                        "alice",
                        UUID.randomUUID(),
                        KEEP,
                        () -> {
                            database.transaction(() ->
                                    database.execute("INSERT INTO idem_orders (id) VALUES (?)", 1));
                            ordersAfterInnerCompleted.set(orders());
                            return ItSupport.response(201, "ok", null, null);
                        });

        assertThat(result.body()).isEqualTo("ok");
        assertThat(ordersAfterInnerCompleted)
                .as("the joined transaction committed nothing on its own")
                .hasValue(0);
        assertThat(orders()).isEqualTo(1L);
        assertThat(keyRecords()).isEqualTo(1L);
    }

    @Test
    @DisplayName(
            "a joinableTransaction the route opens on the store's database joins the execute transaction: "
                    + "its write is invisible before the commit and committed together with the key record")
    void routeOwnJoinableTransactionJoinsTheExecuteTransaction(KekropDatabase database) {
        AtomicLong ordersAfterInnerCompleted = new AtomicLong(-1);

        IdempotentResponse result =
                ItSupport.execute(
                        store,
                        ROUTE,
                        "alice",
                        UUID.randomUUID(),
                        KEEP,
                        () -> {
                            database.joinableTransaction(() ->
                                    database.execute("INSERT INTO idem_orders (id) VALUES (?)", 1));
                            ordersAfterInnerCompleted.set(orders());
                            return ItSupport.response(201, "ok", null, null);
                        });

        assertThat(result.body()).isEqualTo("ok");
        assertThat(ordersAfterInnerCompleted)
                .as("the joined call committed nothing on its own")
                .hasValue(0);
        assertThat(orders()).isEqualTo(1L);
        assertThat(keyRecords()).isEqualTo(1L);
    }

    @Test
    @DisplayName(
            "a joinableTransaction the route opens and whose failure the route swallows still rolls back the "
                    + "write and the key record")
    void swallowedFailureOfARouteJoinableTransactionRollsBackEverything(KekropDatabase database) {
        assertThatThrownBy(() ->
                        ItSupport.execute(
                                store,
                                ROUTE,
                                "alice",
                                UUID.randomUUID(),
                                KEEP,
                                () -> {
                                    database.execute("INSERT INTO idem_orders (id) VALUES (?)", 1);
                                    try {
                                        database.joinableTransaction(() -> {
                                            throw new IllegalStateException("inner failed");
                                        });
                                    } catch (IllegalStateException swallowed) {
                                        // the route carries on
                                    }
                                    return ItSupport.response(201, "looked fine", null, null);
                                }))
                .isInstanceOf(KekropDatabaseException.class);

        assertThat(orders()).isZero();
        assertThat(keyRecords()).isZero();
    }

    @Test
    @DisplayName(
            "execute called inside a bound joinable transaction is refused naming WEB-IDEMPOTENCY-EXECUTE-9: "
                    + "nothing is claimed and the route does not run")
    void executeInsideAJoinableTransactionIsRefused(KekropDatabase database) {
        AtomicInteger runs = new AtomicInteger();

        assertThatThrownBy(() ->
                        database.joinableTransaction(() ->
                                ItSupport.execute(
                                        store,
                                        ROUTE,
                                        "alice",
                                        UUID.randomUUID(),
                                        KEEP,
                                        () -> {
                                            runs.incrementAndGet();
                                            return ItSupport.response(
                                                    201, "must not run", null, null);
                                        })))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("WEB-IDEMPOTENCY-EXECUTE-9");

        assertThat(runs).hasValue(0);
        assertThat(keyRecords()).isZero();
    }

    @Test
    @DisplayName(
            "execute called inside a bound ordinary transaction is refused: nothing is claimed and the "
                    + "route does not run")
    void executeInsideAnOrdinaryTransactionIsRefused(KekropDatabase database) {
        AtomicInteger runs = new AtomicInteger();

        assertThatThrownBy(() ->
                        database.transaction(() ->
                                ItSupport.execute(
                                        store,
                                        ROUTE,
                                        "alice",
                                        UUID.randomUUID(),
                                        KEEP,
                                        () -> {
                                            runs.incrementAndGet();
                                            return ItSupport.response(
                                                    201, "must not run", null, null);
                                        })))
                .isInstanceOf(KekropDatabaseException.class);

        assertThat(runs).hasValue(0);
        assertThat(keyRecords()).isZero();
    }

    @Test
    @DisplayName(
            "a Throwable escaping a joined transaction rolls the execute transaction back even when the "
                    + "route swallows it: execute fails and neither the write nor the key record is stored")
    void swallowedFailureOfAJoinedTransactionStillRollsBackEverything(KekropDatabase database) {
        UUID key = UUID.randomUUID();
        IllegalStateException inner = new IllegalStateException("inner failed");

        assertThatThrownBy(() ->
                        ItSupport.execute(
                                store,
                                ROUTE,
                                "alice",
                                key,
                                KEEP,
                                () -> {
                                    database.execute("INSERT INTO idem_orders (id) VALUES (?)", 1);
                                    try {
                                        database.transaction(() -> {
                                            database.execute(
                                                    "INSERT INTO idem_orders (id) VALUES (?)", 2);
                                            throw inner;
                                        });
                                    } catch (IllegalStateException swallowed) {
                                        // the route carries on, as if nothing happened
                                    }
                                    return ItSupport.response(201, "looked fine", null, null);
                                }))
                .isInstanceOf(KekropDatabaseException.class);

        assertThat(orders()).isZero();
        assertThat(keyRecords()).isZero();
    }

    @Test
    @DisplayName(
            "the result reports a fresh run on the first call and a replay on the second, with the same "
                    + "status, body and headers")
    void resultTellsAFreshRunFromAReplay() {
        UUID key = UUID.randomUUID();
        IdempotentResponse created =
                ItSupport.response(201, "{\"id\":7}", "application/json", "/orders/7");

        IdempotentResponse first =
                ItSupport.execute(store, ROUTE, "alice", key, KEEP, () -> created);
        IdempotentResponse second =
                ItSupport.execute(
                        store,
                        ROUTE,
                        "alice",
                        key,
                        KEEP,
                        () -> {
                            throw new AssertionError("the route must not run on a replay");
                        });

        assertThat(first.replayed()).isFalse();
        assertThat(second.replayed()).isTrue();
        assertThat(second.status()).isEqualTo(first.status());
        assertThat(second.body()).isEqualTo(first.body());
        assertThat(second.headers()).isEqualTo(first.headers());
    }

    @Test
    @DisplayName(
            "a call that replaces an expired row ran the route and reports a fresh run, not a replay")
    void replacingAnExpiredRowReportsAFreshRun() throws InterruptedException {
        UUID key = UUID.randomUUID();
        ItSupport.execute(
                store,
                ROUTE,
                "alice",
                key,
                Duration.ofMillis(200),
                () -> ItSupport.response(200, "old", null, null));
        Thread.sleep(600);

        IdempotentResponse fresh =
                ItSupport.execute(
                        store,
                        ROUTE,
                        "alice",
                        key,
                        KEEP,
                        () -> ItSupport.response(200, "new", null, null));

        assertThat(fresh.replayed()).isFalse();
        assertThat(fresh.body()).isEqualTo("new");
    }
}
