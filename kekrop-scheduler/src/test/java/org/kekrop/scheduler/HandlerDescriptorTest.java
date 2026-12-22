package org.kekrop.scheduler;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Pins SCHEDULER-HANDLER-DISCOVERY-3: the kekrop-scheduler jar ships {@code META-INF/kekrop/handler.properties} with the
 * single key {@code handler}, whose value is the handler coordinate stamped with the build's
 * project version.
 */
@DisplayName("handler descriptor resource")
class HandlerDescriptorTest {

    private static final String DESCRIPTOR = "/META-INF/kekrop/handler.properties";
    private static final Pattern REVISION = Pattern.compile("<revision>([^<]+)</revision>");

    @Test
    @DisplayName(
            "holds the single key handler with the handler coordinate and the stamped project version")
    void descriptorHoldsTheSingleHandlerKeyStampedWithTheProjectVersion() throws IOException {
        Properties descriptor = new Properties();
        try (InputStream in = HandlerDescriptorTest.class.getResourceAsStream(DESCRIPTOR)) {
            assertThat(in).as(DESCRIPTOR).isNotNull();
            descriptor.load(new InputStreamReader(in, StandardCharsets.UTF_8));
        }

        assertThat(descriptor.stringPropertyNames()).containsExactly("handler");
        String value = descriptor.getProperty("handler");
        assertThat(value).startsWith("org.kekrop.framework:kekrop-scheduler-handler:");
        assertThat(value).doesNotContain("${");
        assertThat(value)
                .isEqualTo("org.kekrop.framework:kekrop-scheduler-handler:" + projectVersion());
    }

    /** The build stamps ${project.version}, the reactor's {@code revision}; an explicit override wins. */
    private static String projectVersion() throws IOException {
        String override = System.getProperty("revision");
        if (override != null && !override.isBlank()) {
            return override;
        }
        String pom = Files.readString(Path.of("..", "pom.xml"), StandardCharsets.UTF_8);
        Matcher matcher = REVISION.matcher(pom);
        assertThat(matcher.find()).as("revision property in the reactor pom.xml").isTrue();
        return matcher.group(1).trim();
    }
}
