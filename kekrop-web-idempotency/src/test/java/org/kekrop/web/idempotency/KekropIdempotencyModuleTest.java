package org.kekrop.web.idempotency;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import java.util.ServiceLoader;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.database.core.KekropDatabaseModule;
import org.kekrop.lifecycle.KekropModule;
import org.kekrop.lifecycle.KekropModuleRegistry;

/**
 * The lifecycle participant of the module, with no database: its id, its order after the database module,
 * its discovery through the {@code KekropModule} ServiceLoader, and the startup failure of a bad
 * configuration value. The table creation in {@code init} needs a database and is
 * {@code KekropIdempotencyModuleIT}.
 */
// Pins WEB-IDEMPOTENCY-CONFIG-2
// Pins WEB-IDEMPOTENCY-TABLE-3
// Pins WEB-IDEMPOTENCY-MODULE-1
@DisplayName("KekropIdempotencyModule")
class KekropIdempotencyModuleTest {

    @Test
    @DisplayName("its id is the documented constant")
    void idIsTheConstant() {
        assertThat(new KekropIdempotencyModule().id())
                .isEqualTo(KekropIdempotencyModule.ID)
                .isEqualTo("kekrop-web-idempotency");
    }

    @Test
    @DisplayName("it starts after the database module")
    void startsAfterTheDatabaseModule() {
        assertThat(new KekropIdempotencyModule().after()).contains(KekropDatabaseModule.class);
    }

    @Test
    @DisplayName("it is discoverable through the KekropModule ServiceLoader")
    void isDiscoveredThroughTheServiceLoader() {
        List<Class<?>> providers =
                ServiceLoader.load(KekropModule.class).stream()
                        .<Class<?>>map(ServiceLoader.Provider::type)
                        .toList();

        assertThat(providers).contains(KekropIdempotencyModule.class);
    }

    @Test
    @DisplayName(
            "a bad configuration value fails init naming the key and the value, before any database is touched")
    void badConfigurationFailsStartupNamingTheKey() {
        KekropModuleRegistry registry = KekropModuleRegistry.builder().build();

        assertThatThrownBy(() ->
                        new KekropIdempotencyModule()
                                .init(
                                        registry,
                                        KekropIdempotencyModuleTest.class.getClassLoader(),
                                        Map.of(
                                                "WEB_IDEMPOTENCY_CLEANUP_INTERVAL_MINUTES",
                                                "hourly")))
                .isInstanceOf(KekropIdempotencyException.class)
                .hasMessageContaining("cleanup-interval-minutes")
                .hasMessageContaining("hourly");
    }

    @Test
    @DisplayName("a wait above the lock_timeout bound fails init naming the key")
    void tooLongWaitFailsStartupNamingTheKey() {
        KekropModuleRegistry registry = KekropModuleRegistry.builder().build();

        assertThatThrownBy(() ->
                        new KekropIdempotencyModule()
                                .init(
                                        registry,
                                        KekropIdempotencyModuleTest.class.getClassLoader(),
                                        Map.of("WEB_IDEMPOTENCY_WAIT_TIMEOUT_SECONDS", "3000000")))
                .isInstanceOf(KekropIdempotencyException.class)
                .hasMessageContaining("wait-timeout-seconds");
    }

    @Test
    @DisplayName(
            "store() before the module has been initialised throws, naming the module and the startup order")
    void storeBeforeInitialisationThrows() {
        assertThatThrownBy(KekropIdempotencyModule::store)
                .isInstanceOf(KekropIdempotencyException.class)
                .hasMessageContaining("kekrop-web-idempotency")
                .hasMessageContaining("not initialised yet")
                .hasMessageContaining("startup order");
    }

    @Test
    @DisplayName("a failed initialisation leaves no store behind: store() still throws")
    void aFailedInitialisationLeavesNoStore() {
        KekropModuleRegistry registry = KekropModuleRegistry.builder().build();
        assertThatThrownBy(() ->
                        new KekropIdempotencyModule()
                                .init(
                                        registry,
                                        KekropIdempotencyModuleTest.class.getClassLoader(),
                                        Map.of(
                                                "WEB_IDEMPOTENCY_CLEANUP_INTERVAL_MINUTES",
                                                "hourly")))
                .isInstanceOf(KekropIdempotencyException.class);

        assertThatThrownBy(KekropIdempotencyModule::store)
                .isInstanceOf(KekropIdempotencyException.class)
                .hasMessageContaining("not initialised yet");
    }
}
