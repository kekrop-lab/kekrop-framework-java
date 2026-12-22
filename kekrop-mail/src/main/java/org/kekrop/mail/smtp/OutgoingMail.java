package org.kekrop.mail.smtp;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.mail.KekropMailMessage;

/**
 * One message of a batch together with the id of its outbox row; the row id alone derives the
 * {@code Message-ID} (MAIL-CONNECTOR-10). Internal to the module, public only for the test kit.
 *
 * @param rowId   the outbox row id
 * @param message the message to send, never {@code null}
 */
public record OutgoingMail(long rowId, @NotNull KekropMailMessage message) {

    /**
     * @throws NullPointerException if {@code message} is {@code null}
     */
    public OutgoingMail {
        Objects.requireNonNull(message, "message");
    }
}
