package org.kekrop.mail;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.kekrop.database.core.KekropDatabase;
import org.kekrop.database.core.raw.KekropRow;
import org.kekrop.database.testkit.KekropDatabaseExtension;
import org.kekrop.lifecycle.KekropModule;
import org.kekrop.lifecycle.KekropModuleRegistry;
import org.kekrop.mail.config.KekropMailSettings;
import org.kekrop.mail.smtp.BatchConnector;
import org.kekrop.mail.smtp.OutgoingMail;
import org.kekrop.mail.smtp.SmtpBatchResult;

/**
 * The two-step stop of the lifecycle module against a real PostgreSQL: {@code stopping()} ends the sender,
 * {@code shutdown()} has nothing left to stop. The module is driven through the same two passes the lifecycle
 * handle runs (stop pass on every module, then shutdown pass on every module), over a module set whose
 * shutdown order is chosen by the test.
 */
class KekropMailModuleStoppingIT {

    private static final String DATABASE_NAME = "mail-stopping-it";
    private static final String PREFIX = "app_";
    private static final String OUTBOX = PREFIX + "mail_outbox";

    @RegisterExtension
    static final KekropDatabaseExtension DATABASE =
            KekropDatabaseExtension.builder()
                    .jdbcUrlVariable("KEKROP_IT_JDBC_URL")
                    .userVariable("KEKROP_IT_DB_USER")
                    .passwordVariable("KEKROP_IT_DB_PASSWORD")
                    .databaseName(DATABASE_NAME)
                    .tableNamePrefix(PREFIX)
                    .build();

    private final CountDownLatch entered = new CountDownLatch(1);
    private final CountDownLatch release = new CountDownLatch(1);
    private final List<List<Long>> batches = new CopyOnWriteArrayList<>();
    private final AtomicReference<MailSender> createdSender = new AtomicReference<>();
    private volatile boolean blockInFlight;
    private KekropMailModule module;

    @BeforeEach
    void initModule() {
        // The connector answers a relay failure, so every claimed row ends without an outcome and
        // goes back to PENDING.
        BatchConnector connector =
                batch -> {
                    batches.add(batch.stream().map(OutgoingMail::rowId).toList());
                    if (blockInFlight) {
                        entered.countDown();
                        await(release);
                    }
                    return new SmtpBatchResult(List.of(), "421 4.3.2 relay is down");
                };
        module =
                new KekropMailModule((settings, database) -> {
                    MailSender created = new MailSender(settings, database, connector);
                    createdSender.set(created);
                    return created;
                });
        KekropMailSettings settings =
                MailTestSettings.of(DATABASE_NAME, KekropMailSettings.DEFAULT_MAX_BODY_SIZE);
        module.init(KekropModuleRegistry.builder().put(KekropMailSettings.class, settings).build());
    }

    @AfterEach
    void endModule() {
        release.countDown();
        module.stopping();
        module.shutdown();
    }

    private static KekropMailMessage message() {
        return KekropMailMessage.builder()
                .to("user@example.org")
                .subject("Hello")
                .text("body")
                .build();
    }

    private static List<KekropRow> rows(KekropDatabase database) {
        return database.query("select * from " + OUTBOX + " order by id");
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(60, TimeUnit.SECONDS)) {
                throw new IllegalStateException("latch not released");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** What a module that releases the database would find at the moment its shutdown() begins. */
    private static final class DatabaseProbe implements KekropModule {
        private final KekropMailModule mail;
        private final AtomicReference<MailSender> sender;
        private final KekropDatabase database;
        volatile boolean senderThreadEnded;
        volatile boolean mailReady = true;
        volatile String rowStatus;

        DatabaseProbe(
                KekropMailModule mail,
                AtomicReference<MailSender> sender,
                KekropDatabase database) {
            this.mail = mail;
            this.sender = sender;
            this.database = database;
        }

        @Override
        public @NotNull String id() {
            return "kekrop-database-probe";
        }

        @Override
        public void init(@NotNull KekropModuleRegistry registry) {
            // Nothing to open: the database is already open under the extension.
        }

        @Override
        public void shutdown() {
            senderThreadEnded = sender.get().threadEnded();
            mailReady = mail.ready();
            rowStatus =
                    database.query("select status from " + OUTBOX + " order by id")
                            .getFirst()
                            .getString("status");
        }
    }

    /** The stop pass over every module, then the shutdown pass over every module, in the given order. */
    private static void stopThenShutdown(List<KekropModule> order) {
        for (KekropModule m : order) {
            m.stopping();
        }
        for (KekropModule m : order) {
            m.shutdown();
        }
    }

    // Pins: MAIL-MODULE-5, MAIL-SENDER-12
    @Test
    void theSenderHasEndedAndItsClaimedRowsArePendingBeforeAModuleThatShutsDownFirstBegins(
            KekropDatabase database) throws Exception {
        KekropMail.enqueue(message());
        blockInFlight = true;
        module.started();
        assertThat(entered.await(30, TimeUnit.SECONDS)).isTrue();
        assertThat(rows(database).getFirst().getString("status")).isEqualTo("SENDING");
        DatabaseProbe databaseProbe = new DatabaseProbe(module, createdSender, database);
        // The database probe is first in the shutdown pass, so a mail shutdown() that stopped the
        // sender would run
        // after it: the guarantee must come from the stop pass alone, not from the order or the
        // class names.
        List<KekropModule> shutdownOrder = new ArrayList<>(List.of(databaseProbe, module));

        Thread passes = Thread.ofPlatform().start(() -> stopThenShutdown(shutdownOrder));
        passes.join(300);
        assertThat(passes.isAlive()).as("stopping() waits for the batch in flight").isTrue();
        assertThat(databaseProbe.rowStatus).as("no shutdown() began during the stop pass").isNull();
        release.countDown();
        passes.join(30_000);

        assertThat(passes.isAlive()).isFalse();
        assertThat(databaseProbe.senderThreadEnded).isTrue();
        assertThat(databaseProbe.mailReady).isFalse();
        assertThat(databaseProbe.rowStatus).isEqualTo("PENDING");
        assertThat(batches).as("no new batch after stopping() began").hasSize(1);
    }

    // Pins: MAIL-MODULE-6
    @Test
    void readyIsFalseFromTheStartOfStoppingWhileTheBatchInFlightIsStillFinishing()
            throws Exception {
        KekropMail.enqueue(message());
        blockInFlight = true;
        module.started();
        assertThat(entered.await(30, TimeUnit.SECONDS)).isTrue();
        assertThat(module.ready()).isTrue();

        Thread stopper = Thread.ofPlatform().start(module::stopping);
        stopper.join(300);

        assertThat(stopper.isAlive()).isTrue();
        assertThat(module.ready()).isFalse();
        release.countDown();
        stopper.join(30_000);
        assertThat(module.ready()).isFalse();
    }

    // Pins: MAIL-MODULE-8, MAIL-ENQUEUE-3
    @Test
    void enqueueStaysUsableAfterStoppingAndFailsOnlyAfterShutdown(KekropDatabase database) {
        module.started();
        module.stopping();

        KekropMail.enqueue(message());

        assertThat(rows(database)).hasSize(1);
        assertThat(rows(database).getFirst().getString("status")).isEqualTo("PENDING");
        KekropMailMessage built = message();
        module.shutdown();
        assertThatThrownBy(() -> KekropMail.enqueue(built))
                .isInstanceOf(IllegalStateException.class);
    }

    // Pins: MAIL-MODULE-8
    @Test
    void shutdownAfterStoppingSucceedsStopsNothingAndWritesNoRow(KekropDatabase database) {
        module.started();
        module.stopping();
        MailSender ended = createdSender.get();
        assertThat(ended.threadEnded()).isTrue();

        module.shutdown();

        assertThat(module.ready()).isFalse();
        assertThat(KekropMailState.isStarted()).isFalse();
        assertThat(rows(database)).isEmpty();
        assertThat(batches).isEmpty();
    }

    // Pins: MAIL-MODULE-8
    @Test
    void shutdownWithoutStoppingSucceedsWhenNoSenderWasStarted(KekropDatabase database) {
        // The rollback after a failed init: started() never ran, so there is no sender.
        module.shutdown();

        assertThat(module.ready()).isFalse();
        assertThat(KekropMailState.isStarted()).isFalse();
        assertThat(createdSender.get()).isNull();
        assertThat(rows(database)).isEmpty();
    }

    // Pins: MAIL-MODULE-8
    @Test
    void stoppingWithNoSenderStartedOrCalledTwiceDoesNothingAndThrowsNothing(
            KekropDatabase database) {
        module.stopping();
        assertThat(module.ready()).isFalse();

        module.started();
        assertThat(module.ready()).isTrue();
        module.stopping();
        module.stopping();

        assertThat(module.ready()).isFalse();
        assertThat(createdSender.get().threadEnded()).isTrue();
        assertThat(rows(database)).isEmpty();
        assertThat(batches).isEmpty();
    }

    // Pins: MAIL-MODULE-8, MAIL-SENDER-12
    @Test
    void anOverlappingStoppingWaitsForTheSameStopAndACallAfterTheEndReturnsAtOnce()
            throws Exception {
        KekropMail.enqueue(message());
        blockInFlight = true;
        module.started();
        assertThat(entered.await(30, TimeUnit.SECONDS)).isTrue();
        MailSender running = createdSender.get();
        AtomicReference<Boolean> endedOnReturnFirst = new AtomicReference<>();
        AtomicReference<Boolean> endedOnReturnSecond = new AtomicReference<>();
        Thread first =
                Thread.ofPlatform()
                        .start(() -> {
                            module.stopping();
                            endedOnReturnFirst.set(running.threadEnded());
                        });
        // The batch in flight keeps the first call waiting.
        first.join(200);
        assertThat(first.isAlive()).isTrue();
        Thread second =
                Thread.ofPlatform()
                        .start(() -> {
                            module.stopping();
                            endedOnReturnSecond.set(running.threadEnded());
                        });

        second.join(200);
        assertThat(second.isAlive())
                .as("an overlapping call waits for the stop in progress")
                .isTrue();
        release.countDown();
        first.join(30_000);
        second.join(30_000);

        assertThat(endedOnReturnFirst.get()).isTrue();
        assertThat(endedOnReturnSecond.get()).isTrue();
        Thread late = Thread.ofPlatform().start(module::stopping);
        late.join(30_000);
        assertThat(late.isAlive()).as("a call after the thread ended returns at once").isFalse();
    }

    // Pins: MAIL-MODULE-8, MAIL-SENDER-12
    @Test
    void anInterruptDuringStoppingDoesNotCutTheWaitShortAndIsRestoredOnReturn() throws Exception {
        KekropMail.enqueue(message());
        blockInFlight = true;
        module.started();
        assertThat(entered.await(30, TimeUnit.SECONDS)).isTrue();
        MailSender running = createdSender.get();
        AtomicReference<Boolean> endedOnReturn = new AtomicReference<>();
        AtomicReference<Boolean> interruptedOnReturn = new AtomicReference<>();
        Thread stopper =
                Thread.ofPlatform()
                        .start(() -> {
                            module.stopping();
                            endedOnReturn.set(running.threadEnded());
                            interruptedOnReturn.set(Thread.currentThread().isInterrupted());
                        });

        stopper.interrupt();
        stopper.join(200);
        assertThat(stopper.isAlive()).as("the interrupt does not end the wait").isTrue();
        release.countDown();
        stopper.join(30_000);

        assertThat(stopper.isAlive()).isFalse();
        assertThat(endedOnReturn.get()).isTrue();
        assertThat(interruptedOnReturn.get()).as("the interrupt status is restored").isTrue();
    }
}
