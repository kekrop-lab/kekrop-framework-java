package org.kekrop.mail.smtp;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The outcome of one message of a batch (MAIL-CONNECTOR-5). Internal to the module, public only for the
 * test kit.
 *
 * @param rowId the outbox row id of the message
 * @param kind  the outcome, never {@code null}
 * @param reply the text for a failure (what the outbox stores as the last error), never {@code null} for
 *              {@link OutcomeKind#TEMPORARY} and {@link OutcomeKind#PERMANENT}; {@code null} for
 *              {@link OutcomeKind#SENT}, where a producer passes {@code null}. It is the server's reply text, except for a message that could not
 *              be assembled locally, a permanent failure whose text is the exception's class name and
 *              never holds the recipient, the subject or the body (MAIL-CONNECTOR-5)
 */
public record MailOutcome(long rowId, @NotNull OutcomeKind kind, @Nullable String reply) {

    /**
     * @throws NullPointerException     if {@code kind} is {@code null}
     * @throws IllegalArgumentException if {@code kind} is a failure and {@code reply} is {@code null}
     */
    public MailOutcome {
        Objects.requireNonNull(kind, "kind");
        if (kind != OutcomeKind.SENT && reply == null) {
            throw new IllegalArgumentException(
                    "A failure outcome carries the server's reply text (MAIL-CONNECTOR-5); the reply is null.");
        }
    }
}
