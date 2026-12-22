package org.kekrop.database.testkit;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * Puts a test database back to an empty {@code public} schema: {@code DROP
 * SCHEMA IF EXISTS public CASCADE} followed by {@code CREATE SCHEMA public}.
 *
 * <p>Two statements: {@code DATABASE-TESTKIT-RESET-4}.
 *
 * <p>Destructive by intent: {@code DATABASE-TESTKIT-RESET-5}.
 *
 * <p>The SQL is PostgreSQL-shaped, matching the framework's only dialect today. A second dialect would
 * need its own reset, and this class is where that fork would go.
 */
public final class SchemaReset {

    private SchemaReset() {}

    /**
     * Opens a connection to {@code settings} via {@link ConnectionSettings#openConnection()}, resets its
     * {@code public} schema, and closes the connection again — the whole operation, for a caller that
     * has no connection of its own.
     *
     * @param settings where to connect
     * @throws NullPointerException   if {@code settings} is {@code null}
     * @throws KekropTestkitException if the database cannot be reached or the reset fails; the message
     *                                names the JDBC URL, since "connection refused" with no address in
     *                                it is the least useful diagnostic in this whole path
     */
    public static void resetPublicSchema(@NotNull ConnectionSettings settings) {
        Objects.requireNonNull(settings, "settings");
        try (Connection connection = settings.openConnection()) {
            resetPublicSchema(connection);
        } catch (SQLException e) {
            throw new KekropTestkitException(
                    "Could not reset the 'public' schema of "
                            + settings.jdbcUrl()
                            + ": "
                            + e.getMessage(),
                    e);
        }
    }

    /**
     * Resets the {@code public} schema on a connection the caller owns and will close itself.
     *
     * @param connection an open connection to the test database; it stays open, only the statement is
     *                   closed
     * @throws NullPointerException if {@code connection} is {@code null}
     * @throws SQLException         if either statement fails — propagated unchanged, because a caller
     *                              holding its own connection is already in JDBC's world and is better
     *                              served by the driver's own exception than by a wrapper
     *                              ({@code DATABASE-TESTKIT-RESET-2})
     */
    public static void resetPublicSchema(@NotNull Connection connection) throws SQLException {
        Objects.requireNonNull(connection, "connection");
        try (Statement statement = connection.createStatement()) {
            statement.execute("DROP SCHEMA IF EXISTS public CASCADE");
            statement.execute("CREATE SCHEMA public");
        }
    }
}
