package org.kekrop.mail.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URL;
import java.net.URLClassLoader;
import java.util.HashMap;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;
import org.kekrop.lifecycle.KekropLifecycleException;

/**
 * The settings resolution: environment first, then {@code kekrop.properties}, then the default, the four
 * required keys without a default, and every default the descriptor declares.
 */
class KekropMailSettingsLoaderTest {

    @NotNull
    private static Map<String, String> requiredEnvironment() {
        Map<String, String> environment = new HashMap<>();
        environment.put("MAIL_SMTP_HOST", "smtp.example.org");
        environment.put("MAIL_SMTP_PORT", "587");
        environment.put("MAIL_SMTP_SECURITY", "starttls");
        environment.put("MAIL_FROM", "noreply@example.org");
        return environment;
    }

    @NotNull
    private static KekropMailSettings load(@NotNull Map<String, String> environment) {
        // A class loader with no parent and no URL sees no kekrop.properties, so only the
        // environment and the
        // defaults take part.
        try (URLClassLoader empty = new URLClassLoader(new URL[0], null)) {
            return KekropMailSettingsLoader.load(empty, environment);
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }

    // Pins: MAIL-CONFIG-1
    @Test
    void resolvesEveryKeyFromTheEnvironmentWithThePrefixMail() {
        Map<String, String> environment = requiredEnvironment();
        environment.put("MAIL_SMTP_USERNAME", "resend");
        environment.put("MAIL_SMTP_PASSWORD", "key-123");
        environment.put("MAIL_FROM_NAME", "Kekrop");
        environment.put("MAIL_DATABASE", "mails");

        KekropMailSettings settings = load(environment);

        assertThat(settings.smtpHost()).isEqualTo("smtp.example.org");
        assertThat(settings.smtpPort()).isEqualTo(587);
        assertThat(settings.smtpSecurity()).isEqualTo(SmtpSecurity.STARTTLS);
        assertThat(settings.smtpUsername()).isEqualTo("resend");
        assertThat(settings.smtpPassword()).isEqualTo("key-123");
        assertThat(settings.from()).isEqualTo("noreply@example.org");
        assertThat(settings.fromName()).isEqualTo("Kekrop");
        assertThat(settings.database()).isEqualTo("mails");
    }

    // Pins: MAIL-CONFIG-2
    @Test
    void smtpTimeoutDefaultsToThirtySecondsAndUsernameAndPasswordToEmpty() {
        KekropMailSettings settings = load(requiredEnvironment());

        assertThat(settings.smtpTimeoutSeconds()).isEqualTo(30);
        assertThat(settings.smtpUsername()).isEmpty();
        assertThat(settings.smtpPassword()).isEmpty();
    }

    // Pins: MAIL-CONFIG-2
    @Test
    void smtpSecurityAcceptsNoneStarttlsAndTlsInAnyCaseAndRejectsAnythingElse() {
        for (String text : new String[] {"none", "STARTTLS", "Tls"}) {
            Map<String, String> environment = requiredEnvironment();
            environment.put("MAIL_SMTP_SECURITY", text);
            assertThat(load(environment).smtpSecurity())
                    .isEqualTo(SmtpSecurity.valueOf(text.toUpperCase()));
        }
        Map<String, String> environment = requiredEnvironment();
        environment.put("MAIL_SMTP_SECURITY", "ssl");
        assertThatThrownBy(() -> load(environment))
                .isInstanceOf(KekropLifecycleException.class)
                .hasMessageContaining("mail.smtp.security");
    }

    // Pins: MAIL-CONFIG-3
    @Test
    void fromIsRequiredAndFromNameDefaultsToEmpty() {
        Map<String, String> environment = requiredEnvironment();
        assertThat(load(environment).fromName()).isEmpty();

        environment.remove("MAIL_FROM");
        assertThatThrownBy(() -> load(environment))
                .isInstanceOf(KekropLifecycleException.class)
                .hasMessageContaining("mail.from");
    }

    // Pins: MAIL-CONFIG-4
    @Test
    void databaseDefaultsToDefault() {
        assertThat(load(requiredEnvironment()).database()).isEqualTo("default");
    }

    // Pins: MAIL-CONFIG-5
    @Test
    void maxBodySizeDefaultsToOneMegabyteAndKeepBodyToFalse() {
        KekropMailSettings settings = load(requiredEnvironment());

        assertThat(settings.maxBodySize()).isEqualTo(1_048_576);
        assertThat(settings.outboxKeepBody()).isFalse();
    }

    // Pins: MAIL-CONFIG-5, MAIL-CONFIG-8
    @Test
    void keepBodyAcceptsTrueAndRejectsANonBoolean() {
        Map<String, String> environment = requiredEnvironment();
        environment.put("MAIL_OUTBOX_KEEP_BODY", "true");
        assertThat(load(environment).outboxKeepBody()).isTrue();

        environment.put("MAIL_OUTBOX_KEEP_BODY", "yes");
        assertThatThrownBy(() -> load(environment))
                .isInstanceOf(KekropLifecycleException.class)
                .hasMessageContaining("mail.outbox.keep-body");
    }

    // Pins: MAIL-CONFIG-6
    @Test
    void durationsAndBatchSizeCarryTheirDefaultsAsIntegerSeconds() {
        KekropMailSettings settings = load(requiredEnvironment());

        assertThat(settings.outboxPollIntervalSeconds()).isEqualTo(5);
        assertThat(settings.outboxBatchSize()).isEqualTo(10);
        assertThat(settings.outboxLeaseSeconds()).isEqualTo(300);
        assertThat(settings.retryInitialDelaySeconds()).isEqualTo(60);
        assertThat(settings.retryMaxDelaySeconds()).isEqualTo(3600);
    }

    // Pins: MAIL-CONFIG-6
    @Test
    void anIso8601DurationIsNotAnInteger() {
        Map<String, String> environment = requiredEnvironment();
        environment.put("MAIL_OUTBOX_LEASE_SECONDS", "PT5M");

        assertThatThrownBy(() -> load(environment))
                .isInstanceOf(KekropLifecycleException.class)
                .hasMessageContaining("mail.outbox.lease-seconds")
                .hasMessageContaining("integer");
    }

    // Pins: MAIL-MODULE-3
    @Test
    void everyMissingRequiredKeyIsNamedInOneMessage() {
        assertThatThrownBy(() -> load(new HashMap<>()))
                .isInstanceOf(KekropLifecycleException.class)
                .hasMessageContaining("mail.smtp.host")
                .hasMessageContaining("mail.smtp.port")
                .hasMessageContaining("mail.smtp.security")
                .hasMessageContaining("mail.from");
    }

    // Pins: MAIL-MODULE-3
    @Test
    void aBlankRequiredKeyCountsAsMissing() {
        Map<String, String> environment = requiredEnvironment();
        environment.put("MAIL_SMTP_HOST", "   ");

        assertThatThrownBy(() -> load(environment))
                .isInstanceOf(KekropLifecycleException.class)
                .hasMessageContaining("mail.smtp.host")
                .hasMessageNotContaining("mail.smtp.port");
    }

    // Pins: MAIL-MODULE-3
    @Test
    void theFailureNeverContainsThePassword() {
        Map<String, String> environment = new HashMap<>();
        environment.put("MAIL_SMTP_PASSWORD", "super-secret-key");

        assertThatThrownBy(() -> load(environment))
                .isInstanceOf(KekropLifecycleException.class)
                .hasMessageNotContaining("super-secret-key");
        assertThat(load(withPassword("super-secret-key")).toString())
                .doesNotContain("super-secret-key");
    }

    // Pins: MAIL-CONFIG-8
    @Test
    void thePortMustBeBetween1And65535() {
        for (String port : new String[] {"0", "65536", "-1"}) {
            Map<String, String> environment = requiredEnvironment();
            environment.put("MAIL_SMTP_PORT", port);
            assertThatThrownBy(() -> load(environment))
                    .as(port)
                    .isInstanceOf(KekropLifecycleException.class)
                    .hasMessageContaining("mail.smtp.port");
        }
        Map<String, String> edge = requiredEnvironment();
        edge.put("MAIL_SMTP_PORT", "65535");
        assertThat(load(edge).smtpPort()).isEqualTo(65535);
    }

    // Pins: MAIL-CONFIG-8
    @Test
    void everyOtherCountMustBeAtLeastOneAndNamesItsKey() {
        Map<String, String> keys =
                Map.of(
                        "MAIL_SMTP_TIMEOUT_SECONDS", "mail.smtp.timeout-seconds",
                        "MAIL_MAX_BODY_SIZE", "mail.max-body-size",
                        "MAIL_OUTBOX_POLL_INTERVAL_SECONDS", "mail.outbox.poll-interval-seconds",
                        "MAIL_OUTBOX_BATCH_SIZE", "mail.outbox.batch-size",
                        "MAIL_OUTBOX_LEASE_SECONDS", "mail.outbox.lease-seconds",
                        "MAIL_RETRY_INITIAL_DELAY_SECONDS", "mail.retry.initial-delay-seconds",
                        "MAIL_RETRY_MAX_DELAY_SECONDS", "mail.retry.max-delay-seconds");
        keys.forEach((variable, key) -> {
            for (String value : new String[] {"0", "-5"}) {
                Map<String, String> environment = requiredEnvironment();
                environment.put(variable, value);
                assertThatThrownBy(() -> load(environment))
                        .as(key + "=" + value)
                        .isInstanceOf(KekropLifecycleException.class)
                        .hasMessageContaining(key);
            }
        });
    }

    // Pins: MAIL-CONFIG-8
    @Test
    void aNonIntegerIntegerKeyNamesTheKey() {
        Map<String, String> environment = requiredEnvironment();
        environment.put("MAIL_OUTBOX_BATCH_SIZE", "ten");

        assertThatThrownBy(() -> load(environment))
                .isInstanceOf(KekropLifecycleException.class)
                .hasMessageContaining("mail.outbox.batch-size");
    }

    // Pins: MAIL-CONFIG-3
    @Test
    void fromMustBeExactlyOneStrictAddressAndTheFailureNeverRepeatsIt() {
        for (String bad :
                new String[] {"noreply", "a b", "noreply@", "a@example.org, b@example.org"}) {
            Map<String, String> environment = requiredEnvironment();
            environment.put("MAIL_FROM", bad);
            assertThatThrownBy(() -> load(environment))
                    .as(bad)
                    .isInstanceOf(KekropLifecycleException.class)
                    .hasMessageContaining("mail.from")
                    .hasMessageNotContaining(bad);
        }
        Map<String, String> named = requiredEnvironment();
        named.put("MAIL_FROM", "Kekrop <noreply@example.org>");
        assertThat(load(named).from()).isEqualTo("Kekrop <noreply@example.org>");
    }

    @NotNull
    private static Map<String, String> withPassword(@NotNull String password) {
        Map<String, String> environment = requiredEnvironment();
        environment.put("MAIL_SMTP_PASSWORD", password);
        return environment;
    }
}
