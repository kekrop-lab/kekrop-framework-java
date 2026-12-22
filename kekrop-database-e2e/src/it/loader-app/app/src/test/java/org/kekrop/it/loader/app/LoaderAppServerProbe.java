package org.kekrop.it.loader.app;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;

import org.jetbrains.annotations.NotNull;

/**
 * Measures the real PostgreSQL server's own {@code pg_stat_activity} directly — the mechanism Task
 * demands ("verified against the real server ... never by trusting a flag") for
 * proving a rolled-back {@link org.kekrop.lifecycle.KekropLifecycle#start} actually closed the
 * connection(s) {@link org.kekrop.database.core.KekropDatabaseModule}'s owned pool opened, rather than
 * merely deregistering an in-memory object.
 *
 * <p>Every backend counted here shares this sandbox's own single JDBC user/database ("you hold the exclusive lease" precondition on the shared PostgreSQL instance — see the dispatch
 * prompt this Task was run), so a plain {@code count(*)} restricted to {@code
 * current_database}/{@code current_user} is unambiguous: the ONLY backends it can count are this
 * test JVM's own monitor connection plus whatever {@link org.kekrop.database.core.connection.ConnectionPool}
 * still has physically open.
 */
final class LoaderAppServerProbe {

    private static final @NotNull String COUNT_SQL =
            "SELECT count(*) FROM pg_stat_activity WHERE datname = current_database() AND usename = current_user";

    private LoaderAppServerProbe() {
    }

    /**
     * Counts backends on the server right now, including the caller's own {@code monitorConnection}.
     */
    static int countBackendConnections(@NotNull Connection monitorConnection) throws SQLException {
        try (PreparedStatement statement = monitorConnection.prepareStatement(COUNT_SQL);
             ResultSet resultSet = statement.executeQuery()) {
            resultSet.next();
            return resultSet.getInt(1);
        }
    }

    /**
     * Polls {@link #countBackendConnections(Connection)} until it equals {@code expected} or {@code
     * timeout} elapses, failing loudly with the last observed count rather than silently trusting a
     * single, possibly-too-early read. {@link
     * org.kekrop.database.core.connection.ConnectionPool#closeAll()} aborts every tracked connection
     * synchronously (its {@code Executor} is {@code Runnable::run}), so this is expected to converge
     * almost immediately — the short poll only absorbs the server's own time to notice a closed socket.
     */
    static void awaitBackendConnectionCount(@NotNull Connection monitorConnection, int expected,
                                             @NotNull Duration timeout) throws SQLException, InterruptedException {
        long deadlineNanos = System.nanoTime() + timeout.toNanos();
        int lastObserved = countBackendConnections(monitorConnection);
        while (lastObserved != expected && System.nanoTime() < deadlineNanos) {
            Thread.sleep(50);
            lastObserved = countBackendConnections(monitorConnection);
        }
        if (lastObserved != expected) {
            throw new AssertionError("Expected " + expected + " backend connection(s) for this sandbox's own "
                    + "(datname, user) on the real server, but observed " + lastObserved + " after " + timeout
                    + " — the database was not actually closed against the real server.");
        }
    }
}
