package org.kekrop.mail.testkit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.RepetitionInfo;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.kekrop.database.core.KekropDatabase;
import org.kekrop.database.testkit.KekropDatabaseExtension;
import org.kekrop.mail.KekropMail;
import org.kekrop.mail.KekropMailMessage;
import org.kekrop.mail.smtp.MailOutcome;
import org.kekrop.mail.smtp.OutcomeKind;
import org.kekrop.mail.smtp.OutgoingMail;
import org.kekrop.mail.smtp.SmtpBatchResult;

/**
 * The mail test kit used the way a consumer uses it: one static extension over the real test database, a
 * {@link TestMailbox} parameter, application code that enqueues. No in-memory substitute exists
 * (MAIL-TESTKIT-TESTING-1).
 */
class KekropMailExtensionIT {

    private static final String DATABASE_NAME = "mail-testkit-it";
    private static final String PREFIX = "app_";
    private static final String OUTBOX = PREFIX + "mail_outbox";

    // Pins: MAIL-TESTKIT-EXTENSION-1
    @RegisterExtension
    static final KekropMailExtension MAIL =
            KekropMailExtension.builder()
                    .database(
                            KekropDatabaseExtension.builder()
                                    .jdbcUrlVariable("KEKROP_IT_JDBC_URL")
                                    .userVariable("KEKROP_IT_DB_USER")
                                    .passwordVariable("KEKROP_IT_DB_PASSWORD")
                                    .databaseName(DATABASE_NAME)
                                    .tableNamePrefix(PREFIX)
                                    .build())
                    .build();

    private static final List<TestMailbox> SEEN = Collections.synchronizedList(new ArrayList<>());

    private TestMailbox beforeEachMailbox;

    // Pins: MAIL-TESTKIT-EXTENSION-2, MAIL-TESTKIT-EXTENSION-5
    @BeforeEach
    void enqueueWorksAndTheOutboxStartsEmpty(TestMailbox mailbox) {
        beforeEachMailbox = mailbox;
        SEEN.add(mailbox);
        assertThat(mailbox.queued()).isEmpty();
        assertThat(mailbox.delivered()).isEmpty();
        assertThat(statuses()).isEmpty();
    }

    @AfterAll
    static void theModuleIsShutDownAndEveryTestGotItsOwnMailbox() {
        // Pins: MAIL-TESTKIT-EXTENSION-2
        assertThatThrownBy(() -> KekropMail.enqueue(message("late@example.org", "late")))
                .isInstanceOf(IllegalStateException.class);
        // Pins: MAIL-TESTKIT-EXTENSION-5
        Set<TestMailbox> distinct = Collections.newSetFromMap(new IdentityHashMap<>());
        distinct.addAll(SEEN);
        assertThat(distinct).hasSameSizeAs(SEEN);
    }

    // Pins: MAIL-TESTKIT-MAILBOX-1, MAIL-TESTKIT-MAILBOX-2, MAIL-TESTKIT-EXTENSION-5
    @Test
    void anEnqueuedMessageShowsUpInQueuedWithEveryField(TestMailbox mailbox) {
        // Whole microseconds, which is what timestamptz stores, so the round trip is exact.
        Instant expiresAt = Instant.now().plusSeconds(3600).truncatedTo(ChronoUnit.MICROS);
        KekropMail.enqueue(
                KekropMailMessage.builder()
                        .to("user@example.org")
                        .subject("Welcome")
                        .text("plain body")
                        .html("<p>html body</p>")
                        .header("X-Token-Id", "t-1")
                        .header("X-Other", "ü-2")
                        .expiresAt(expiresAt)
                        .build());

        List<KekropMailMessage> queued = mailbox.queued();

        assertThat(mailbox).isSameAs(beforeEachMailbox);
        assertThat(queued).hasSize(1);
        KekropMailMessage message = queued.getFirst();
        assertThat(message.recipient()).isEqualTo("user@example.org");
        assertThat(message.subject()).isEqualTo("Welcome");
        assertThat(message.text()).isEqualTo("plain body");
        assertThat(message.html()).isEqualTo("<p>html body</p>");
        assertThat(message.headers())
                .containsExactly(Map.entry("X-Token-Id", "t-1"), Map.entry("X-Other", "ü-2"));
        assertThat(message.expiresAt()).isEqualTo(expiresAt);
        KekropMail.enqueue(message("b@example.org", "no expiry"));
        assertThat(mailbox.queued().get(1).expiresAt()).isNull();
    }

    // Pins: MAIL-TESTKIT-MAILBOX-2
    @Test
    void queuedKeepsTheOrderOfEnqueue(TestMailbox mailbox) {
        KekropMail.enqueue(message("a@example.org", "first"));
        KekropMail.enqueue(message("b@example.org", "second"));
        KekropMail.enqueue(message("c@example.org", "third"));

        assertThat(mailbox.queued())
                .extracting(KekropMailMessage::subject)
                .containsExactly("first", "second", "third");
    }

    // Pins: MAIL-TESTKIT-MAILBOX-1
    @Test
    void theListsAreSnapshotsAndCannotBeModified(TestMailbox mailbox) {
        KekropMail.enqueue(message("a@example.org", "first"));
        List<KekropMailMessage> before = mailbox.queued();
        KekropMail.enqueue(message("b@example.org", "second"));

        assertThat(before).hasSize(1);
        assertThatThrownBy(before::clear).isInstanceOf(UnsupportedOperationException.class);

        mailbox.deliverAll();
        List<KekropMailMessage> delivered = mailbox.delivered();
        assertThat(delivered).hasSize(2);
        assertThatThrownBy(delivered::clear).isInstanceOf(UnsupportedOperationException.class);
    }

    // Pins: MAIL-TESTKIT-MAILBOX-3, MAIL-TESTKIT-MAILBOX-4, MAIL-TESTKIT-CONNECTOR-1
    @Test
    void deliverAllCapturesTheMessagesInOrderAndMarksTheRowsSent(TestMailbox mailbox) {
        KekropMail.enqueue(message("a@example.org", "first"));
        KekropMail.enqueue(message("b@example.org", "second"));
        assertThat(mailbox.delivered()).isEmpty();

        mailbox.deliverAll();

        assertThat(mailbox.delivered())
                .extracting(KekropMailMessage::subject)
                .containsExactly("first", "second");
        assertThat(mailbox.queued()).isEmpty();
        assertThat(statuses()).containsExactly("SENT", "SENT");
    }

    // Pins: MAIL-TESTKIT-MAILBOX-4
    @Test
    void deliveredAccumulatesOverTheCallsOfOneTest(TestMailbox mailbox) {
        KekropMail.enqueue(message("a@example.org", "first"));
        mailbox.deliverAll();
        KekropMail.enqueue(message("b@example.org", "second"));
        mailbox.deliverAll();

        assertThat(mailbox.delivered())
                .extracting(KekropMailMessage::subject)
                .containsExactly("first", "second");
    }

    // Pins: MAIL-TESTKIT-MAILBOX-4
    // Reproduction of #753: the enqueue stamps next_attempt_at from Instant.now() unrounded,
    // PostgreSQL rounds it
    // to microseconds (possibly up), while the claim compares against the microsecond-truncated
    // clock. On a
    // coarse clock (Windows, ~0.5-1 ms ticks) a deliverAll() in the same tick as the enqueue then
    // misses the
    // row (observed 35 of 500 repetitions, about 7 percent), so a single run is flaky and many
    // repetitions are not.
    @RepeatedTest(300)
    void deliveredAccumulatesOverTheCallsOfOneTestRepeatedlyWithNoMissedRow(
            TestMailbox mailbox, RepetitionInfo repetition) {
        // Diagnostics for #1032: the instants are taken from the clock this test sees, around each
        // step, so a failure tells a clock that stepped back from a row that was never due or
        // never visible. They cost nothing and print nothing unless the assertion fails.
        Instant beforeFirstEnqueue = Instant.now();
        KekropMail.enqueue(message("a@example.org", "first"));
        Instant afterFirstEnqueue = Instant.now();
        mailbox.deliverAll();
        Instant afterFirstDeliver = Instant.now();
        Instant beforeSecondEnqueue = Instant.now();
        KekropMail.enqueue(message("b@example.org", "second"));
        Instant afterSecondEnqueue = Instant.now();
        mailbox.deliverAll();
        Instant afterSecondDeliver = Instant.now();
        Instant atDeliveredCall = Instant.now();

        assertThat(mailbox.delivered())
                .as(() ->
                        "repetition "
                                + repetition.getCurrentRepetition()
                                + " of "
                                + repetition.getTotalRepetitions()
                                + System.lineSeparator()
                                + "clock readings: first enqueue "
                                + beforeFirstEnqueue
                                + " .. "
                                + afterFirstEnqueue
                                + ", first deliverAll returned "
                                + afterFirstDeliver
                                + ", second enqueue "
                                + beforeSecondEnqueue
                                + " .. "
                                + afterSecondEnqueue
                                + ", second deliverAll returned "
                                + afterSecondDeliver
                                + ", delivered() called "
                                + atDeliveredCall
                                + System.lineSeparator()
                                + "outbox rows (id, status, next_attempt_at, lease_expires_at,"
                                + " attempt_count; database now()): "
                                + outboxState())
                .extracting(KekropMailMessage::subject)
                .containsExactly("first", "second");
    }

    /** The outbox as the database holds it, for a failure message; never throws itself. */
    private static String outboxState() {
        try {
            List<String> rows = new ArrayList<>();
            KekropDatabase.get(DATABASE_NAME)
                    .query(
                            "select id, status, next_attempt_at, lease_expires_at, attempt_count,"
                                    + " now() as db_now from "
                                    + OUTBOX
                                    + " order by id")
                    .forEach(row ->
                            rows.add(
                                    "("
                                            + row.getLong("id")
                                            + ", "
                                            + row.getString("status")
                                            + ", "
                                            + row.getInstant("next_attempt_at")
                                            + ", "
                                            + row.getInstant("lease_expires_at")
                                            + ", "
                                            + row.getInteger("attempt_count")
                                            + "; "
                                            + row.getInstant("db_now")
                                            + ")"));
            return rows.toString();
        } catch (RuntimeException e) {
            return "unreadable: " + e.getClass().getName();
        }
    }

    // Pins: MAIL-TESTKIT-MAILBOX-3
    @Test
    void deliverAllWithAnEmptyQueueDoesNothing(TestMailbox mailbox) {
        mailbox.deliverAll();

        assertThat(mailbox.delivered()).isEmpty();
    }

    // Pins: MAIL-TESTKIT-MAILBOX-3
    @Test
    void aRowPastItsExpiryBecomesExpiredAndIsNotCaptured(TestMailbox mailbox)
            throws InterruptedException {
        KekropMail.enqueue(
                KekropMailMessage.builder()
                        .to("a@example.org")
                        .subject("short-lived")
                        .text("body")
                        .expiresAt(Instant.now().plusMillis(200))
                        .build());
        Thread.sleep(400);

        mailbox.deliverAll();

        assertThat(mailbox.delivered()).isEmpty();
        assertThat(mailbox.queued()).isEmpty();
        assertThat(statuses()).containsExactly("EXPIRED");
    }

    // Pins: MAIL-TESTKIT-MAILBOX-2
    @Test
    void aRolledBackEnqueueShowsNothing(TestMailbox mailbox) {
        KekropDatabase database = KekropDatabase.get(DATABASE_NAME);

        assertThatThrownBy(() ->
                        database.transaction(() -> {
                            KekropMail.enqueue(message("a@example.org", "rolled back"));
                            throw new IllegalStateException("roll back");
                        }))
                .isInstanceOf(IllegalStateException.class);

        assertThat(mailbox.queued()).isEmpty();
        mailbox.deliverAll();
        assertThat(mailbox.delivered()).isEmpty();
    }

    // Pins: MAIL-TESTKIT-EXTENSION-3
    @Test
    void nothingIsDeliveredWithoutDeliverAll(TestMailbox mailbox) throws InterruptedException {
        KekropMail.enqueue(message("a@example.org", "waiting"));

        // A started sender claims in its very first cycle, so a second is long enough to show it is
        // absent.
        Thread.sleep(1500);

        assertThat(mailbox.delivered()).isEmpty();
        assertThat(mailbox.queued()).hasSize(1);
        assertThat(statuses()).containsExactly("PENDING");
    }

    // Pins: MAIL-TESTKIT-CONNECTOR-1
    @Test
    void theCapturingConnectorRecordsABatchInOrderAndReportsEveryMessageSent() {
        CapturingConnector connector = new CapturingConnector();
        List<OutgoingMail> batch =
                List.of(
                        new OutgoingMail(7, message("a@example.org", "first")),
                        new OutgoingMail(3, message("b@example.org", "second")));

        SmtpBatchResult result = connector.send(batch);

        assertThat(result.hasServerFailure()).isFalse();
        assertThat(result.outcomes())
                .extracting(MailOutcome::rowId, MailOutcome::kind)
                .containsExactly(tuple(7L, OutcomeKind.SENT), tuple(3L, OutcomeKind.SENT));
        assertThat(connector.captured())
                .extracting(KekropMailMessage::subject)
                .containsExactly("first", "second");
    }

    private static KekropMailMessage message(String to, String subject) {
        return KekropMailMessage.builder()
                .to(to)
                .subject(subject)
                .text("body of " + subject)
                .build();
    }

    private static List<String> statuses() {
        List<String> result = new ArrayList<>();
        KekropDatabase.get(DATABASE_NAME)
                .query("select status from " + OUTBOX + " order by id")
                .forEach(row -> result.add(row.getString("status")));
        return result;
    }
}
