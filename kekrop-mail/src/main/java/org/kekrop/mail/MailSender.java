package org.kekrop.mail;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.database.core.KekropDatabase;
import org.kekrop.database.core.raw.KekropRow;
import org.kekrop.logger.KekropLogger;
import org.kekrop.logger.LogLevel;
import org.kekrop.mail.config.KekropMailSettings;
import org.kekrop.mail.outbox.MailStatus;
import org.kekrop.mail.smtp.BatchConnector;
import org.kekrop.mail.smtp.MailOutcome;
import org.kekrop.mail.smtp.OutcomeKind;
import org.kekrop.mail.smtp.OutgoingMail;
import org.kekrop.mail.smtp.SmtpBatchResult;
import org.kekrop.metrics.KekropMetrics;
import org.kekrop.metrics.KekropTimer;

/**
 * The background sender of {@code kekrop-mail} (MAIL-SENDER-1 to MAIL-SENDER-18): claims due outbox rows
 * with {@code FOR UPDATE SKIP LOCKED}, sends them outside any transaction through a {@link BatchConnector},
 * and writes each outcome back, guarded by the lease the claim set (MAIL-SENDER-17).
 *
 * <p>Internal to the module: the lifecycle module starts and stops it, and the test kit drives
 * {@link #processDueQueue()}; it is not consumer-facing API (MAIL-SENDER-14).
 *
 * <p>All SQL is PostgreSQL SQL (only PostgreSQL is supported, MAIL-SENDER-3). Every instant comes from this
 * JVM's clock and is passed as a bind parameter, truncated to microseconds, which is what PostgreSQL stores,
 * so the lease value written at claim time compares equal when read back by the guard (MAIL-SENDER-16).
 */
public final class MailSender {

    private static final @NotNull KekropLogger LOG = KekropLogger.getLogger(MailSender.class);

    private static final @NotNull Pattern REPLY_CODE = Pattern.compile("^(\\d{3})(?:[ -]|$)");

    // The gauge values of the whole process (MAIL-METRICS-3, MAIL-METRICS-4). KekropMetrics keeps
    // the first
    // supplier registered under a name for the life of the JVM, so the suppliers read these static
    // fields and
    // every sender instance writes them; a scrape therefore never queries the database.
    private static volatile long pendingCount;
    private static volatile long oldestAgeSeconds;
    private static volatile int serverUp = 1;

    static {
        KekropMetrics.gauge("mail.outbox.pending", () -> pendingCount);
        KekropMetrics.gauge("mail.outbox.oldest.age", () -> oldestAgeSeconds);
        KekropMetrics.gauge("mail.server.up", () -> serverUp);
    }

    private final @NotNull KekropMailSettings settings;
    private final @NotNull KekropDatabase database;
    private final @NotNull BatchConnector connector;
    private final @NotNull Clock clock;
    private final @Nullable Consumer<String> logTap;
    private final @NotNull String table;
    private final @NotNull KekropTimer sendTimer = KekropMetrics.timer("mail.smtp.send");

    private final @NotNull CountDownLatch stopSignal = new CountDownLatch(1);
    private volatile boolean stopping;
    private volatile boolean running;
    private volatile @Nullable Thread thread;

    // The pause of the whole sender (MAIL-BACKOFF-3) and the relay state (MAIL-LOGGING-1).
    private volatile int failingBatches;
    private volatile @Nullable Instant pausedUntil;
    private volatile boolean relayDown;

    /**
     * Creates a sender for the given settings, database and connector.
     *
     * @param settings  the started module's settings, never {@code null}
     * @param database  the database named by {@code mail.database}, never {@code null}
     * @param connector the connector the batches go through, never {@code null}
     * @throws NullPointerException if an argument is {@code null}
     */
    public MailSender(
            @NotNull KekropMailSettings settings,
            @NotNull KekropDatabase database,
            @NotNull BatchConnector connector) {
        this(settings, database, connector, Clock.systemUTC(), null);
    }

    /** Test constructor: with its own clock, since back-off and expiry are about time, and a log tap. */
    MailSender(
            @NotNull KekropMailSettings settings,
            @NotNull KekropDatabase database,
            @NotNull BatchConnector connector,
            @NotNull Clock clock,
            @Nullable Consumer<String> logTap) {
        this.settings = Objects.requireNonNull(settings, "settings");
        this.database = Objects.requireNonNull(database, "database");
        this.connector = Objects.requireNonNull(connector, "connector");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.logTap = logTap;
        this.table = database.config().tableNamePrefix() + "mail_outbox";
    }

    /**
     * The relay counts as available when the sender starts (MAIL-METRICS-4); the other gauges read 0 until the
     * first refresh (MAIL-METRICS-3). Done by {@link #start()}, never by construction, so a second sender that
     * only runs {@link #processDueQueue()} cannot zero the gauges of the running one.
     */
    void resetGauges() {
        pendingCount = 0;
        oldestAgeSeconds = 0;
        serverUp = 1;
    }

    /**
     * Starts the poll loop on one virtual thread (MAIL-SENDER-1).
     *
     * @throws IllegalStateException if the sender was started before
     */
    public synchronized void start() {
        if (thread != null) {
            throw new IllegalStateException(
                    "The mail sender was started already; a sender runs once (MAIL-SENDER-1).");
        }
        resetGauges();
        running = true;
        thread = Thread.ofVirtual().name("kekrop-mail-sender").start(this::loop);
    }

    /**
     * Stops the poll loop and returns after its thread has ended (MAIL-SENDER-12): no new batch is claimed,
     * a batch in flight finishes and its outcomes are written, claimed rows without an outcome go back to
     * {@code PENDING}. Every call, also an overlapping one, returns only after the thread has ended; an
     * interrupt is remembered and restored on return. A no-op for a sender that was never started.
     */
    public void stop() {
        stopping = true;
        stopSignal.countDown();
        Thread started = thread;
        if (started == null) {
            return;
        }
        // An interrupt must not cut the wait short: returning with the thread alive would let the
        // shutdown pass
        // close the database under a running write-back. Keep joining, restore the interrupt status
        // at the end.
        boolean interrupted = false;
        while (started.isAlive()) {
            try {
                started.join();
            } catch (InterruptedException e) {
                interrupted = true;
            }
        }
        if (interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * @return whether the poll thread was started and has ended; lets a test prove that {@link #stop()}
     *         returned only after the thread was gone (MAIL-SENDER-12)
     */
    boolean threadEnded() {
        Thread started = thread;
        return started != null && !started.isAlive();
    }

    /**
     * Whether the poll thread was started, is alive and no stop has begun (MAIL-MODULE-6). Reads no database
     * and opens no connection; safe to call from any thread.
     *
     * @return {@code true} while the sender runs; {@code false} before {@link #start()}, from the start of
     *         {@link #stop()}, and after the thread ended for any reason (MAIL-SENDER-18)
     */
    public boolean isRunning() {
        Thread started = thread;
        return running && !stopping && started != null && started.isAlive();
    }

    /**
     * Runs the due queue once on the calling thread: repeats claim, send and write-back until a claim finds
     * no due row or a batch ends with a server or configuration failure (MAIL-SENDER-14). Does not wait for
     * the poll interval or the pause and neither starts nor stops the background thread.
     *
     * @throws RuntimeException a database failure or any other runtime failure of a claim, of the connector
     *                          or of a write-back ends the pass and propagates; the rows of the failed
     *                          step that have no outcome go back to {@code PENDING}, best effort
     *                          (MAIL-SENDER-13)
     */
    public void processDueQueue() {
        while (true) {
            List<Claimed> claimed = claim();
            if (claimed.isEmpty() || process(claimed)) {
                return;
            }
        }
    }

    private void loop() {
        try {
            while (!stopping) {
                cycle();
                if (stopping
                        || stopSignal.await(
                                settings.outboxPollIntervalSeconds(), TimeUnit.SECONDS)) {
                    break;
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Error e) {
            // Only an Error ends the sender (MAIL-SENDER-18): the class name is logged, never the
            // text
            // (MAIL-LOGGING-4); ready() turns false because running is cleared below. Not rethrown,
            // so the
            // default handler does not print the Error's text.
            log(LogLevel.SEVERE, "The mail sender thread ended on " + e.getClass().getName() + ".");
        } finally {
            running = false;
        }
    }

    /**
     * One poll cycle (MAIL-SENDER-2); a database failure or any other RuntimeException ends the cycle, never
     * the sender (MAIL-SENDER-13).
     */
    void cycle() {
        String step = "gauge refresh";
        try {
            refreshGauges();
            Instant until = pausedUntil;
            if (stopping || (until != null && clock.instant().isBefore(until))) {
                return;
            }
            step = "claim";
            List<Claimed> claimed = claim();
            if (claimed.isEmpty()) {
                return;
            }
            step = "send and write-back";
            process(claimed);
        } catch (RuntimeException e) {
            // The exception text is left out: a driver message can quote statement parameters
            // (MAIL-LOGGING-4).
            log(
                    LogLevel.WARNING,
                    "The mail sender's "
                            + step
                            + " failed with "
                            + e.getClass().getName()
                            + "; the next poll follows after the poll interval.");
        }
    }

    // ---- gauges (MAIL-METRICS-3) ----

    private void refreshGauges() {
        List<KekropRow> rows =
                database.query(
                        "select count(*) as pending, min(created_at) as oldest from "
                                + table
                                + " where status = 'PENDING'");
        KekropRow row = rows.getFirst();
        Long count = row.getLong("pending");
        Instant oldest = row.getInstant("oldest");
        long age =
                oldest == null
                        ? 0
                        : Math.max(0, Duration.between(oldest, clock.instant()).getSeconds());
        pendingCount = count == null ? 0 : count;
        oldestAgeSeconds = age;
    }

    // ---- claim (MAIL-SENDER-3, MAIL-SENDER-4) ----

    /** Selects the due rows with SKIP LOCKED and moves them to SENDING in one short transaction. */
    List<Claimed> claim() {
        Instant now = micros(clock.instant());
        Instant lease = micros(now.plusSeconds(settings.outboxLeaseSeconds()));
        List<Claimed> claimed =
                database.transaction(() -> {
                    List<KekropRow> rows =
                            database.query(
                                    "select * from "
                                            + table
                                            + " where (status = 'PENDING' and next_attempt_at <= ?)"
                                            + " or (status = 'SENDING' and lease_expires_at <= ?)"
                                            + " order by id limit ? for update skip locked",
                                    timestamp(now),
                                    timestamp(now),
                                    settings.outboxBatchSize());
                    List<Claimed> taken = new ArrayList<>(rows.size());
                    for (KekropRow row : rows) {
                        long id = Objects.requireNonNull(row.getLong("id"), "id");
                        database.execute(
                                "update "
                                        + table
                                        + " set status = 'SENDING', lease_expires_at = ?, updated_at = ? where id = ?",
                                timestamp(lease),
                                timestamp(now),
                                id);
                        taken.add(
                                new Claimed(
                                        id,
                                        lease,
                                        row.getString("recipient"),
                                        row.getString("subject"),
                                        row.getString("text_body"),
                                        row.getString("html_body"),
                                        row.getString("headers"),
                                        row.getInstant("expires_at"),
                                        Objects.requireNonNull(
                                                row.getInteger("attempt_count"), "attempt_count")));
                    }
                    return taken;
                });
        return claimed == null ? List.of() : claimed;
    }

    // ---- send and write back (MAIL-SENDER-5 to MAIL-SENDER-12) ----

    /**
     * Sends a claimed batch and writes every outcome back.
     *
     * @return whether the pass must stop: the batch ended with a server or configuration failure, or rows
     *         came back without an outcome although the connector reported no failure
     */
    boolean process(@NotNull List<Claimed> claimed) {
        try {
            return processClaimed(claimed);
        } catch (RuntimeException e) {
            // MAIL-SENDER-13: the cycle's rows without an outcome go back to PENDING, counters
            // untouched.
            returnBestEffort(claimed);
            throw e;
        }
    }

    /**
     * Returns the rows of a failed cycle to PENDING, fenced by the lease (MAIL-SENDER-17). A row that already
     * has its outcome is no longer SENDING, so the fence leaves it alone. Best effort: a row that cannot be
     * reached stays SENDING until its lease passes (MAIL-SENDER-15), and nothing here may mask the failure.
     */
    private void returnBestEffort(@NotNull List<Claimed> claimed) {
        for (Claimed row : claimed) {
            try {
                database.execute(
                        "update "
                                + table
                                + " set status = 'PENDING', lease_expires_at = null, updated_at = ?"
                                + " where id = ? and status = 'SENDING' and lease_expires_at = ?",
                        timestamp(micros(clock.instant())),
                        row.id(),
                        timestamp(row.lease()));
            } catch (RuntimeException ignored) {
                // Best effort by contract.
            }
        }
    }

    private boolean processClaimed(@NotNull List<Claimed> claimed) {
        Instant now = clock.instant();
        Set<Long> decided = new HashSet<>();
        List<Claimed> toSend = new ArrayList<>();
        for (Claimed row : claimed) {
            Instant expiresAt = row.expiresAt();
            if (expiresAt != null && expiresAt.isBefore(now)) {
                // Never handed to the connector, attempt count and last error untouched
                // (MAIL-SENDER-9).
                decided.add(row.id());
                write(row, MailStatus.EXPIRED, null, null, null, "expired", true);
            } else {
                toSend.add(row);
            }
        }
        if (toSend.isEmpty()) {
            return false;
        }
        if (stopping) {
            // Claimed but not yet handed to the connector: shutdown began, so hand the rows back
            // (MAIL-SENDER-12).
            release(toSend);
            return false;
        }

        Map<Long, Claimed> byId = new LinkedHashMap<>();
        List<OutgoingMail> batch = new ArrayList<>(toSend.size());
        List<MailOutcome> outcomes = new ArrayList<>();
        for (Claimed row : toSend) {
            byId.put(row.id(), row);
            try {
                batch.add(new OutgoingMail(row.id(), row.toMessage()));
            } catch (IllegalArgumentException e) {
                // The stored row no longer builds (for example the body limit was lowered since it
                // was queued):
                // like a message that cannot be assembled, a permanent failure of this message
                // alone, named by
                // exception class only (MAIL-CONNECTOR-5).
                outcomes.add(
                        new MailOutcome(row.id(), OutcomeKind.PERMANENT, e.getClass().getName()));
            }
        }

        SmtpBatchResult result = null;
        if (!batch.isEmpty()) {
            result = sendTimer.record(() -> connector.send(batch));
            outcomes.addAll(result.outcomes());
        }
        for (MailOutcome outcome : outcomes) {
            Claimed row = byId.get(outcome.rowId());
            if (row != null && decided.add(row.id())) {
                apply(row, outcome);
            }
        }

        List<Claimed> undecided = new ArrayList<>();
        for (Claimed row : toSend) {
            if (!decided.contains(row.id())) {
                undecided.add(row);
            }
        }
        // Rows without an outcome go back untouched: the messages are not at fault
        // (MAIL-SENDER-10).
        release(undecided);

        boolean serverFailure = result != null && result.hasServerFailure();
        if (result != null) {
            if (serverFailure) {
                onServerFailure();
            } else {
                onBatchThrough();
            }
        }
        return serverFailure || !undecided.isEmpty();
    }

    private void apply(@NotNull Claimed row, @NotNull MailOutcome outcome) {
        int attempts = row.attemptCount() + 1;
        switch (outcome.kind()) {
            case SENT -> write(row, MailStatus.SENT, attempts, null, null, "sent", true);
            case PERMANENT ->
                    write(row, MailStatus.FAILED, attempts, outcome.reply(), null, "failed", true);
            case TEMPORARY -> {
                // The row's own back-off: the failure time plus the delay of its new attempt count
                // (MAIL-BACKOFF-2).
                long delay =
                        MailBackoff.delaySeconds(
                                attempts,
                                settings.retryInitialDelaySeconds(),
                                settings.retryMaxDelaySeconds());
                Instant next = clock.instant().plusSeconds(delay);
                write(row, MailStatus.PENDING, attempts, outcome.reply(), next, "retry", false);
            }
        }
    }

    /**
     * One guarded write-back (MAIL-SENDER-17): changes the row only while it is still SENDING under the lease
     * this claim set. Metric and log line follow only a write that took effect.
     *
     * @param erase whether a terminal row loses its body, subject to {@code mail.outbox.keep-body}
     */
    private boolean write(
            @NotNull Claimed row,
            @NotNull MailStatus status,
            @Nullable Integer attempts,
            @Nullable String lastError,
            @Nullable Instant nextAttempt,
            @NotNull String metricOutcome,
            boolean erase) {
        List<Object> params = new ArrayList<>();
        StringBuilder sql =
                new StringBuilder(
                        "update "
                                + table
                                + " set status = ?, lease_expires_at = null, updated_at = ?");
        params.add(status.name());
        params.add(timestamp(micros(clock.instant())));
        if (attempts != null) {
            sql.append(", attempt_count = ?");
            params.add(attempts);
        }
        if (lastError != null) {
            sql.append(", last_error = ?");
            params.add(lastError);
        }
        if (nextAttempt != null) {
            sql.append(", next_attempt_at = ?");
            params.add(timestamp(micros(nextAttempt)));
        }
        if (erase && !settings.outboxKeepBody()) {
            // Same write as the terminal status (MAIL-SENDER-11).
            sql.append(", text_body = null, html_body = null, headers = null");
        }
        sql.append(" where id = ? and status = 'SENDING' and lease_expires_at = ?");
        params.add(row.id());
        params.add(timestamp(row.lease()));
        if (database.execute(sql.toString(), params.toArray()) == 0) {
            logDropped(row);
            return false;
        }
        KekropMetrics.counter("mail.messages", "outcome", metricOutcome).increment();
        String code = lastError == null ? null : replyCodeOf(lastError);
        log(
                status == MailStatus.FAILED ? LogLevel.WARNING : LogLevel.INFO,
                "Mail row "
                        + row.id()
                        + " is now "
                        + status
                        + (code == null ? "" : ", reply code " + code)
                        + ".");
        return true;
    }

    /** Returns rows without an outcome to PENDING, counters untouched, no message line, no metric. */
    private void release(@NotNull List<Claimed> rows) {
        for (Claimed row : rows) {
            int changed =
                    database.execute(
                            "update "
                                    + table
                                    + " set status = 'PENDING', lease_expires_at = null, updated_at = ?"
                                    + " where id = ? and status = 'SENDING' and lease_expires_at = ?",
                            timestamp(micros(clock.instant())),
                            row.id(),
                            timestamp(row.lease()));
            if (changed == 0) {
                logDropped(row);
            }
        }
    }

    private void logDropped(@NotNull Claimed row) {
        log(
                LogLevel.WARNING,
                "Mail row "
                        + row.id()
                        + " was taken over by another claimer after its lease passed; this outcome is dropped.");
    }

    // ---- the whole-sender pause and the relay state (MAIL-BACKOFF-3, MAIL-METRICS-4,
    // MAIL-LOGGING-1) ----

    private void onServerFailure() {
        int failing = failingBatches == Integer.MAX_VALUE ? Integer.MAX_VALUE : failingBatches + 1;
        failingBatches = failing;
        long delay =
                MailBackoff.delaySeconds(
                        failing,
                        settings.retryInitialDelaySeconds(),
                        settings.retryMaxDelaySeconds());
        pausedUntil = clock.instant().plusSeconds(delay);
        serverUp = 0;
        if (!relayDown) {
            relayDown = true;
            log(
                    LogLevel.WARNING,
                    "The mail relay is unavailable; the sender pauses for " + delay + " seconds.");
        }
    }

    private void onBatchThrough() {
        failingBatches = 0;
        pausedUntil = null;
        serverUp = 1;
        if (relayDown) {
            relayDown = false;
            log(LogLevel.INFO, "The mail relay is available again.");
        }
    }

    // ---- helpers ----

    /** The leading numeric reply code of a stored reply, or {@code null} when it has none (MAIL-LOGGING-2). */
    private static @Nullable String replyCodeOf(@NotNull String reply) {
        Matcher matcher = REPLY_CODE.matcher(reply);
        return matcher.find() ? matcher.group(1) : null;
    }

    private static @NotNull Instant micros(@NotNull Instant instant) {
        return instant.truncatedTo(ChronoUnit.MICROS);
    }

    /** pgjdbc binds an OffsetDateTime to timestamptz; it has no bind for a bare Instant. */
    private static @NotNull OffsetDateTime timestamp(@NotNull Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }

    private void log(@NotNull LogLevel level, @NotNull String line) {
        LOG.log(level, line);
        if (logTap != null) {
            logTap.accept(line);
        }
    }

    /**
     * A row this sender claimed, with the lease its claim wrote. The recipient, subject and body are held
     * only to build the message and never reach a log line (MAIL-LOGGING-3); the record has no
     * {@code toString} worth printing and nothing prints it.
     */
    record Claimed(
            long id,
            @NotNull Instant lease,
            @Nullable String recipient,
            @Nullable String subject,
            @Nullable String textBody,
            @Nullable String htmlBody,
            @Nullable String headers,
            @Nullable Instant expiresAt,
            int attemptCount) {

        @Override
        public @NotNull String toString() {
            return "Claimed[id=" + id + "]";
        }

        @NotNull
        KekropMailMessage toMessage() {
            KekropMailMessage.Builder builder =
                    KekropMailMessage.builder()
                            .to(recipient)
                            .subject(subject)
                            .text(textBody)
                            .html(htmlBody)
                            .expiresAt(expiresAt);
            MailHeaders.decode(headers).forEach(builder::header);
            return builder.build();
        }
    }
}
