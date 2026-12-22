package org.kekrop.mail;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.kekrop.database.core.KekropDatabase;
import org.kekrop.database.core.raw.KekropRow;
import org.kekrop.database.testkit.KekropDatabaseExtension;
import org.kekrop.mail.config.KekropMailSettings;
import org.kekrop.mail.config.SmtpSecurity;
import org.kekrop.mail.smtp.BatchConnector;
import org.kekrop.mail.smtp.MailOutcome;
import org.kekrop.mail.smtp.OutcomeKind;
import org.kekrop.mail.smtp.OutgoingMail;
import org.kekrop.mail.smtp.SmtpBatchResult;
import org.kekrop.metrics.KekropMetrics;

/**
 * The background sender against a real PostgreSQL (through the published testkit fixture) and a fake
 * connector: claim, lease, outcomes, back-off, pause, expiry, body erase, stopping, logging and metrics.
 * Time is a test clock, so no test sleeps for a back-off.
 */
class MailSenderIT {

    private static final String DATABASE_NAME = "mail-sender-it";
    private static final String PREFIX = "app_";
    private static final String OUTBOX = PREFIX + "mail_outbox";
    private static final String RECIPIENT = "user@example.org";
    private static final String SUBJECT = "secret-subject";
    private static final String BODY = "secret-body";

    @RegisterExtension
    static final KekropDatabaseExtension DATABASE =
            KekropDatabaseExtension.builder()
                    .jdbcUrlVariable("KEKROP_IT_JDBC_URL")
                    .userVariable("KEKROP_IT_DB_USER")
                    .passwordVariable("KEKROP_IT_DB_PASSWORD")
                    .databaseName(DATABASE_NAME)
                    .tableNamePrefix(PREFIX)
                    .build();

    private final FakeConnector connector = new FakeConnector();
    private final List<String> logs = new CopyOnWriteArrayList<>();
    private TestClock clock;

    @BeforeEach
    void startMailState() {
        // Created after the fixture has reset the schema (its callbacks run first), and well ahead
        // of the real
        // time the enqueues stamp, so every row enqueued by a test is due on the test clock.
        clock = new TestClock(Instant.now().plusSeconds(30));
        MailTestBootstrap.start(settings(10, 300, 60, 3600, false));
    }

    @AfterEach
    void stopMailState() {
        MailTestBootstrap.stop();
    }

    // ---- fixtures ----

    private static KekropMailSettings settings(
            int batchSize, int leaseSeconds, int initialDelay, int maxDelay, boolean keepBody) {
        return new KekropMailSettings(
                "smtp.example.org",
                587,
                SmtpSecurity.STARTTLS,
                "",
                "",
                30,
                "noreply@example.org",
                "",
                DATABASE_NAME,
                KekropMailSettings.DEFAULT_MAX_BODY_SIZE,
                keepBody,
                1,
                batchSize,
                leaseSeconds,
                initialDelay,
                maxDelay);
    }

    private MailSender sender(KekropDatabase database, KekropMailSettings settings) {
        MailSender sender = new MailSender(settings, database, connector, clock, logs::add);
        // Construction leaves the process-wide gauges alone (MAIL-METRICS-4), so each test resets
        // them itself.
        sender.resetGauges();
        return sender;
    }

    private MailSender sender(KekropDatabase database) {
        return sender(database, settings(10, 300, 60, 3600, false));
    }

    private static long enqueue(KekropDatabase database, Instant expiresAt) {
        KekropMail.enqueue(
                KekropMailMessage.builder()
                        .to(RECIPIENT)
                        .subject(SUBJECT)
                        .text(BODY)
                        .html("<p>" + BODY + "</p>")
                        .header("X-Token-Id", "t-1")
                        .expiresAt(expiresAt)
                        .build());
        return Objects.requireNonNull(
                database.query("select max(id) as id from " + OUTBOX).getFirst().getLong("id"),
                "the outbox row id");
    }

    /**
     * Polls the condition on the calling thread every {@code pollMillis} until it holds or the timeout passes. A
     * timeout is not an error here: the caller's assertions report what is still wrong.
     */
    // Polling is inherent: the sender thread is private and a row reaching SENT has no event to
    // wait on.
    @SuppressWarnings("BusyWait")
    private static void pollUntil(BooleanSupplier condition, long pollMillis, long timeoutSeconds)
            throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(timeoutSeconds);
        while (!condition.getAsBoolean() && System.nanoTime() < deadline) {
            Thread.sleep(pollMillis);
        }
    }

    private static long enqueue(KekropDatabase database) {
        return enqueue(database, null);
    }

    private static KekropRow row(KekropDatabase database, long id) {
        return database.query("select * from " + OUTBOX + " where id = ?", id).getFirst();
    }

    private static Instant micros(Instant instant) {
        return instant.truncatedTo(ChronoUnit.MICROS);
    }

    private static SmtpBatchResult allSent(List<OutgoingMail> batch) {
        return new SmtpBatchResult(
                batch.stream()
                        .map(m -> new MailOutcome(m.rowId(), OutcomeKind.SENT, null))
                        .toList(),
                null);
    }

    private static SmtpBatchResult serverFailure() {
        return new SmtpBatchResult(List.of(), "421 4.3.2 relay is down");
    }

    /** The value of the first sample of {@code name} (optionally with a label fragment) in a scrape, or 0. */
    private static double sample(String name, String labelFragment) {
        for (String line : KekropMetrics.scrape().split("\n")) {
            if (line.startsWith(name + " ") || line.startsWith(name + "{")) {
                if (labelFragment == null || line.contains(labelFragment)) {
                    return Double.parseDouble(line.substring(line.lastIndexOf(' ') + 1));
                }
            }
        }
        return 0;
    }

    private static double messages(String outcome) {
        return sample("mail_messages_total", "outcome=\"" + outcome + "\"");
    }

    private static double sendTimerCount() {
        return sample("mail_smtp_send_seconds_count", null);
    }

    // ---- claim ----

    // Pins: MAIL-SENDER-3
    @Test
    void aRowLockedByAnotherClaimerIsSkippedNotWaitedFor(KekropDatabase database) throws Exception {
        long locked = enqueue(database);
        long free1 = enqueue(database);
        long free2 = enqueue(database);
        CountDownLatch holding = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        Thread holder =
                Thread.ofPlatform()
                        .start(() ->
                                database.transaction(() -> {
                                    database.query(
                                            "select id from " + OUTBOX + " where id = ? for update",
                                            locked);
                                    holding.countDown();
                                    await(release);
                                }));
        try {
            assertThat(holding.await(30, TimeUnit.SECONDS)).isTrue();

            List<MailSender.Claimed> claimed = sender(database).claim();

            assertThat(claimed).extracting(MailSender.Claimed::id).containsExactly(free1, free2);
        } finally {
            release.countDown();
            holder.join();
        }
        assertThat(sender(database).claim())
                .extracting(MailSender.Claimed::id)
                .containsExactly(locked);
    }

    // Pins: MAIL-SENDER-3
    @Test
    void concurrentClaimersNeverTakeTheSameRow(KekropDatabase database) throws Exception {
        for (int i = 0; i < 40; i++) {
            enqueue(database);
        }
        KekropMailSettings small = settings(7, 300, 60, 3600, false);
        Set<Long> seen = ConcurrentHashMap.newKeySet();
        List<Long> duplicates = Collections.synchronizedList(new ArrayList<>());
        CountDownLatch go = new CountDownLatch(1);
        List<Thread> claimers = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            MailSender claimer = sender(database, small);
            claimers.add(
                    Thread.ofPlatform()
                            .start(() -> {
                                await(go);
                                List<MailSender.Claimed> taken;
                                while (!(taken = claimer.claim()).isEmpty()) {
                                    for (MailSender.Claimed row : taken) {
                                        if (!seen.add(row.id())) {
                                            duplicates.add(row.id());
                                        }
                                    }
                                }
                            }));
        }
        go.countDown();
        for (Thread claimer : claimers) {
            claimer.join();
        }

        assertThat(duplicates).isEmpty();
        assertThat(seen).hasSize(40);
    }

    // Pins: MAIL-SENDER-4
    @Test
    void aClaimMovesTheRowToSendingWithALeaseAndTouchesNothingElse(KekropDatabase database) {
        long id = enqueue(database);
        KekropRow before = row(database, id);

        List<MailSender.Claimed> claimed = sender(database).claim();

        assertThat(claimed).hasSize(1);
        KekropRow after = row(database, id);
        assertThat(after.getString("status")).isEqualTo("SENDING");
        assertThat(after.getInstant("lease_expires_at"))
                .isEqualTo(micros(clock.instant().plusSeconds(300)));
        assertThat(after.getInteger("attempt_count")).isZero();
        assertThat(after.getInstant("next_attempt_at"))
                .isEqualTo(before.getInstant("next_attempt_at"));
        assertThat(after.getString("last_error")).isNull();
        assertThat(after.getString("text_body")).isEqualTo(BODY);
    }

    // Pins: MAIL-SENDER-3, MAIL-SENDER-15
    @Test
    void aSendingRowBecomesClaimableOnlyOnceItsLeaseHasExpired(KekropDatabase database) {
        long id = enqueue(database);
        MailSender sender = sender(database);
        assertThat(sender.claim()).hasSize(1);

        assertThat(sender.claim()).as("lease still running").isEmpty();
        clock.advance(299);
        assertThat(sender.claim()).as("one second of lease left").isEmpty();
        clock.advance(2);
        List<MailSender.Claimed> reclaimed = sender.claim();

        assertThat(reclaimed).extracting(MailSender.Claimed::id).containsExactly(id);
        assertThat(row(database, id).getInstant("lease_expires_at"))
                .isEqualTo(micros(clock.instant().plusSeconds(300)));
    }

    // Pins: MAIL-SENDER-3
    @Test
    void aPendingRowWhoseNextAttemptTimeHasNotComeIsNotClaimed(KekropDatabase database) {
        long id = enqueue(database);
        database.execute(
                "update " + OUTBOX + " set next_attempt_at = ? where id = ?",
                clock.instant().plusSeconds(100).atOffset(ZoneOffset.UTC),
                id);
        MailSender sender = sender(database);

        assertThat(sender.claim()).isEmpty();
        clock.advance(101);
        assertThat(sender.claim()).hasSize(1);
    }

    // Pins: MAIL-SENDER-3
    @Test
    void aClaimTakesAtMostTheBatchSizeInRowIdOrder(KekropDatabase database) {
        long first = enqueue(database);
        long second = enqueue(database);
        enqueue(database);

        List<MailSender.Claimed> claimed =
                sender(database, settings(2, 300, 60, 3600, false)).claim();

        assertThat(claimed).extracting(MailSender.Claimed::id).containsExactly(first, second);
    }

    // ---- outcomes ----

    // Pins: MAIL-SENDER-5, MAIL-SENDER-6, MAIL-SENDER-11, MAIL-METRICS-1, MAIL-METRICS-2
    @Test
    void anAcceptedMessageMovesToSentAndItsBodyIsErased(KekropDatabase database) {
        long id = enqueue(database);
        double sentBefore = messages("sent");
        double timerBefore = sendTimerCount();

        sender(database).processDueQueue();

        KekropRow row = row(database, id);
        assertThat(row.getString("status")).isEqualTo("SENT");
        assertThat(row.getInstant("lease_expires_at")).isNull();
        assertThat(row.getInteger("attempt_count")).isEqualTo(1);
        assertThat(row.getString("last_error")).isNull();
        assertThat(row.getString("text_body")).isNull();
        assertThat(row.getString("html_body")).isNull();
        assertThat(row.getString("headers")).isNull();
        assertThat(row.getString("recipient")).isEqualTo(RECIPIENT);
        assertThat(row.getString("subject")).isEqualTo(SUBJECT);
        assertThat(messages("sent") - sentBefore).isEqualTo(1);
        assertThat(sendTimerCount() - timerBefore).isEqualTo(1);
    }

    // Pins: MAIL-SENDER-11, MAIL-OUTBOX-4
    @Test
    void keepBodyLeavesTheTextHtmlAndHeadersInATerminalRow(KekropDatabase database) {
        long id = enqueue(database);

        sender(database, settings(10, 300, 60, 3600, true)).processDueQueue();

        KekropRow row = row(database, id);
        assertThat(row.getString("status")).isEqualTo("SENT");
        assertThat(row.getString("text_body")).isEqualTo(BODY);
        assertThat(row.getString("html_body")).isEqualTo("<p>" + BODY + "</p>");
        assertThat(MailHeaders.decode(row.getString("headers"))).containsEntry("X-Token-Id", "t-1");
    }

    // Pins: MAIL-SENDER-7, MAIL-BACKOFF-2, MAIL-BACKOFF-1, MAIL-METRICS-1
    @Test
    void aTemporaryFailureReturnsTheRowToPendingWithItsOwnGrowingBackOffUpToTheCap(
            KekropDatabase database) {
        long id = enqueue(database);
        long other = enqueue(database);
        KekropMailSettings settings = settings(10, 300, 100, 250, false);
        MailSender sender = sender(database, settings);
        connector.script =
                batch ->
                        new SmtpBatchResult(
                                batch.stream()
                                        .map(m ->
                                                m.rowId() == id
                                                        ? new MailOutcome(
                                                                id,
                                                                OutcomeKind.TEMPORARY,
                                                                "450 4.2.1 mailbox busy")
                                                        : new MailOutcome(
                                                                m.rowId(), OutcomeKind.SENT, null))
                                        .toList(),
                                null);
        double retryBefore = messages("retry");

        long[] expectedDelays = {100, 200, 250, 250};
        for (int attempt = 1; attempt <= expectedDelays.length; attempt++) {
            Instant failedAt = clock.instant();
            sender.processDueQueue();

            KekropRow row = row(database, id);
            assertThat(row.getString("status")).isEqualTo("PENDING");
            assertThat(row.getInstant("lease_expires_at")).isNull();
            assertThat(row.getInteger("attempt_count")).isEqualTo(attempt);
            assertThat(row.getString("last_error")).isEqualTo("450 4.2.1 mailbox busy");
            assertThat(row.getInstant("next_attempt_at"))
                    .isEqualTo(micros(failedAt.plusSeconds(expectedDelays[attempt - 1])));
            assertThat(row.getString("text_body"))
                    .as("a retried row keeps its body")
                    .isEqualTo(BODY);
            clock.advance(expectedDelays[attempt - 1] - 1);
            sender.processDueQueue();
            assertThat(row(database, id).getInteger("attempt_count"))
                    .as("not yet due")
                    .isEqualTo(attempt);
            clock.advance(1);
        }

        assertThat(row(database, other).getString("status"))
                .as("the rest of the batch is unaffected")
                .isEqualTo("SENT");
        assertThat(messages("retry") - retryBefore).isEqualTo(4);
    }

    // Pins: MAIL-SENDER-8, MAIL-SENDER-11, MAIL-METRICS-1
    @Test
    void aPermanentFailureMovesToFailedWithTheReplyAndIsNeverRetried(KekropDatabase database) {
        long id = enqueue(database);
        connector.script =
                batch ->
                        new SmtpBatchResult(
                                List.of(
                                        new MailOutcome(
                                                id,
                                                OutcomeKind.PERMANENT,
                                                "550 5.1.1 no such user")),
                                null);
        double failedBefore = messages("failed");

        sender(database).processDueQueue();
        clock.advance(100_000);
        sender(database).processDueQueue();

        KekropRow row = row(database, id);
        assertThat(row.getString("status")).isEqualTo("FAILED");
        assertThat(row.getInteger("attempt_count")).isEqualTo(1);
        assertThat(row.getString("last_error")).isEqualTo("550 5.1.1 no such user");
        assertThat(row.getString("text_body")).isNull();
        assertThat(connector.batches).hasSize(1);
        assertThat(messages("failed") - failedBefore).isEqualTo(1);
    }

    // Pins: MAIL-SENDER-9, MAIL-SENDER-11, MAIL-METRICS-1, MAIL-METRICS-2
    @Test
    void aMessagePastItsExpiryBecomesExpiredWithoutBeingSent(KekropDatabase database) {
        long id = enqueue(database, Instant.now());
        double expiredBefore = messages("expired");
        double timerBefore = sendTimerCount();

        sender(database).processDueQueue();

        KekropRow row = row(database, id);
        assertThat(row.getString("status")).isEqualTo("EXPIRED");
        assertThat(row.getInstant("lease_expires_at")).isNull();
        assertThat(row.getInteger("attempt_count")).isZero();
        assertThat(row.getString("last_error")).isNull();
        assertThat(row.getString("text_body")).isNull();
        assertThat(connector.batches).isEmpty();
        assertThat(messages("expired") - expiredBefore).isEqualTo(1);
        assertThat(sendTimerCount())
                .as("a batch whose rows all expired records no duration")
                .isEqualTo(timerBefore);
    }

    // Pins: MAIL-SENDER-9
    @Test
    void aRetryPastItsExpiryExpiresToo(KekropDatabase database) {
        long id = enqueue(database, clock.instant().plusSeconds(150));
        connector.script =
                batch ->
                        new SmtpBatchResult(
                                List.of(
                                        new MailOutcome(
                                                id, OutcomeKind.TEMPORARY, "450 try later")),
                                null);
        MailSender sender = sender(database);
        sender.processDueQueue();
        assertThat(row(database, id).getString("status")).isEqualTo("PENDING");

        clock.advance(200);
        sender.processDueQueue();

        assertThat(row(database, id).getString("status")).isEqualTo("EXPIRED");
        assertThat(row(database, id).getInteger("attempt_count")).isEqualTo(1);
        assertThat(connector.batches).hasSize(1);
    }

    // Pins: MAIL-SENDER-9
    @Test
    void aMessageWithoutExpiryNeverExpires(KekropDatabase database) {
        long id = enqueue(database);
        clock.advance(10L * 365 * 24 * 3600);

        sender(database).processDueQueue();

        assertThat(row(database, id).getString("status")).isEqualTo("SENT");
    }

    // Pins: MAIL-CONNECTOR-5
    @Test
    void aStoredRowThatNoLongerBuildsFailsPermanentlyNamedByExceptionClassOnly(
            KekropDatabase database) {
        long id = enqueue(database);
        MailTestBootstrap.start(
                new KekropMailSettings(
                        "smtp.example.org",
                        587,
                        SmtpSecurity.STARTTLS,
                        "",
                        "",
                        30,
                        "noreply@example.org",
                        "",
                        DATABASE_NAME,
                        5,
                        false,
                        1,
                        10,
                        300,
                        60,
                        3600));

        sender(database).processDueQueue();

        KekropRow row = row(database, id);
        assertThat(row.getString("status")).isEqualTo("FAILED");
        assertThat(row.getString("last_error")).isEqualTo("java.lang.IllegalArgumentException");
        assertThat(connector.batches).isEmpty();
    }

    // ---- server failure, pause, relay state ----

    // Pins: MAIL-SENDER-10, MAIL-BACKOFF-3, MAIL-METRICS-4
    @Test
    void aServerFailureLeavesTheUnsentRowsUntouchedAndPausesTheWholeSenderWithGrowingDelays(
            KekropDatabase database) {
        long sent = enqueue(database);
        long unsent1 = enqueue(database);
        long unsent2 = enqueue(database);
        Instant nextBefore1 = row(database, unsent1).getInstant("next_attempt_at");
        Instant nextBefore2 = row(database, unsent2).getInstant("next_attempt_at");
        MailSender sender = sender(database);
        connector.script =
                batch ->
                        new SmtpBatchResult(
                                List.of(new MailOutcome(sent, OutcomeKind.SENT, null)),
                                "421 4.3.2 relay is down");
        double retryBefore = messages("retry");
        double failedBefore = messages("failed");

        sender.cycle();

        assertThat(row(database, sent).getString("status")).isEqualTo("SENT");
        for (long id : new long[] {unsent1, unsent2}) {
            KekropRow row = row(database, id);
            assertThat(row.getString("status")).isEqualTo("PENDING");
            assertThat(row.getInstant("lease_expires_at")).isNull();
            assertThat(row.getInteger("attempt_count")).isZero();
            assertThat(row.getString("last_error")).isNull();
            assertThat(row.getInstant("next_attempt_at"))
                    .isEqualTo(id == unsent1 ? nextBefore1 : nextBefore2);
            assertThat(row.getString("text_body"))
                    .as("a returned row is never erased")
                    .isEqualTo(BODY);
        }
        assertThat(messages("retry"))
                .as("a server failure counts no message")
                .isEqualTo(retryBefore);
        assertThat(messages("failed")).isEqualTo(failedBefore);
        assertThat(sample("mail_server_up", null)).isZero();
        connector.script = batch -> serverFailure();

        // First pause is 60 seconds.
        clock.advance(59);
        sender.cycle();
        assertThat(connector.batches).hasSize(1);
        clock.advance(2);
        sender.cycle();
        assertThat(connector.batches).hasSize(2);
        // Second pause is 120 seconds.
        clock.advance(119);
        sender.cycle();
        assertThat(connector.batches).hasSize(2);
        clock.advance(2);
        sender.cycle();
        assertThat(connector.batches).hasSize(3);
        assertThat(row(database, unsent1).getInteger("attempt_count")).isZero();

        // A batch that gets through ends the pause series and the next failure starts at 60 again.
        connector.script = MailSenderIT::allSent;
        clock.advance(241);
        sender.cycle();
        assertThat(sample("mail_server_up", null)).isEqualTo(1);
        long next = enqueue(database);
        connector.script = batch -> serverFailure();
        sender.cycle();
        assertThat(row(database, next).getString("status")).isEqualTo("PENDING");
        int calls = connector.batches.size();
        clock.advance(61);
        sender.cycle();
        assertThat(connector.batches).hasSize(calls + 1);
    }

    // Pins: MAIL-LOGGING-1
    @Test
    void theRelayDownAndUpLinesAreLoggedOnceEachAcrossRepeatedFailingPolls(
            KekropDatabase database) {
        enqueue(database);
        MailSender sender = sender(database);
        connector.script = batch -> serverFailure();

        for (int i = 0; i < 3; i++) {
            sender.cycle();
            clock.advance(4000);
        }
        assertThat(logs).filteredOn(line -> line.contains("unavailable")).hasSize(1);
        assertThat(logs)
                .filteredOn(line -> line.contains("unavailable"))
                .allMatch(line -> line.contains("60 seconds"));
        assertThat(logs).noneMatch(line -> line.contains("available again"));

        connector.script = MailSenderIT::allSent;
        sender.cycle();
        enqueue(database);
        sender.cycle();

        assertThat(logs).filteredOn(line -> line.contains("available again")).hasSize(1);
        assertThat(logs).filteredOn(line -> line.contains("unavailable")).hasSize(1);
    }

    // Pins: MAIL-LOGGING-2, MAIL-LOGGING-3
    @Test
    void aMessageLineCarriesIdStatusAndReplyCodeOnlyAndNoLineHoldsPersonalData(
            KekropDatabase database) {
        long id = enqueue(database);
        long okId = enqueue(database);
        String reply = "450 4.2.1 <" + RECIPIENT + "> mailbox busy";
        connector.script =
                batch ->
                        new SmtpBatchResult(
                                List.of(
                                        new MailOutcome(id, OutcomeKind.TEMPORARY, reply),
                                        new MailOutcome(okId, OutcomeKind.SENT, null)),
                                null);

        sender(database).processDueQueue();

        assertThat(logs)
                .anyMatch(line ->
                        line.contains("row " + id)
                                && line.contains("PENDING")
                                && line.contains("reply code 450"));
        assertThat(logs).anyMatch(line -> line.contains("row " + okId) && line.contains("SENT"));
        assertThat(logs).noneMatch(line -> line.contains("mailbox busy"));
        assertThat(logs)
                .noneMatch(line ->
                        line.contains(RECIPIENT) || line.contains(SUBJECT) || line.contains(BODY));
    }

    // Pins: MAIL-LOGGING-2
    @Test
    void aReleaseAfterAServerFailureLogsNoMessageLine(KekropDatabase database) {
        enqueue(database);
        connector.script = batch -> serverFailure();

        sender(database).processDueQueue();

        assertThat(logs).noneMatch(line -> line.startsWith("Mail row"));
    }

    // ---- gauges ----

    // Pins: MAIL-METRICS-3, MAIL-METRICS-4
    @Test
    void theGaugesAreRefreshedByEachPollAlsoWhilePausedAndReadZeroBeforeTheFirstRefresh(
            KekropDatabase database) {
        MailSender sender = sender(database);
        assertThat(sample("mail_outbox_pending", null)).isZero();
        assertThat(sample("mail_outbox_oldest_age", null)).isZero();
        assertThat(sample("mail_server_up", null)).isEqualTo(1);
        enqueue(database);
        enqueue(database);
        connector.script = batch -> serverFailure();
        clock.advance(100);

        sender.cycle();

        assertThat(sample("mail_outbox_pending", null)).isEqualTo(2);
        assertThat(sample("mail_outbox_oldest_age", null)).isBetween(120.0, 200.0);
        assertThat(sample("mail_server_up", null)).isZero();

        // Paused: the connector is not called again, the gauges still follow the table.
        enqueue(database);
        sender.cycle();
        assertThat(connector.batches).hasSize(1);
        assertThat(sample("mail_outbox_pending", null)).isEqualTo(3);

        database.execute("delete from " + OUTBOX);
        sender.cycle();
        assertThat(sample("mail_outbox_pending", null)).isZero();
        assertThat(sample("mail_outbox_oldest_age", null)).isZero();
        assertThat(sample("mail_server_up", null))
                .as("an empty queue does not bring the relay back")
                .isZero();
    }

    // Pins: MAIL-METRICS-2
    @Test
    void theTimerCountsAFailingBatchAndAnEmptyClaimRecordsNothing(KekropDatabase database) {
        MailSender sender = sender(database);
        double before = sendTimerCount();
        sender.cycle();
        assertThat(sendTimerCount()).isEqualTo(before);

        enqueue(database);
        connector.script = batch -> serverFailure();
        sender.cycle();

        assertThat(sendTimerCount() - before).isEqualTo(1);
    }

    // ---- failures of the cycle ----

    // Pins: MAIL-SENDER-13, MAIL-LOGGING-4
    @Test
    void aDatabaseFailureEndsTheCycleWithOneClassOnlyLineAndDoesNotPause(KekropDatabase database) {
        MailSender sender = sender(database);
        database.execute("drop table " + OUTBOX);

        sender.cycle();

        assertThat(logs).hasSize(1);
        assertThat(logs.getFirst())
                .contains("gauge refresh")
                .contains("KekropDatabaseException")
                .doesNotContain(OUTBOX)
                .doesNotContain("relation");
        assertThat(connector.batches).isEmpty();
        assertThat(sample("mail_server_up", null))
                .as("no pause, no relay state change")
                .isEqualTo(1);
    }

    // Pins: MAIL-SENDER-13, MAIL-LOGGING-4
    @Test
    void aRuntimeExceptionInTheCycleReturnsTheClaimedRowsAndLogsOneClassOnlyLine(
            KekropDatabase database) {
        long id = enqueue(database);
        long other = enqueue(database);
        MailSender sender = sender(database);
        connector.script =
                batch -> {
                    throw new IllegalStateException("boom " + RECIPIENT + " " + SUBJECT);
                };
        double sentBefore = messages("sent");
        double retryBefore = messages("retry");

        sender.cycle();

        for (long rowId : new long[] {id, other}) {
            KekropRow row = row(database, rowId);
            assertThat(row.getString("status")).isEqualTo("PENDING");
            assertThat(row.getInstant("lease_expires_at")).isNull();
            assertThat(row.getInteger("attempt_count")).isZero();
            assertThat(row.getString("last_error")).isNull();
            assertThat(row.getString("text_body")).isEqualTo(BODY);
        }
        assertThat(logs).hasSize(1);
        assertThat(logs.getFirst())
                .contains("send and write-back")
                .contains("java.lang.IllegalStateException")
                .doesNotContain(RECIPIENT)
                .doesNotContain(SUBJECT);
        assertThat(messages("sent")).isEqualTo(sentBefore);
        assertThat(messages("retry")).isEqualTo(retryBefore);
        assertThat(sample("mail_server_up", null))
                .as("no pause, no relay state change")
                .isEqualTo(1);

        connector.script = MailSenderIT::allSent;
        sender.cycle();
        assertThat(row(database, id).getString("status"))
                .as("the next cycle runs at once, no pause")
                .isEqualTo("SENT");
    }

    // Pins: MAIL-SENDER-13, MAIL-SENDER-17
    @Test
    void theReturnAfterARuntimeExceptionIsFencedByTheLease(KekropDatabase database) {
        long id = enqueue(database);
        MailSender slow = sender(database);
        List<MailSender.Claimed> slowClaim = slow.claim();
        clock.advance(301);
        sender(database).claim();
        connector.script =
                batch -> {
                    throw new IllegalStateException("boom");
                };

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> slow.process(slowClaim))
                .isInstanceOf(IllegalStateException.class);

        assertThat(row(database, id).getString("status"))
                .as("the other claimer keeps the row")
                .isEqualTo("SENDING");
    }

    // Pins: MAIL-SENDER-13
    @Test
    void theSenderThreadSurvivesARuntimeExceptionAndSendsOnTheNextPoll(KekropDatabase database)
            throws Exception {
        long id = enqueue(database);
        MailSender sender =
                new MailSender(
                        settings(10, 300, 60, 3600, false),
                        database,
                        connector,
                        Clock.systemUTC(),
                        logs::add);
        java.util.concurrent.atomic.AtomicInteger calls =
                new java.util.concurrent.atomic.AtomicInteger();
        connector.script =
                batch -> {
                    if (calls.incrementAndGet() == 1) {
                        throw new IllegalStateException("boom");
                    }
                    return allSent(batch);
                };

        sender.start();
        try {
            pollUntil(() -> "SENT".equals(row(database, id).getString("status")), 100, 30);

            assertThat(row(database, id).getString("status")).isEqualTo("SENT");
            assertThat(sender.isRunning()).isTrue();
            assertThat(logs).filteredOn(line -> line.contains("IllegalStateException")).hasSize(1);
        } finally {
            sender.stop();
        }
    }

    // Pins: MAIL-SENDER-18, MAIL-LOGGING-4, MAIL-MODULE-6
    @Test
    void anErrorEndsTheSenderThreadLogsItsClassOnlyAndLeavesTheRowSendingUntilItsLease(
            KekropDatabase database) throws Exception {
        long id = enqueue(database);
        CountDownLatch logged = new CountDownLatch(1);
        MailSender sender =
                new MailSender(
                        settings(10, 300, 60, 3600, false),
                        database,
                        connector,
                        Clock.systemUTC(),
                        line -> {
                            logs.add(line);
                            logged.countDown();
                        });
        connector.script =
                batch -> {
                    throw new AssertionError("fatal " + RECIPIENT);
                };

        sender.start();
        // The sender logs the failure as it dies; isRunning() may lag that line by a moment.
        assertThat(logged.await(30, TimeUnit.SECONDS)).isTrue();
        pollUntil(() -> !sender.isRunning(), 20, 5);

        assertThat(sender.isRunning()).isFalse();
        assertThat(logs).hasSize(1);
        assertThat(logs.getFirst())
                .contains("java.lang.AssertionError")
                .doesNotContain(RECIPIENT)
                .doesNotContain("fatal");
        assertThat(row(database, id).getString("status")).isEqualTo("SENDING");
        assertThat(row(database, id).getInstant("lease_expires_at")).isNotNull();
        sender.stop();
        assertThat(connector.batches).as("the sender is not restarted").hasSize(1);
    }

    // Pins: MAIL-METRICS-4
    @Test
    void constructingASecondSenderLeavesTheGaugesOfTheRunningOneAlone(KekropDatabase database) {
        enqueue(database);
        MailSender running = sender(database);
        connector.script = batch -> serverFailure();
        running.cycle();
        assertThat(sample("mail_server_up", null)).isZero();
        assertThat(sample("mail_outbox_pending", null)).isEqualTo(1);

        new MailSender(settings(10, 300, 60, 3600, false), database, connector, clock, logs::add);

        assertThat(sample("mail_server_up", null))
                .as("a bare second sender does not report the relay up")
                .isZero();
        assertThat(sample("mail_outbox_pending", null)).isEqualTo(1);
    }

    // ---- lease guard ----

    // Pins: MAIL-SENDER-17
    @Test
    void aWriteBackAfterAnotherClaimerTookTheRowOverChangesNothing(KekropDatabase database) {
        long id = enqueue(database);
        MailSender slow = sender(database);
        List<MailSender.Claimed> slowClaim = slow.claim();
        clock.advance(301);
        MailSender fast = sender(database);
        List<MailSender.Claimed> fastClaim = fast.claim();
        assertThat(fastClaim).extracting(MailSender.Claimed::id).containsExactly(id);
        KekropRow takenOver = row(database, id);
        double sentBefore = messages("sent");
        double timerBefore = sendTimerCount();
        logs.clear();

        slow.process(slowClaim);

        KekropRow after = row(database, id);
        assertThat(after.getString("status")).isEqualTo("SENDING");
        assertThat(after.getInstant("lease_expires_at"))
                .isEqualTo(takenOver.getInstant("lease_expires_at"));
        assertThat(after.getInteger("attempt_count")).isZero();
        assertThat(after.getString("text_body")).isEqualTo(BODY);
        assertThat(messages("sent")).as("a dropped outcome moves no metric").isEqualTo(sentBefore);
        assertThat(logs).hasSize(1);
        assertThat(logs.getFirst()).contains("row " + id).contains("dropped");

        fast.process(fastClaim);

        assertThat(row(database, id).getString("status")).isEqualTo("SENT");
        assertThat(messages("sent") - sentBefore).isEqualTo(1);
        assertThat(sendTimerCount() - timerBefore).isEqualTo(2);
    }

    // Pins: MAIL-SENDER-17
    @Test
    void aReturnToPendingAfterAServerFailureIsAlsoGuardedByTheLease(KekropDatabase database) {
        long id = enqueue(database);
        MailSender slow = sender(database);
        List<MailSender.Claimed> slowClaim = slow.claim();
        clock.advance(301);
        sender(database).claim();
        connector.script = batch -> serverFailure();

        slow.process(slowClaim);

        assertThat(row(database, id).getString("status")).isEqualTo("SENDING");
    }

    // ---- stopping and the synchronous entry point ----

    // Pins: MAIL-SENDER-12
    @Test
    void claimedRowsNotYetHandedToTheConnectorGoBackToPendingWhenStoppingBegins(
            KekropDatabase database) {
        long id = enqueue(database);
        MailSender sender = sender(database);
        List<MailSender.Claimed> claimed = sender.claim();
        double timerBefore = sendTimerCount();

        sender.stop();
        sender.process(claimed);

        KekropRow row = row(database, id);
        assertThat(row.getString("status")).isEqualTo("PENDING");
        assertThat(row.getInstant("lease_expires_at")).isNull();
        assertThat(row.getInteger("attempt_count")).isZero();
        assertThat(row.getString("last_error")).isNull();
        assertThat(connector.batches).isEmpty();
        assertThat(sendTimerCount()).isEqualTo(timerBefore);
        assertThat(logs).noneMatch(line -> line.startsWith("Mail row"));
    }

    // Pins: MAIL-SENDER-1, MAIL-SENDER-2, MAIL-SENDER-5, MAIL-SENDER-12
    @Test
    void stoppingLetsTheBatchInFlightFinishWritesItsOutcomesAndTakesNoNewBatch(
            KekropDatabase database) throws Exception {
        long id = enqueue(database);
        // The thread polls on the system clock: the row is already due there as well.
        MailSender sender =
                new MailSender(
                        settings(10, 300, 60, 3600, false),
                        database,
                        connector,
                        Clock.systemUTC(),
                        logs::add);
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        connector.script =
                batch -> {
                    entered.countDown();
                    await(release);
                    return allSent(batch);
                };

        sender.start();
        assertThat(sender.isRunning()).isTrue();
        assertThat(entered.await(30, TimeUnit.SECONDS)).isTrue();
        // No transaction and no row lock is held while the connector runs: NOWAIT would fail on a
        // lock.
        assertThat(
                        database.query(
                                "select id from " + OUTBOX + " where id = ? for update nowait", id))
                .hasSize(1);
        assertThat(row(database, id).getString("status")).isEqualTo("SENDING");

        Thread stopper = Thread.ofPlatform().start(sender::stop);
        stopper.join(300);
        assertThat(stopper.isAlive()).as("stop waits for the batch in flight").isTrue();
        assertThat(sender.isRunning()).as("ready turns false as soon as stopping begins").isFalse();
        release.countDown();
        stopper.join(30_000);

        assertThat(stopper.isAlive()).isFalse();
        assertThat(row(database, id).getString("status")).isEqualTo("SENT");
        int calls = connector.batches.size();
        enqueue(database);
        Thread.sleep(1500);
        assertThat(connector.batches).as("no new batch after stopping").hasSize(calls);
    }

    // Pins: MAIL-SENDER-12
    @Test
    void stoppingReturnsTheRowsOfABatchThatEndedWithAServerFailureToPending(KekropDatabase database)
            throws Exception {
        long id = enqueue(database);
        MailSender sender =
                new MailSender(
                        settings(10, 300, 60, 3600, false),
                        database,
                        connector,
                        Clock.systemUTC(),
                        logs::add);
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        connector.script =
                batch -> {
                    entered.countDown();
                    await(release);
                    return serverFailure();
                };
        sender.start();
        assertThat(entered.await(30, TimeUnit.SECONDS)).isTrue();
        Thread stopper = Thread.ofPlatform().start(sender::stop);

        release.countDown();
        stopper.join(30_000);

        KekropRow row = row(database, id);
        assertThat(row.getString("status")).isEqualTo("PENDING");
        assertThat(row.getInstant("lease_expires_at")).isNull();
        assertThat(row.getInteger("attempt_count")).isZero();
    }

    // Pins: MAIL-SENDER-14
    @Test
    void theSynchronousEntryPointRunsBatchesUntilNothingIsDueAndLeavesFutureRowsAlone(
            KekropDatabase database) {
        for (int i = 0; i < 25; i++) {
            enqueue(database);
        }
        long future = enqueue(database);
        database.execute(
                "update " + OUTBOX + " set next_attempt_at = ? where id = ?",
                clock.instant().plusSeconds(1000).atOffset(ZoneOffset.UTC),
                future);

        sender(database).processDueQueue();

        assertThat(connector.batches).extracting(List::size).containsExactly(10, 10, 5);
        assertThat(row(database, future).getString("status")).isEqualTo("PENDING");
        assertThat(
                        database.query(
                                        "select count(*) as n from "
                                                + OUTBOX
                                                + " where status = 'SENT'")
                                .getFirst()
                                .getLong("n"))
                .isEqualTo(25);
    }

    // Pins: MAIL-SENDER-14, MAIL-BACKOFF-3
    @Test
    void theSynchronousEntryPointStopsAtAServerFailureButIgnoresThePause(KekropDatabase database) {
        for (int i = 0; i < 3; i++) {
            enqueue(database);
        }
        MailSender sender = sender(database, settings(1, 300, 60, 3600, false));
        connector.script = batch -> serverFailure();

        sender.processDueQueue();
        assertThat(connector.batches).as("one batch, then the failure ends the pass").hasSize(1);
        connector.script = MailSenderIT::allSent;
        sender.processDueQueue();

        assertThat(connector.batches)
                .as("the pause of the background loop does not apply")
                .hasSize(4);
    }

    // ---- helpers ----

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(60, TimeUnit.SECONDS)) {
                throw new IllegalStateException("latch not released");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** A fake connector: records the row ids of every batch and answers with a script, all sent by default. */
    private static final class FakeConnector implements BatchConnector {
        final List<List<Long>> batches = new CopyOnWriteArrayList<>();
        volatile Function<List<OutgoingMail>, SmtpBatchResult> script = MailSenderIT::allSent;

        @Override
        public @NotNull SmtpBatchResult send(@NotNull List<OutgoingMail> batch) {
            batches.add(batch.stream().map(OutgoingMail::rowId).toList());
            return script.apply(batch);
        }
    }

    /** A clock the test moves by hand. */
    private static final class TestClock extends Clock {
        private final AtomicReference<Instant> now;

        TestClock(Instant start) {
            this.now = new AtomicReference<>(start);
        }

        void advance(long seconds) {
            now.updateAndGet(current -> current.plusSeconds(seconds));
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now.get();
        }
    }
}
