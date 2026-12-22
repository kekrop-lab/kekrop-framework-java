package org.kekrop.mail.smtp;

import java.util.List;
import org.jetbrains.annotations.NotNull;

/**
 * What the background sender needs from a connector: send one batch and report the outcomes (MAIL-SENDER-5).
 * {@link SmtpConnector} is the only production implementation; the seam exists so the sender's tests and the
 * test kit can drive it with a fake (MAIL-SENDER-14). Internal to the module, not consumer-facing API.
 */
@FunctionalInterface
public interface BatchConnector {

    /**
     * Sends the batch and returns its outcomes (MAIL-CONNECTOR-5 to MAIL-CONNECTOR-7).
     *
     * @param batch the messages, in the order to send them, never {@code null}
     * @return the outcomes and the server failure, if any, never {@code null}; see {@link SmtpBatchResult}
     *         for which messages an outcome covers after a server failure
     * @throws NullPointerException if {@code batch} is {@code null}
     */
    @NotNull
    SmtpBatchResult send(@NotNull List<OutgoingMail> batch);
}
