package org.kekrop.web.idempotency;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.lifecycle.KekropConfigDescriptorReader;
import org.kekrop.lifecycle.KekropConfigKeyDescriptor;

/**
 * Drift guard for the module's shipped {@value KekropConfigDescriptorReader#RESOURCE_NAME}: it declares
 * exactly the three keys {@link KekropIdempotencyConfigLoader} reads, every default equals the matching
 * {@link KekropIdempotencyConfig} constant ({@code database-name} declares a blank default), every key
 * carries a non-blank type and description, and none is a secret. The resource is read through the real
 * classpath, so the file actually shipped is the one checked.
 */
// Pins WEB-IDEMPOTENCY-CONFIG-3
@DisplayName("The idempotency module's config-key descriptor")
class KekropIdempotencyConfigDescriptorTest {

    private static final String PREFIX = "web-idempotency.";

    private static @NotNull List<KekropConfigKeyDescriptor> ownDescriptors() {
        return KekropConfigDescriptorReader.load(
                        KekropIdempotencyConfigDescriptorTest.class.getClassLoader())
                .stream()
                .filter(descriptor -> descriptor.key().startsWith(PREFIX))
                .toList();
    }

    private static @NotNull Map<String, KekropConfigKeyDescriptor> byKey() {
        return ownDescriptors().stream()
                .collect(
                        Collectors.toMap(KekropConfigKeyDescriptor::key, descriptor -> descriptor));
    }

    @Test
    @DisplayName(
            "declares exactly database-name, wait-timeout-seconds and cleanup-interval-minutes")
    void declaresExactlyTheThreeKeys() {
        Set<String> keys =
                ownDescriptors().stream()
                        .map(KekropConfigKeyDescriptor::key)
                        .collect(Collectors.toSet());

        assertThat(keys)
                .containsExactlyInAnyOrder(
                        PREFIX + "database-name",
                        PREFIX + "wait-timeout-seconds",
                        PREFIX + "cleanup-interval-minutes");
    }

    @Test
    @DisplayName(
            "the defaults are 10 and 60, equal to the config constants, and a blank one for database-name")
    void defaultsMatchTheDocumentedDefaults() {
        Map<String, KekropConfigKeyDescriptor> descriptors = byKey();

        assertThat(descriptors.get(PREFIX + "wait-timeout-seconds").defaultValue())
                .isEqualTo("10")
                .isEqualTo(String.valueOf(KekropIdempotencyConfig.DEFAULT_WAIT_TIMEOUT_SECONDS));
        assertThat(descriptors.get(PREFIX + "cleanup-interval-minutes").defaultValue())
                .isEqualTo("60")
                .isEqualTo(
                        String.valueOf(KekropIdempotencyConfig.DEFAULT_CLEANUP_INTERVAL_MINUTES));
        assertThat(descriptors.get(PREFIX + "database-name").defaultValue()).isBlank();
    }

    @Test
    @DisplayName("no key is flagged a secret")
    void noKeyIsASecret() {
        assertThat(ownDescriptors())
                .isNotEmpty()
                .allSatisfy(descriptor -> assertThat(descriptor.secret()).isFalse());
    }

    @Test
    @DisplayName("every key carries a non-blank type and description")
    void everyKeyHasATypeAndADescription() {
        assertThat(ownDescriptors())
                .isNotEmpty()
                .allSatisfy(descriptor -> {
                    assertThat(descriptor.type()).isNotBlank();
                    assertThat(descriptor.description()).isNotBlank();
                });
    }
}
