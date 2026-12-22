package org.kekrop.mail.testkit;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.jetbrains.annotations.NotNull;
import org.kekrop.mail.KekropMailMessage;
import org.kekrop.mail.smtp.BatchConnector;
import org.kekrop.mail.smtp.MailOutcome;
import org.kekrop.mail.smtp.OutcomeKind;
import org.kekrop.mail.smtp.OutgoingMail;
import org.kekrop.mail.smtp.SmtpBatchResult;

/**
 * The connector the test kit hands to the sender: opens no connection, sends nothing, records each message of
 * a batch in batch order and reports every one as sent, never a failure (MAIL-TESTKIT-CONNECTOR-1,
 * MAIL-TESTKIT-CONNECTOR-3).
 *
 * <p>Package-private and absent from {@code kekrop-mail}, so no production setting can select it
 * (MAIL-TESTKIT-CONNECTOR-2).
 */
final class CapturingConnector implements BatchConnector {

    private final @NotNull List<KekropMailMessage> captured = new CopyOnWriteArrayList<>();

    @Override
    public @NotNull SmtpBatchResult send(@NotNull List<OutgoingMail> batch) {
        List<MailOutcome> outcomes = new ArrayList<>(batch.size());
        for (OutgoingMail mail : batch) {
            captured.add(mail.message());
            outcomes.add(new MailOutcome(mail.rowId(), OutcomeKind.SENT, null));
        }
        return new SmtpBatchResult(outcomes, null);
    }

    /** A snapshot of what was captured so far, in the order it was sent. */
    @NotNull
    List<KekropMailMessage> captured() {
        return List.copyOf(captured);
    }
}
