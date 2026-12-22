package org.kekrop.mail.smtp;

import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The result of one batch (MAIL-CONNECTOR-5 to MAIL-CONNECTOR-7).
 *
 * <p>Internal to the module, public only for the test kit. {@code outcomes} lists, in batch order, the messages that got an outcome. Without a server failure it
 * holds every message of the batch. After a server or configuration failure it holds only the messages
 * decided before the failure; the message in flight and the rest of the batch are absent, so the caller
 * leaves their attempt counters untouched.
 *
 * @param outcomes      the per-message outcomes in batch order, never {@code null}
 * @param serverFailure the server's reply text or the error text when the batch ended with a server or
 *                      configuration failure, otherwise {@code null}
 */
public record SmtpBatchResult(@NotNull List<MailOutcome> outcomes, @Nullable String serverFailure) {

    /**
     * Keeps an immutable copy of {@code outcomes}.
     *
     * @throws NullPointerException if {@code outcomes} is {@code null} or holds a {@code null}
     */
    public SmtpBatchResult {
        Objects.requireNonNull(outcomes, "outcomes");
        outcomes = List.copyOf(outcomes);
    }

    /**
     * Whether the batch ended with a server or configuration failure.
     *
     * @return {@code true} when {@code serverFailure} is not {@code null}
     */
    public boolean hasServerFailure() {
        return serverFailure != null;
    }
}
