package org.kekrop.mail;

import org.jetbrains.annotations.NotNull;
import org.kekrop.mail.config.KekropMailSettings;
import org.kekrop.mail.config.SmtpSecurity;

/**
 * Settings for the tests of this module: valid values for the four required keys and the framework
 * defaults for the rest, with the outbox database and the body limit as the two things a test varies.
 */
final class MailTestSettings {

    private MailTestSettings() {}

    static @NotNull KekropMailSettings of(@NotNull String database, int maxBodySize) {
        return new KekropMailSettings(
                "smtp.example.org",
                587,
                SmtpSecurity.STARTTLS,
                "",
                "",
                KekropMailSettings.DEFAULT_SMTP_TIMEOUT_SECONDS,
                "noreply@example.org",
                "",
                database,
                maxBodySize,
                KekropMailSettings.DEFAULT_KEEP_BODY,
                KekropMailSettings.DEFAULT_POLL_INTERVAL_SECONDS,
                KekropMailSettings.DEFAULT_BATCH_SIZE,
                KekropMailSettings.DEFAULT_LEASE_SECONDS,
                KekropMailSettings.DEFAULT_RETRY_INITIAL_DELAY_SECONDS,
                KekropMailSettings.DEFAULT_RETRY_MAX_DELAY_SECONDS);
    }

    static @NotNull KekropMailSettings of() {
        return of(KekropMailSettings.DEFAULT_DATABASE, KekropMailSettings.DEFAULT_MAX_BODY_SIZE);
    }
}
