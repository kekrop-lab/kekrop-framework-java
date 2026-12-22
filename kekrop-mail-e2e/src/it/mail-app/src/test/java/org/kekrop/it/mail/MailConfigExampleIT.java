package org.kekrop.it.mail;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The {@code kekrop.properties.example} that the build of this sandbox produced through the real
 * {@code kekrop-maven-plugin} {@code config-example} goal (MAIL-E2E-DELIVERY-5). It needs no running service.
 */
class MailConfigExampleIT {

    private static final List<String> MAIL_KEYS = List.of(
            "mail.smtp.host", "mail.smtp.port", "mail.smtp.security", "mail.smtp.username", "mail.smtp.password",
            "mail.smtp.timeout-seconds", "mail.from", "mail.from-name", "mail.database", "mail.max-body-size",
            "mail.outbox.keep-body", "mail.outbox.poll-interval-seconds", "mail.outbox.batch-size",
            "mail.outbox.lease-seconds", "mail.retry.initial-delay-seconds", "mail.retry.max-delay-seconds");

    // Pins: MAIL-E2E-DELIVERY-5
    @Test
    void theExampleFileListsEveryMailKeyAndLeavesThePasswordEmpty() throws IOException {
        Path example = Path.of("target", "kekrop.properties.example");
        assertThat(example).as("the config-example goal runs at process-classes, before this suite").exists();
        List<String> lines = Files.readAllLines(example, StandardCharsets.UTF_8);

        for (String key : MAIL_KEYS) {
            assertThat(lines)
                    .as("an entry for " + key)
                    .anyMatch(line -> line.startsWith("#" + key + "=") || line.startsWith(key + "="));
        }
        assertThat(lines).as("the only secret key is written with nothing after the '='").contains("#mail.smtp.password=");
    }
}
