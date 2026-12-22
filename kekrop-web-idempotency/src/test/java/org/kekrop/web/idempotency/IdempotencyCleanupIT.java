package org.kekrop.web.idempotency;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.kekrop.database.core.KekropDatabase;
import org.kekrop.database.testkit.KekropDatabaseExtension;
import org.kekrop.scheduler.JobBuilderAccess;
import org.kekrop.scheduler.KekropJobBuilder;

/**
 * The cleanup job against a live PostgreSQL. The job is taken the way the scheduler takes it: the module's
 * {@code KekropJobRegistrar} contributes it to a real builder, and the test runs the contributed
 * {@code Runnable} once, as one scheduled run would. The job resolves the store's database the way the
 * store does, so it needs no argument.
 */
// Pins WEB-IDEMPOTENCY-CLEANUP-1
// Pins WEB-IDEMPOTENCY-EXECUTE-4
class IdempotencyCleanupIT {

    @RegisterExtension static final KekropDatabaseExtension DATABASE = ItSupport.extension();

    private static final String ROUTE = "POST /orders";
    private static final Duration KEEP = Duration.ofHours(1);
    private static final Duration SHORT = Duration.ofMillis(100);

    private KekropIdempotencyStore store;

    @BeforeEach
    void openStore() {
        store =
                KekropIdempotencyStore.open(
                        new KekropIdempotencyConfig(
                                null,
                                KekropIdempotencyConfig.DEFAULT_WAIT_TIMEOUT_SECONDS,
                                KekropIdempotencyConfig.DEFAULT_CLEANUP_INTERVAL_MINUTES));
    }

    private static void runTheCleanupJobOnce() {
        KekropJobBuilder builder = JobBuilderAccess.newBuilder();
        new KekropIdempotencyJobRegistrar().register(builder);
        List<JobBuilderAccess.Job> jobs = JobBuilderAccess.jobs(builder);
        assertThat(jobs).hasSize(1);
        jobs.getFirst().run().run();
    }

    private long keyRecords() {
        return ItSupport.count(DATABASE.settings(), ItSupport.KEY_TABLE);
    }

    @Test
    @DisplayName(
            "one run deletes every expired row and keeps the unexpired one, which is still replayed")
    void cleanupDeletesExpiredRowsOnly() throws InterruptedException {
        UUID expiredOne = UUID.randomUUID();
        UUID expiredTwo = UUID.randomUUID();
        UUID live = UUID.randomUUID();
        IdempotentResponse liveResponse = ItSupport.response(201, "live", null, null);
        ItSupport.execute(
                store,
                ROUTE,
                "alice",
                expiredOne,
                SHORT,
                () -> ItSupport.response(201, "gone", null, null));
        ItSupport.execute(
                store,
                ROUTE,
                "bob",
                expiredTwo,
                SHORT,
                () -> ItSupport.response(201, "gone too", null, null));
        ItSupport.execute(store, ROUTE, "alice", live, KEEP, () -> liveResponse);
        Thread.sleep(500);
        assertThat(keyRecords())
                .as("expired rows are still in the table before the run")
                .isEqualTo(3L);

        runTheCleanupJobOnce();

        assertThat(keyRecords()).as("only the unexpired row is left").isEqualTo(1L);
        assertThat(
                        ItSupport.execute(
                                store,
                                ROUTE,
                                "alice",
                                live,
                                KEEP,
                                () -> {
                                    throw new AssertionError(
                                            "the unexpired record must still be replayed");
                                }))
                .isEqualTo(ItSupport.replayOf(liveResponse));
    }

    @Test
    @DisplayName(
            "a run with nothing expired deletes nothing, and a second run after a cleanup is harmless")
    void cleanupWithNothingExpiredDeletesNothingAndRunsRepeatedlyAreHarmless() {
        ItSupport.execute(
                store,
                ROUTE,
                "alice",
                UUID.randomUUID(),
                KEEP,
                () -> ItSupport.response(201, "a", null, null));
        ItSupport.execute(
                store,
                ROUTE,
                "bob",
                UUID.randomUUID(),
                KEEP,
                () -> ItSupport.response(201, "b", null, null));

        runTheCleanupJobOnce();
        runTheCleanupJobOnce();

        assertThat(keyRecords()).isEqualTo(2L);
    }

    @Test
    @DisplayName(
            "an expired row not yet deleted is still treated as absent by execute, and once the job "
                    + "has deleted it the key runs the route as well")
    void expiredRowIsAbsentWhetherOrNotTheJobHasDeletedIt() throws InterruptedException {
        UUID key = UUID.randomUUID();
        AtomicInteger runs = new AtomicInteger();
        ItSupport.execute(
                store,
                ROUTE,
                "alice",
                key,
                SHORT,
                () -> {
                    runs.incrementAndGet();
                    return ItSupport.response(200, "first", null, null);
                });
        Thread.sleep(500);

        IdempotentResponse beforeCleanup =
                ItSupport.execute(
                        store,
                        ROUTE,
                        "alice",
                        key,
                        SHORT,
                        () -> {
                            runs.incrementAndGet();
                            return ItSupport.response(200, "second", null, null);
                        });
        Thread.sleep(500);
        runTheCleanupJobOnce();
        IdempotentResponse afterCleanup =
                ItSupport.execute(
                        store,
                        ROUTE,
                        "alice",
                        key,
                        KEEP,
                        () -> {
                            runs.incrementAndGet();
                            return ItSupport.response(200, "third", null, null);
                        });

        assertThat(beforeCleanup.body()).isEqualTo("second");
        assertThat(afterCleanup.body()).isEqualTo("third");
        assertThat(runs).hasValue(3);
    }

    @Test
    @DisplayName(
            "the table is the only thing the job touches: the rows of a user table stay as they are")
    void cleanupTouchesNoUserTable(KekropDatabase database) throws InterruptedException {
        database.execute("CREATE TABLE idem_user_data (id int, expired_at timestamptz)");
        database.execute(
                "INSERT INTO idem_user_data (id, expired_at) VALUES (?, now() - interval '1 day')",
                1);
        ItSupport.execute(
                store,
                ROUTE,
                "alice",
                UUID.randomUUID(),
                SHORT,
                () -> ItSupport.response(201, "x", null, null));
        Thread.sleep(500);

        runTheCleanupJobOnce();

        assertThat(keyRecords()).isZero();
        assertThat(ItSupport.count(DATABASE.settings(), "idem_user_data")).isEqualTo(1L);
    }
}
