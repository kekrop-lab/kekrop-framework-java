package org.kekrop.database.core.connection;

import java.sql.Connection;
import java.sql.SQLException;
import org.jetbrains.annotations.NotNull;

/**
 * Opens one physical {@link Connection} ({@code DATABASE-CORE-POOL-1}): the seam
 * {@link ConnectionPool} calls instead of {@link java.sql.DriverManager} directly, so the pool's
 * borrow/release/timeout/replace-on-dead mechanics are exercisable in tests against a fake {@link
 * Connection}, with no real JDBC driver on the classpath — {@code kekrop-database-core} never depends
 * on one ({@code DATABASE-CORE-POOL-1}).
 */
@FunctionalInterface
public interface ConnectionFactory {

    /**
     * Opens a new physical connection.
     *
     * @return a newly opened connection, never {@code null}
     * @throws SQLException if the connection attempt fails
     */
    @NotNull
    Connection create() throws SQLException;
}
