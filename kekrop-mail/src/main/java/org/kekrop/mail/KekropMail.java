package org.kekrop.mail;

import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.database.core.KekropDatabase;
import org.kekrop.mail.config.KekropMailSettings;
import org.kekrop.mail.outbox.MailOutbox;

/**
 * The application's entry point to outgoing mail: {@link #enqueue(KekropMailMessage)} queues a message in
 * the outbox. It neither sends nor validates the message again (MAIL-ENQUEUE-4): sending is the background
 * sender's, which {@link KekropMailModule} runs, and validation is {@link KekropMailMessage.Builder#build()}'s
 * alone.
 *
 * <p>Not instantiable: every member is static.
 */
public final class KekropMail {

    private KekropMail() {}

    /**
     * Inserts one {@code PENDING} outbox row for {@code message} into the database named by
     * {@code mail.database} (MAIL-ENQUEUE-1).
     *
     * <p>Called inside a {@code transaction(...)} of that database on the calling thread, the insert joins
     * the transaction, so a rolled-back transaction leaves no mail; called outside one, it commits on its
     * own before returning (MAIL-ENQUEUE-2). It never opens a nested transaction.
     *
     * @param message the message, never {@code null}
     * @throws NullPointerException  if {@code message} is {@code null}
     * @throws IllegalStateException if the mail module is not started, before {@code init} or after
     *                               {@code shutdown} (MAIL-ENQUEUE-3); nothing is written and the call
     *                               never waits for the module
     * @throws org.kekrop.database.KekropDatabaseException if no database is open under
     *                               {@code mail.database}, or the insert fails (the failures
     *                               {@link KekropDatabase#save} documents); no row is queued by this call
     */
    public static void enqueue(@NotNull KekropMailMessage message) {
        enqueue(message, Clock.systemUTC());
    }

    /**
     * The test seam of {@link #enqueue(KekropMailMessage)}: the same insert, reading the next-attempt time
     * from {@code clock} instead of the system clock.
     */
    static void enqueue(@NotNull KekropMailMessage message, @NotNull Clock clock) {
        Objects.requireNonNull(message, "message");
        Objects.requireNonNull(clock, "clock");
        KekropMailSettings settings = KekropMailState.requireStarted();

        MailOutbox row =
                new MailOutbox(
                        message.recipient(),
                        message.subject(),
                        message.text(),
                        message.html(),
                        MailHeaders.encode(message.headers()),
                        message.expiresAt(),
                        // Truncated to the column's microsecond precision: PostgreSQL rounds a
                        // finer value, possibly UP,
                        // and the stored next-attempt time would then exceed the clock the very
                        // next claim reads,
                        // leaving a freshly enqueued row "not yet due" (MAIL-OUTBOX-3).
                        clock.instant().truncatedTo(ChronoUnit.MICROS));
        // Looked up per call, by name: the database object of an earlier lookup may have been
        // closed and
        // reopened under the same name, and KekropDatabase.save joins the calling thread's
        // transaction.
        KekropDatabase.get(settings.database()).save(row);
    }
}
