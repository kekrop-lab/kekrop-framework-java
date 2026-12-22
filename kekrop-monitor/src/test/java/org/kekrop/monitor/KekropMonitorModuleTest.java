package org.kekrop.monitor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;
import org.junit.jupiter.api.Test;
import org.kekrop.lifecycle.KekropMissingRegistryEntryException;
import org.kekrop.lifecycle.KekropModuleRegistry;
import org.kekrop.monitor.config.KekropMonitorConfig;

/**
 * Oracle for {@link KekropMonitorModule} itself: identity, the run-first declaration
 *, the {@code monitor.enabled=false} short-circuit (no port opened, {@link
 * KekropMonitorModule#boundPort()} stays empty), and config-resolution precedence (a registry entry
 * always wins over the classpath fallback — mirrors {@code KekropWebModuleTest}).
 * <p>
 * A scenario that needs a real {@code monitor.enabled=true} port opened (and therefore a real
 * {@code KekropRunningModules} entry, obtainable only through a genuine {@code KekropLifecycle} run) is
 * covered by {@code KekropMonitorEndToEndTest} instead — this class never opens a real port.
 */
class KekropMonitorModuleTest {

    // Pins: MONITOR-MODULE-1
    @Test
    void idIsTheDocumentedConstant() {
        assertThat(new KekropMonitorModule().id()).isEqualTo(KekropMonitorModule.ID);
        assertThat(KekropMonitorModule.ID).isEqualTo("kekrop-monitor");
    }

    // Pins: MONITOR-MODULE-1
    @Test
    void declaresItselfRunFirst() {
        assertThat(new KekropMonitorModule().first()).isTrue();
    }

    // Pins: MONITOR-MODULE-3
    @Test
    void boundPortIsEmptyBeforeInit() {
        assertThat(new KekropMonitorModule().boundPort()).isEmpty();
    }

    // Pins: MONITOR-MODULE-4
    @Test
    void disabledConfigOpensNoPortAndNeverTouchesTheRegistryForRunningModules() {
        // KekropRunningModules is deliberately absent from this registry: init() must return before
        // it
        // is ever read, or this call would fail with KekropMissingRegistryEntryException instead of
        // proving the short-circuit.
        KekropModuleRegistry registry =
                KekropModuleRegistry.builder()
                        .put(KekropMonitorConfig.class, new KekropMonitorConfig(false, 0, 2))
                        .build();
        KekropMonitorModule module = new KekropMonitorModule();

        module.init(registry);

        assertThat(module.boundPort()).isEmpty();

        // A harmless no-op: shutdown() must not throw when init() never opened a server.
        module.shutdown();
    }

    // Pins: MONITOR-MODULE-5
    @Test
    void resolveConfigPrefersARegistryEntryOverTheClasspathFallback() {
        KekropMonitorConfig fromRegistry = new KekropMonitorConfig(false, 12345, 9);
        KekropModuleRegistry registry =
                KekropModuleRegistry.builder().put(KekropMonitorConfig.class, fromRegistry).build();

        KekropMonitorConfig resolved =
                KekropMonitorModule.resolveConfig(registry, getClass().getClassLoader(), Map.of());

        assertThat(resolved).isEqualTo(fromRegistry);
    }

    // Pins: MONITOR-MODULE-5
    @Test
    void resolveConfigFallsBackToTheClasspathSourceWhenTheRegistryCarriesNoEntry() {
        KekropModuleRegistry registry = KekropModuleRegistry.builder().build();

        // No 'kekrop.properties' resource on the real test classpath under this prefix, and an
        // explicit
        // empty environment, so the result must be exactly the framework defaults.
        KekropMonitorConfig resolved =
                KekropMonitorModule.resolveConfig(registry, getClass().getClassLoader(), Map.of());

        assertThat(resolved).isEqualTo(KekropMonitorConfig.defaults());
    }

    // Pins: MONITOR-MODULE-9
    @Test
    void enabledInitWithoutTheRunningModulesEntryThrowsAndOpensNoPort() {
        KekropModuleRegistry registry =
                KekropModuleRegistry.builder()
                        .put(KekropMonitorConfig.class, new KekropMonitorConfig(true, 0, 2))
                        .build();
        KekropMonitorModule module = new KekropMonitorModule();

        assertThatThrownBy(() -> module.init(registry))
                .isInstanceOf(KekropMissingRegistryEntryException.class);

        assertThat(module.boundPort()).isEmpty();
    }
}
