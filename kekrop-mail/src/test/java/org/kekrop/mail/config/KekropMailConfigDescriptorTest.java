package org.kekrop.mail.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;
import org.kekrop.lifecycle.KekropConfigDescriptorReader;
import org.kekrop.lifecycle.KekropConfigKeyDescriptor;
import org.kekrop.mail.KekropMailModule;

/**
 * Drift guard for the shipped {@value KekropConfigDescriptorReader#RESOURCE_NAME} of {@code kekrop-mail}:
 * read through the real class path, it declares exactly the sixteen mail keys with their types and defaults,
 * and flags only the password secret.
 */
class KekropMailConfigDescriptorTest {

    private static final Set<String> INT_KEYS =
            Set.of(
                    "mail.smtp.port",
                    "mail.smtp.timeout-seconds",
                    "mail.max-body-size",
                    "mail.outbox.poll-interval-seconds",
                    "mail.outbox.batch-size",
                    "mail.outbox.lease-seconds",
                    "mail.retry.initial-delay-seconds",
                    "mail.retry.max-delay-seconds");

    /**
     * The descriptors of the {@code kekrop-mail} class-path entry alone: a loader over only the location the
     * module's own classes come from, with no parent, so no other module's descriptor can mix in.
     */
    @NotNull
    private static List<KekropConfigKeyDescriptor> mailDescriptors() {
        try {
            URL location =
                    KekropMailModule.class.getProtectionDomain().getCodeSource().getLocation();
            try (URLClassLoader isolated = new URLClassLoader(new URL[] {location}, null)) {
                return KekropConfigDescriptorReader.load(isolated);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @NotNull
    private static Map<String, KekropConfigKeyDescriptor> byKey() {
        return mailDescriptors().stream()
                .collect(
                        Collectors.toMap(KekropConfigKeyDescriptor::key, descriptor -> descriptor));
    }

    // Pins: MAIL-DESCRIPTOR-1
    @Test
    void theShippedDescriptorLoadsFromTheRealClassPathAndCarriesOnlyMailKeys() {
        assertThat(mailDescriptors()).isNotEmpty();
        assertThat(mailDescriptors())
                .allSatisfy(descriptor -> assertThat(descriptor.key()).startsWith("mail."));
    }

    // Pins: MAIL-DESCRIPTOR-2
    @Test
    void declaresExactlyTheSixteenMailKeys() {
        assertThat(byKey().keySet())
                .containsExactlyInAnyOrder(
                        "mail.smtp.host",
                        "mail.smtp.port",
                        "mail.smtp.security",
                        "mail.smtp.username",
                        "mail.smtp.password",
                        "mail.smtp.timeout-seconds",
                        "mail.from",
                        "mail.from-name",
                        "mail.database",
                        "mail.max-body-size",
                        "mail.outbox.keep-body",
                        "mail.outbox.poll-interval-seconds",
                        "mail.outbox.batch-size",
                        "mail.outbox.lease-seconds",
                        "mail.retry.initial-delay-seconds",
                        "mail.retry.max-delay-seconds");
    }

    // Pins: MAIL-DESCRIPTOR-2
    @Test
    void everyKeyHasANonBlankTypeAndDescriptionAndTheDeclaredType() {
        assertThat(mailDescriptors())
                .allSatisfy(descriptor -> {
                    assertThat(descriptor.type()).isNotBlank();
                    assertThat(descriptor.description()).isNotBlank();
                    String expected =
                            INT_KEYS.contains(descriptor.key())
                                    ? "int"
                                    : descriptor.key().equals("mail.outbox.keep-body")
                                            ? "boolean"
                                            : "String";
                    assertThat(descriptor.type()).as(descriptor.key()).isEqualTo(expected);
                });
    }

    // Pins: MAIL-DESCRIPTOR-2, MAIL-CONFIG-2, MAIL-CONFIG-4, MAIL-CONFIG-5, MAIL-CONFIG-6
    @Test
    void declaredDefaultsAreTheSettingsOwnDefaultsAndTheRequiredKeysDeclareNone() {
        Map<String, KekropConfigKeyDescriptor> byKey = byKey();

        assertThat(defaultOf(byKey, "mail.smtp.timeout-seconds"))
                .isEqualTo(String.valueOf(KekropMailSettings.DEFAULT_SMTP_TIMEOUT_SECONDS));
        assertThat(defaultOf(byKey, "mail.database"))
                .isEqualTo(KekropMailSettings.DEFAULT_DATABASE);
        assertThat(defaultOf(byKey, "mail.max-body-size"))
                .isEqualTo(String.valueOf(KekropMailSettings.DEFAULT_MAX_BODY_SIZE));
        assertThat(defaultOf(byKey, "mail.outbox.keep-body"))
                .isEqualTo(String.valueOf(KekropMailSettings.DEFAULT_KEEP_BODY));
        assertThat(defaultOf(byKey, "mail.outbox.poll-interval-seconds"))
                .isEqualTo(String.valueOf(KekropMailSettings.DEFAULT_POLL_INTERVAL_SECONDS));
        assertThat(defaultOf(byKey, "mail.outbox.batch-size"))
                .isEqualTo(String.valueOf(KekropMailSettings.DEFAULT_BATCH_SIZE));
        assertThat(defaultOf(byKey, "mail.outbox.lease-seconds"))
                .isEqualTo(String.valueOf(KekropMailSettings.DEFAULT_LEASE_SECONDS));
        assertThat(defaultOf(byKey, "mail.retry.initial-delay-seconds"))
                .isEqualTo(String.valueOf(KekropMailSettings.DEFAULT_RETRY_INITIAL_DELAY_SECONDS));
        assertThat(defaultOf(byKey, "mail.retry.max-delay-seconds"))
                .isEqualTo(String.valueOf(KekropMailSettings.DEFAULT_RETRY_MAX_DELAY_SECONDS));

        for (String empty :
                List.of(
                        "mail.smtp.host",
                        "mail.smtp.port",
                        "mail.smtp.security",
                        "mail.smtp.username",
                        "mail.smtp.password",
                        "mail.from",
                        "mail.from-name")) {
            assertThat(defaultOf(byKey, empty)).as(empty).isEmpty();
        }
    }

    // Pins: MAIL-CONFIG-7
    @Test
    void onlyTheSmtpPasswordIsFlaggedSecret() {
        assertThat(mailDescriptors())
                .filteredOn(KekropConfigKeyDescriptor::secret)
                .extracting(KekropConfigKeyDescriptor::key)
                .containsExactly("mail.smtp.password");
    }

    @NotNull
    private static String defaultOf(
            @NotNull Map<String, KekropConfigKeyDescriptor> byKey, @NotNull String key) {
        return byKey.get(key).defaultValue();
    }
}
