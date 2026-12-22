package org.kekrop.web.idempotency;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.kekrop.database.core.KekropDatabase;
import org.kekrop.database.core.config.KekropDatabaseConfig;
import org.kekrop.database.core.config.SchemaChangesMode;
import org.kekrop.database.testkit.ConnectionSettings;
import org.kekrop.database.testkit.KekropDatabaseExtension;

/**
 * The claim sets {@code lock_timeout} to the configured wait for its own transaction and puts the previous
 * value back right after the claim (WAIT-4), so the route's own statements are not bound by the wait. The
 * route reads the setting itself. To make the previous value visible, the store runs on a second database
 * with a pool of exactly one connection, whose session {@code lock_timeout} is set to a distinctive
 * {@value #SESSION_VALUE}: a restore to "0" or a missing restore (the 30 s wait) would both show.
 */
// Pins WEB-IDEMPOTENCY-WAIT-4
class IdempotencyLockTimeoutIT {

    @RegisterExtension static final KekropDatabaseExtension DATABASE = ItSupport.extension();

    private static final String NAME = "idem-lock-timeout";
    private static final String ROUTE = "POST /orders";
    private static final Duration KEEP = Duration.ofHours(1);
    private static final String SESSION_VALUE = "7s";

    private KekropDatabase single;
    private KekropIdempotencyStore store;

    @BeforeEach
    void openStoreOnASingleConnectionDatabase() {
        ConnectionSettings settings = DATABASE.settings();
        single =
                KekropDatabase.open(
                        new KekropDatabaseConfig(
                                settings.jdbcUrl(),
                                settings.user(),
                                settings.password(),
                                null,
                                NAME,
                                "lt_",
                                1,
                                false,
                                SchemaChangesMode.AUTO));
        single.execute("SET lock_timeout = '" + SESSION_VALUE + "'");
        store =
                KekropIdempotencyStore.open(
                        new KekropIdempotencyConfig(
                                NAME,
                                30,
                                KekropIdempotencyConfig.DEFAULT_CLEANUP_INTERVAL_MINUTES));
    }

    @AfterEach
    void closeTheSingleConnectionDatabase() {
        single.close();
    }

    private @NotNull String lockTimeout() {
        return String.valueOf(
                single.query("SELECT current_setting('lock_timeout') AS value")
                        .getFirst()
                        .getString("value"));
    }

    @Test
    @DisplayName("the fixture really carries the session value, so the checks below are meaningful")
    void sessionValueIsInPlace() {
        assertThat(lockTimeout()).isEqualTo(SESSION_VALUE);
    }

    @Test
    @DisplayName("on a first call the route sees the value the connection had, not the 30 s wait")
    void firstCallRestoresThePreviousValue() {
        AtomicReference<String> inRoute = new AtomicReference<>();

        ItSupport.execute(
                store,
                ROUTE,
                "alice",
                UUID.randomUUID(),
                KEEP,
                () -> {
                    inRoute.set(lockTimeout());
                    return ItSupport.response(201, "ok", null, null);
                });

        assertThat(inRoute).hasValue(SESSION_VALUE);
    }

    @Test
    @DisplayName("when the claim replaces an expired row, the route sees the previous value too")
    void replacingAnExpiredRowRestoresThePreviousValue() throws InterruptedException {
        UUID key = UUID.randomUUID();
        ItSupport.execute(
                store,
                ROUTE,
                "alice",
                key,
                Duration.ofMillis(100),
                () -> ItSupport.response(200, "old", null, null));
        Thread.sleep(400);
        AtomicReference<String> inRoute = new AtomicReference<>();

        ItSupport.execute(
                store,
                ROUTE,
                "alice",
                key,
                KEEP,
                () -> {
                    inRoute.set(lockTimeout());
                    return ItSupport.response(200, "new", null, null);
                });

        assertThat(inRoute).hasValue(SESSION_VALUE);
    }

    @Test
    @DisplayName("a call that fails in its route leaves the connection with its own value")
    void failedCallLeavesTheSessionValue() {
        UUID key = UUID.randomUUID();

        try {
            ItSupport.execute(
                    store,
                    ROUTE,
                    "alice",
                    key,
                    KEEP,
                    () -> {
                        throw new IllegalStateException("route failed");
                    });
        } catch (IllegalStateException expected) {
            // the rollback ends the transaction-local setting
        }

        assertThat(lockTimeout()).isEqualTo(SESSION_VALUE);
    }
}
