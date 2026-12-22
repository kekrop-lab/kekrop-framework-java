package org.kekrop.mail.config;

import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.lifecycle.KekropLifecycleException;

/**
 * The resolved {@code mail.*} settings (MAIL-CONFIG-1): one immutable, validated value for the whole
 * module. The constructor rejects a value outside its contract, naming the key, so an invalid settings
 * object cannot exist; {@link #toString()} never shows the password. {@link KekropMailSettingsLoader}
 * builds one from the {@code mail.*} keys; one put into the module registry by the application wins over
 * the keys (MAIL-CONFIG-1).
 *
 * @param smtpHost                  {@code mail.smtp.host}, non-blank
 * @param smtpPort                  {@code mail.smtp.port}, 1 to 65535
 * @param smtpSecurity              {@code mail.smtp.security}
 * @param smtpUsername              {@code mail.smtp.username}, empty when the relay needs none
 * @param smtpPassword              {@code mail.smtp.password}, empty when the relay needs none
 * @param smtpTimeoutSeconds        {@code mail.smtp.timeout-seconds}, positive
 * @param from                      {@code mail.from}, exactly one valid address
 * @param fromName                  {@code mail.from-name}, empty when there is none
 * @param database                  {@code mail.database}, non-blank
 * @param maxBodySize               {@code mail.max-body-size} in bytes, positive
 * @param outboxKeepBody            {@code mail.outbox.keep-body}
 * @param outboxPollIntervalSeconds {@code mail.outbox.poll-interval-seconds}, positive
 * @param outboxBatchSize           {@code mail.outbox.batch-size}, positive
 * @param outboxLeaseSeconds        {@code mail.outbox.lease-seconds}, positive
 * @param retryInitialDelaySeconds  {@code mail.retry.initial-delay-seconds}, positive
 * @param retryMaxDelaySeconds      {@code mail.retry.max-delay-seconds}, positive
 */
public record KekropMailSettings(
        @NotNull String smtpHost,
        int smtpPort,
        @NotNull SmtpSecurity smtpSecurity,
        @NotNull String smtpUsername,
        @NotNull String smtpPassword,
        int smtpTimeoutSeconds,
        @NotNull String from,
        @NotNull String fromName,
        @NotNull String database,
        int maxBodySize,
        boolean outboxKeepBody,
        int outboxPollIntervalSeconds,
        int outboxBatchSize,
        int outboxLeaseSeconds,
        int retryInitialDelaySeconds,
        int retryMaxDelaySeconds) {

    /** {@code mail.smtp.timeout-seconds} default. */
    public static final int DEFAULT_SMTP_TIMEOUT_SECONDS = 30;

    /** {@code mail.database} default: the default name of {@code KekropDatabaseConfig}. */
    public static final @NotNull String DEFAULT_DATABASE = "default";

    /** {@code mail.max-body-size} default: 1 MB. */
    public static final int DEFAULT_MAX_BODY_SIZE = 1_048_576;

    /** {@code mail.outbox.keep-body} default. */
    public static final boolean DEFAULT_KEEP_BODY = false;

    /** {@code mail.outbox.poll-interval-seconds} default. */
    public static final int DEFAULT_POLL_INTERVAL_SECONDS = 5;

    /** {@code mail.outbox.batch-size} default. */
    public static final int DEFAULT_BATCH_SIZE = 10;

    /** {@code mail.outbox.lease-seconds} default. */
    public static final int DEFAULT_LEASE_SECONDS = 300;

    /** {@code mail.retry.initial-delay-seconds} default. */
    public static final int DEFAULT_RETRY_INITIAL_DELAY_SECONDS = 60;

    /** {@code mail.retry.max-delay-seconds} default. */
    public static final int DEFAULT_RETRY_MAX_DELAY_SECONDS = 3600;

    /**
     * Validates every component.
     *
     * @throws NullPointerException     if a text or the security is {@code null}
     * @throws KekropLifecycleException if a text that must not be blank is blank, or a number is out of
     *                                  its range, naming the key
     */
    public KekropMailSettings {
        Objects.requireNonNull(smtpHost, "smtpHost");
        Objects.requireNonNull(smtpSecurity, "smtpSecurity");
        Objects.requireNonNull(smtpUsername, "smtpUsername");
        Objects.requireNonNull(smtpPassword, "smtpPassword");
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(fromName, "fromName");
        Objects.requireNonNull(database, "database");
        requireNotBlank(smtpHost, "mail.smtp.host");
        requireNotBlank(from, "mail.from");
        requireOneAddress(from);
        requireNotBlank(database, "mail.database");
        if (smtpPort < 1 || smtpPort > 65_535) {
            throw invalid("mail.smtp.port", "must be between 1 and 65535, got " + smtpPort);
        }
        requirePositive(smtpTimeoutSeconds, "mail.smtp.timeout-seconds");
        requirePositive(maxBodySize, "mail.max-body-size");
        requirePositive(outboxPollIntervalSeconds, "mail.outbox.poll-interval-seconds");
        requirePositive(outboxBatchSize, "mail.outbox.batch-size");
        requirePositive(outboxLeaseSeconds, "mail.outbox.lease-seconds");
        requirePositive(retryInitialDelaySeconds, "mail.retry.initial-delay-seconds");
        requirePositive(retryMaxDelaySeconds, "mail.retry.max-delay-seconds");
    }

    /**
     * The record's text form with the password masked, so a settings object in a log line or a failure
     * message never carries the secret.
     */
    @Override
    public @NotNull String toString() {
        return "KekropMailSettings[smtpHost="
                + smtpHost
                + ", smtpPort="
                + smtpPort
                + ", smtpSecurity="
                + smtpSecurity
                + ", smtpUsername="
                + smtpUsername
                + ", smtpPassword="
                + (smtpPassword.isEmpty() ? "" : "****")
                + ", smtpTimeoutSeconds="
                + smtpTimeoutSeconds
                + ", from="
                + from
                + ", fromName="
                + fromName
                + ", database="
                + database
                + ", maxBodySize="
                + maxBodySize
                + ", outboxKeepBody="
                + outboxKeepBody
                + ", outboxPollIntervalSeconds="
                + outboxPollIntervalSeconds
                + ", outboxBatchSize="
                + outboxBatchSize
                + ", outboxLeaseSeconds="
                + outboxLeaseSeconds
                + ", retryInitialDelaySeconds="
                + retryInitialDelaySeconds
                + ", retryMaxDelaySeconds="
                + retryMaxDelaySeconds
                + "]";
    }

    private static void requireNotBlank(@NotNull String value, @NotNull String key) {
        if (value.isBlank()) {
            throw invalid(key, "must not be blank");
        }
    }

    /**
     * {@code mail.from} must parse strictly as exactly one address (MAIL-CONFIG-3): a misconfigured sender
     * must stop the startup, not turn every queued message into an endless retry. The failure names the key
     * and never repeats the value.
     */
    private static void requireOneAddress(@NotNull String from) {
        try {
            InternetAddress[] parsed = InternetAddress.parse(from, true);
            if (parsed.length != 1 || parsed[0].isGroup()) {
                throw invalid("mail.from", "must be exactly one address");
            }
            // Strict parsing alone accepts a bare local part; validate() demands the @domain.
            parsed[0].validate();
        } catch (AddressException e) {
            throw invalid("mail.from", "must be a valid address");
        }
    }

    private static void requirePositive(int value, @NotNull String key) {
        if (value < 1) {
            throw invalid(key, "must be positive, got " + value);
        }
    }

    private static @NotNull KekropLifecycleException invalid(
            @NotNull String key, @NotNull String rule) {
        return new KekropLifecycleException("Mail configuration key '" + key + "' " + rule + ".");
    }
}
