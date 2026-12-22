package org.kekrop.monitor.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;
import org.kekrop.lifecycle.KekropConfigDescriptorReader;
import org.kekrop.lifecycle.KekropConfigKeyDescriptor;

/**
 * Drift guard for {@code kekrop-monitor}'s own shipped
 * {@value KekropConfigDescriptorReader#RESOURCE_NAME}: asserts the
 * descriptor declares exactly the key set {@link KekropMonitorConfigLoader} actually reads, that every
 * declared default equals {@link KekropMonitorConfig}'s own {@code DEFAULT_*} constant, and that no
 * monitor key is (wrongly) flagged a secret — so the descriptor can never silently drift from the code
 * it describes.
 * <p>
 * Reads the resource through the real classpath (this test class's own class loader), never a fake
 * fixture — the point of this oracle is that the file actually shipped under
 * {@code src/main/resources} round-trips through {@link KekropConfigDescriptorReader} correctly.
 */
class KekropMonitorConfigDescriptorTest {

    @NotNull
    private static List<KekropConfigKeyDescriptor> monitorDescriptors() {
        return KekropConfigDescriptorReader.load(
                        KekropMonitorConfigDescriptorTest.class.getClassLoader())
                .stream()
                .filter(descriptor ->
                        descriptor.key().startsWith(KekropMonitorConfigLoader.PREFIX + "."))
                .toList();
    }

    @NotNull
    private static Map<String, KekropConfigKeyDescriptor> monitorDescriptorsByKey() {
        return monitorDescriptors().stream()
                .collect(
                        Collectors.toMap(KekropConfigKeyDescriptor::key, descriptor -> descriptor));
    }

    // Pins: MONITOR-DESCRIPTOR-1
    @Test
    void declaresExactlyTheKeysTheLoaderReads() {
        Set<String> descriptorKeys =
                monitorDescriptors().stream()
                        .map(KekropConfigKeyDescriptor::key)
                        .collect(Collectors.toSet());

        assertThat(descriptorKeys)
                .containsExactlyInAnyOrder(
                        KekropMonitorConfigLoader.PREFIX
                                + "."
                                + KekropMonitorConfigLoader.KEY_ENABLED,
                        KekropMonitorConfigLoader.PREFIX + "." + KekropMonitorConfigLoader.KEY_PORT,
                        KekropMonitorConfigLoader.PREFIX
                                + "."
                                + KekropMonitorConfigLoader.KEY_CHECK_TIMEOUT_SECONDS);
    }

    // Pins: MONITOR-DESCRIPTOR-1
    @Test
    void defaultsMatchKekropMonitorConfigsOwnDefaults() {
        Map<String, KekropConfigKeyDescriptor> byKey = monitorDescriptorsByKey();

        assertThat(
                        byKey.get(
                                        KekropMonitorConfigLoader.PREFIX
                                                + "."
                                                + KekropMonitorConfigLoader.KEY_ENABLED)
                                .defaultValue())
                .isEqualTo(String.valueOf(KekropMonitorConfig.DEFAULT_ENABLED));
        assertThat(
                        byKey.get(
                                        KekropMonitorConfigLoader.PREFIX
                                                + "."
                                                + KekropMonitorConfigLoader.KEY_PORT)
                                .defaultValue())
                .isEqualTo(String.valueOf(KekropMonitorConfig.DEFAULT_PORT));
        assertThat(
                        byKey.get(
                                        KekropMonitorConfigLoader.PREFIX
                                                + "."
                                                + KekropMonitorConfigLoader
                                                        .KEY_CHECK_TIMEOUT_SECONDS)
                                .defaultValue())
                .isEqualTo(String.valueOf(KekropMonitorConfig.DEFAULT_CHECK_TIMEOUT_SECONDS));
    }

    // Pins: MONITOR-DESCRIPTOR-2
    @Test
    void noMonitorKeyIsFlaggedSecret() {
        assertThat(monitorDescriptors())
                .allSatisfy(descriptor -> assertThat(descriptor.secret()).isFalse());
    }

    // Pins: MONITOR-DESCRIPTOR-2
    @Test
    void everyDescribedKeyCarriesANonBlankTypeAndDescription() {
        assertThat(monitorDescriptors())
                .allSatisfy(descriptor -> {
                    assertThat(descriptor.type()).isNotBlank();
                    assertThat(descriptor.description()).isNotBlank();
                });
    }
}
