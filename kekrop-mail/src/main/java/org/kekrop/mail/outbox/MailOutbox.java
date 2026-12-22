package org.kekrop.mail.outbox;

import java.time.Instant;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.Index;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * One queued message: the outbox table of {@code kekrop-mail} (MAIL-OUTBOX-1), an ordinary {@link Table}
 * entity that the database codegen processes when this module is built. The physical table name is the
 * application's table-name prefix plus {@code mail_outbox}, for example {@code kekrop_mail_outbox}.
 *
 * <p>The row id, the optimistic-lock version and the creation and last-update timestamps are
 * framework-owned columns (MAIL-OUTBOX-3). The partial index covers only the rows waiting to be sent
 * (MAIL-OUTBOX-5); its {@code where} text is PostgreSQL SQL, the only supported database.
 *
 * <p>A message body is erased by the sender once the row is terminal (MAIL-OUTBOX-4), so both body
 * columns and the headers column are nullable.
 *
 * <p>Not thread-safe; an instance is a row snapshot, not a live view. {@code recipient}, {@code subject} and
 * {@code expiresAt} are fixed at construction and have no setter. Every getter is {@code @Nullable} because the
 * generated hydration fills a row column by column; a row built by the public constructor never has a
 * {@code null} status, recipient, subject, next-attempt time or attempt count. An application queues through
 * {@code KekropMail.enqueue} rather than saving this entity itself, and after the insert the sender is the
 * only writer of a row.
 */
@Table(
        createdAt = true,
        updatedAt = true,
        indexes = @Index(columns = "next_attempt_at", where = "status = 'PENDING'"))
public class MailOutbox implements KekropEntity {

    @Attribute(name = "status", type = ColumnType.ENUM, length = 16, notNull = true)
    private MailStatus status;

    @Attribute(name = "recipient", type = ColumnType.TEXT, notNull = true)
    private String recipient;

    @Attribute(name = "subject", type = ColumnType.TEXT, notNull = true)
    private String subject;

    @Attribute(name = "text_body", type = ColumnType.TEXT)
    private String textBody;

    @Attribute(name = "html_body", type = ColumnType.TEXT)
    private String htmlBody;

    @Attribute(name = "headers", type = ColumnType.TEXT)
    private String headers;

    @Attribute(name = "expires_at", type = ColumnType.TIMESTAMP)
    private Instant expiresAt;

    @Attribute(name = "next_attempt_at", type = ColumnType.TIMESTAMP, notNull = true)
    private Instant nextAttemptAt;

    @Attribute(name = "lease_expires_at", type = ColumnType.TIMESTAMP)
    private Instant leaseExpiresAt;

    @Attribute(name = "attempt_count", type = ColumnType.INT, notNull = true)
    private Integer attemptCount;

    @Attribute(name = "last_error", type = ColumnType.TEXT)
    private String lastError;

    /**
     * The no-arg constructor the generated hydration instantiates through when a row is read back.
     */
    public MailOutbox() {}

    /**
     * A fresh row for {@code enqueue}: status {@link MailStatus#PENDING}, attempt count 0, no lease, no
     * error, and the next attempt due at {@code enqueuedAt} (MAIL-OUTBOX-3).
     *
     * @param recipient  the recipient address, never {@code null}
     * @param subject    the subject, never {@code null}
     * @param textBody   the plain-text body, or {@code null}
     * @param htmlBody   the HTML body, or {@code null}
     * @param headers    the extra headers already encoded by {@code MailHeaders.encode}, or {@code null}
     * @param expiresAt  the point after which the message must not be sent, or {@code null}
     * @param enqueuedAt the moment of the insert, never {@code null}
     */
    public MailOutbox(
            @NotNull String recipient,
            @NotNull String subject,
            @Nullable String textBody,
            @Nullable String htmlBody,
            @Nullable String headers,
            @Nullable Instant expiresAt,
            @NotNull Instant enqueuedAt) {
        this.status = MailStatus.PENDING;
        this.recipient = recipient;
        this.subject = subject;
        this.textBody = textBody;
        this.htmlBody = htmlBody;
        this.headers = headers;
        this.expiresAt = expiresAt;
        this.nextAttemptAt = enqueuedAt;
        this.leaseExpiresAt = null;
        this.attemptCount = 0;
        this.lastError = null;
    }

    public @Nullable MailStatus getStatus() {
        return status;
    }

    public void setStatus(@NotNull MailStatus status) {
        this.status = status;
    }

    public @Nullable String getRecipient() {
        return recipient;
    }

    public @Nullable String getSubject() {
        return subject;
    }

    public @Nullable String getTextBody() {
        return textBody;
    }

    public void setTextBody(@Nullable String textBody) {
        this.textBody = textBody;
    }

    public @Nullable String getHtmlBody() {
        return htmlBody;
    }

    public void setHtmlBody(@Nullable String htmlBody) {
        this.htmlBody = htmlBody;
    }

    public @Nullable String getHeaders() {
        return headers;
    }

    public void setHeaders(@Nullable String headers) {
        this.headers = headers;
    }

    public @Nullable Instant getExpiresAt() {
        return expiresAt;
    }

    public @Nullable Instant getNextAttemptAt() {
        return nextAttemptAt;
    }

    public void setNextAttemptAt(@NotNull Instant nextAttemptAt) {
        this.nextAttemptAt = nextAttemptAt;
    }

    public @Nullable Instant getLeaseExpiresAt() {
        return leaseExpiresAt;
    }

    public void setLeaseExpiresAt(@Nullable Instant leaseExpiresAt) {
        this.leaseExpiresAt = leaseExpiresAt;
    }

    public @Nullable Integer getAttemptCount() {
        return attemptCount;
    }

    public void setAttemptCount(@NotNull Integer attemptCount) {
        this.attemptCount = attemptCount;
    }

    public @Nullable String getLastError() {
        return lastError;
    }

    public void setLastError(@Nullable String lastError) {
        this.lastError = lastError;
    }
}
