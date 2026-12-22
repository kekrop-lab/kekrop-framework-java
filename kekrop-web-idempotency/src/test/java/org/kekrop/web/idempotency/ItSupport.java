package org.kekrop.web.idempotency;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import java.util.function.Supplier;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.database.testkit.ConnectionSettings;
import org.kekrop.database.testkit.KekropDatabaseExtension;

/**
 * What every integration test of this module shares: the PostgreSQL fixture (three environment
 * variables, falling back to a container the testkit starts itself, as {@code kekrop-database-it} does)
 * and a few raw-JDBC reads. The reads go over a separate connection, so a count taken while a
 * transaction is open is a real isolation check and not a connection reading its own writes.
 */
final class ItSupport {

    /** The default table name of the store: the default prefix of the testkit database plus the suffix. */
    static final @NotNull String KEY_TABLE = "kekrop_idempotency_key";

    /**
     * How long a test waits for another thread or for the database to reach an observable state. Generous
     * on purpose: it is a bound for a hung run, not a pace, and every wait returns the moment its
     * condition holds, so a host stall costs time and not a false failure.
     */
    static final long PATIENCE_SECONDS = 45;

    private ItSupport() {}

    /**
     * Fails a test whose blocked second call finished before any backend was seen waiting on a lock. When
     * the call finished by throwing, that failure is the real finding (a failed connect, say), so it is
     * the cause of the error and not hidden behind the generic message.
     */
    static void failBlockedCallFinished(@NotNull java.util.concurrent.Future<?> blockedCall) {
        try {
            blockedCall.get();
        } catch (java.util.concurrent.ExecutionException e) {
            throw new AssertionError(
                    "The second call failed before it waited on a lock: " + e.getCause(),
                    e.getCause());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AssertionError(
                    "Interrupted while reading the outcome of the second call.", e);
        }
        throw new AssertionError(
                "The second call finished without waiting on a lock: it did not wait on the "
                        + "unique index.");
    }

    /** The request target the tests use when the target is not what they are about. */
    static final @NotNull String TARGET = "/orders";

    /** A fresh route response, never a replay, whose only headers are the given Content-Type and Location. */
    static @NotNull IdempotentResponse response(
            int status,
            @Nullable String body,
            @Nullable String contentType,
            @Nullable String location) {
        Map<String, List<String>> headers = new LinkedHashMap<>();
        if (contentType != null) {
            headers.put("Content-Type", List.of(contentType));
        }
        if (location != null) {
            headers.put("Location", List.of(location));
        }
        return new IdempotentResponse(status, body, headers, false);
    }

    /** What a replay of {@code stored} looks like: the same status, body and headers, flagged as a replay. */
    static @NotNull IdempotentResponse replayOf(@NotNull IdempotentResponse stored) {
        return new IdempotentResponse(stored.status(), stored.body(), stored.headers(), true);
    }

    /** {@code execute} with the default target and an empty body. */
    static @NotNull IdempotentResponse execute(
            @NotNull KekropIdempotencyStore store,
            @NotNull String routeId,
            @NotNull String scope,
            @NotNull UUID key,
            @NotNull Duration keep,
            @NotNull Supplier<@NotNull IdempotentResponse> route) {
        return store.execute(routeId, scope, key, keep, TARGET, new byte[0], route);
    }

    /** A fresh fixture opening the default-named {@code KekropDatabase} with the default prefix. */
    static @NotNull KekropDatabaseExtension extension() {
        return KekropDatabaseExtension.builder()
                .jdbcUrlVariable("KEKROP_IT_JDBC_URL")
                .userVariable("KEKROP_IT_DB_USER")
                .passwordVariable("KEKROP_IT_DB_PASSWORD")
                .build();
    }

    /** Guards {@link #shared} and {@link #sharedFor}. */
    private static final Object CONNECTION_LOCK = new Object();

    /** The one raw-JDBC connection the read helpers reuse; replaced when the settings change. */
    private static Connection shared;

    /** The settings {@link #shared} was opened for. */
    private static ConnectionSettings sharedFor;

    static {
        Runtime.getRuntime()
                .addShutdownHook(
                        new Thread(() -> {
                            synchronized (CONNECTION_LOCK) {
                                closeShared();
                            }
                        }));
    }

    /**
     * The shared read connection for {@code settings}: opened once with SSL negotiation off (the fixture
     * PostgreSQL is local, and the negotiation is what stalls under load) and reused by every helper, so a
     * read never pays for a fresh handshake. A change of settings (a new container) closes the old
     * connection and opens a new one. It is separate from every connection the store uses, so a read taken
     * while a transaction is open stays a real isolation check. Callers hold {@link #CONNECTION_LOCK}.
     */
    private static @NotNull Connection readConnection(@NotNull ConnectionSettings settings)
            throws SQLException {
        if (shared != null && settings.equals(sharedFor) && !shared.isClosed()) {
            return shared;
        }
        closeShared();
        Properties properties = new Properties();
        properties.setProperty("sslmode", "disable");
        if (settings.user() != null) {
            properties.setProperty("user", settings.user());
        }
        if (settings.password() != null) {
            properties.setProperty("password", settings.password());
        }
        shared = DriverManager.getConnection(settings.jdbcUrl(), properties);
        sharedFor = settings;
        return shared;
    }

    private static void closeShared() {
        if (shared != null) {
            try {
                shared.close();
            } catch (SQLException ignored) {
                // the connection is being discarded; nothing depends on a clean close
            }
            shared = null;
            sharedFor = null;
        }
    }

    /** The row count of {@code table}, read on a connection separate from the store's. */
    @SuppressWarnings(
            "resource") // the shared per-JVM read connection; closeShared() owns its close
    static long count(@NotNull ConnectionSettings settings, @NotNull String table) {
        synchronized (CONNECTION_LOCK) {
            try (Statement statement = readConnection(settings).createStatement();
                    ResultSet rows = statement.executeQuery("SELECT count(*) FROM " + table)) {
                rows.next();
                return rows.getLong(1);
            } catch (SQLException e) {
                throw new AssertionError("Counting the rows of " + table + " failed.", e);
            }
        }
    }

    /** Whether a table of that exact name exists in the {@code public} schema. */
    static boolean tableExists(@NotNull ConnectionSettings settings, @NotNull String table) {
        return !firstColumn(
                        settings,
                        "SELECT table_name FROM information_schema.tables "
                                + "WHERE table_schema = 'public' AND table_name = '"
                                + table
                                + "'")
                .isEmpty();
    }

    /** The first column of every row {@code sql} returns, as text. */
    @SuppressWarnings(
            "resource") // the shared per-JVM read connection; closeShared() owns its close
    static @NotNull List<String> firstColumn(
            @NotNull ConnectionSettings settings, @NotNull String sql) {
        List<String> values = new ArrayList<>();
        synchronized (CONNECTION_LOCK) {
            try (Statement statement = readConnection(settings).createStatement();
                    ResultSet rows = statement.executeQuery(sql)) {
                while (rows.next()) {
                    values.add(rows.getString(1));
                }
            } catch (SQLException e) {
                throw new AssertionError("Query failed: " + sql, e);
            }
        }
        return values;
    }
}
