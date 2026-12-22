package org.kekrop.mail.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * Reads the {@code kekrop.properties.example} that this module's own build produced with the plugin's
 * {@code config-example} goal (bound to {@code process-classes}, see the pom): the file an application
 * depending on {@code kekrop-mail} gets, with the module's descriptor on its runtime class path.
 */
class KekropMailConfigExampleTest {

    private static final Pattern KEY_ASSIGNMENT = Pattern.compile("^#(mail\\.[a-zA-Z0-9.-]+)=.*$");

    // Pins: MAIL-DESCRIPTOR-3
    @Test
    void listsEverySixteenMailKeyAndTheSecretPasswordWithoutAValue() throws IOException {
        Path exampleFile = Path.of("target", "kekrop.properties.example");
        assertThat(exampleFile)
                .as("the config-example goal runs in process-classes, before the tests")
                .exists();

        List<String> lines = Files.readAllLines(exampleFile, StandardCharsets.UTF_8);
        List<String> keys =
                lines.stream()
                        .map(KEY_ASSIGNMENT::matcher)
                        .filter(Matcher::matches)
                        .map(matcher -> matcher.group(1))
                        .toList();

        assertThat(keys)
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
        assertThat(lines).contains("#mail.smtp.password=");
    }
}
