package org.kekrop.web.idempotency;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.kekrop.database.testkit.KekropDatabaseExtension;
import org.kekrop.lifecycle.KekropModuleRegistry;

/**
 * What the module does at startup against a live PostgreSQL: {@code init} opens the store, which creates
 * the table when it is absent. The registry is the real, empty {@link KekropModuleRegistry}: the module
 * reads nothing from it, it opens the default database the fixture has already opened.
 */
// Pins WEB-IDEMPOTENCY-TABLE-3
// Pins WEB-IDEMPOTENCY-MODULE-1
class KekropIdempotencyModuleIT {

    @RegisterExtension static final KekropDatabaseExtension DATABASE = ItSupport.extension();

    @Test
    @DisplayName("init creates the table when it is absent, and the store is usable afterwards")
    void initCreatesTheTable() {
        assertThat(ItSupport.tableExists(DATABASE.settings(), ItSupport.KEY_TABLE)).isFalse();

        new KekropIdempotencyModule().init(KekropModuleRegistry.builder().build());

        assertThat(ItSupport.tableExists(DATABASE.settings(), ItSupport.KEY_TABLE)).isTrue();
        KekropIdempotencyStore store =
                KekropIdempotencyStore.open(
                        new KekropIdempotencyConfig(
                                null,
                                KekropIdempotencyConfig.DEFAULT_WAIT_TIMEOUT_SECONDS,
                                KekropIdempotencyConfig.DEFAULT_CLEANUP_INTERVAL_MINUTES));
        IdempotentResponse response = ItSupport.response(201, "ok", null, null);
        assertThat(
                        ItSupport.execute(
                                store,
                                "POST /x",
                                "alice",
                                UUID.randomUUID(),
                                Duration.ofHours(1),
                                () -> response))
                .isEqualTo(response);
    }

    @Test
    @DisplayName("init on an existing table keeps its records")
    void initKeepsAnExistingTable() {
        KekropIdempotencyStore store =
                KekropIdempotencyStore.open(
                        new KekropIdempotencyConfig(
                                null,
                                KekropIdempotencyConfig.DEFAULT_WAIT_TIMEOUT_SECONDS,
                                KekropIdempotencyConfig.DEFAULT_CLEANUP_INTERVAL_MINUTES));
        ItSupport.execute(
                store,
                "POST /x",
                "alice",
                UUID.randomUUID(),
                Duration.ofHours(1),
                () -> ItSupport.response(201, "ok", null, null));

        new KekropIdempotencyModule().init(KekropModuleRegistry.builder().build());

        assertThat(ItSupport.count(DATABASE.settings(), ItSupport.KEY_TABLE)).isEqualTo(1L);
    }

    @Test
    @DisplayName(
            "store() returns the store init opened, the same instance on every call, and it runs routes")
    void storeReturnsTheOpenedStore() {
        new KekropIdempotencyModule().init(KekropModuleRegistry.builder().build());

        KekropIdempotencyStore first = KekropIdempotencyModule.store();
        KekropIdempotencyStore second = KekropIdempotencyModule.store();

        assertThat(first).isNotNull().isSameAs(second);
        IdempotentResponse response = ItSupport.response(201, "ok", null, null);
        UUID key = UUID.randomUUID();
        assertThat(
                        ItSupport.execute(
                                first,
                                "POST /x",
                                "alice",
                                key,
                                Duration.ofHours(1),
                                () -> response))
                .isEqualTo(response);
        assertThat(
                        ItSupport.execute(
                                        second,
                                        "POST /x",
                                        "alice",
                                        key,
                                        Duration.ofHours(1),
                                        () -> {
                                            throw new AssertionError(
                                                    "a replay must not run the route");
                                        })
                                .replayed())
                .isTrue();
    }
}
