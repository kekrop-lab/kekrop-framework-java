package org.kekrop.it.se.strictmode;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.extension.AfterEachCallback;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.extension.ParameterContext;
import org.junit.jupiter.api.extension.ParameterResolutionException;
import org.junit.jupiter.api.extension.ParameterResolver;

/**
 * This sandbox's own minimal schema-reset fixture — the identical duplication convention {@code
 * sample-app}'s own {@code SchemaResetExtension} already established. Opens one fresh {@link Connection}
 * per test method against the live PostgreSQL addressed by {@link SeEvoItConnectionConfig#fromEnvironment()},
 * resets its {@code public} schema as two separate statements before handing the connection to the test,
 * and closes it afterward.
 */
public final class SchemaResetExtension implements BeforeEachCallback, AfterEachCallback, ParameterResolver {

    private static final @NotNull ExtensionContext.Namespace NAMESPACE =
            ExtensionContext.Namespace.create(SchemaResetExtension.class);
    private static final @NotNull String CONNECTION_KEY = "connection";

    @Override
    public void beforeEach(@NotNull ExtensionContext context) throws Exception {
        SeEvoItConnectionConfig config = SeEvoItConnectionConfig.fromEnvironment();
        Connection connection = DriverManager.getConnection(config.jdbcUrl(), config.user(), config.password());
        try {
            resetSchema(connection);
        } catch (Throwable failure) {
            try {
                connection.close();
            } catch (SQLException closeFailure) {
                failure.addSuppressed(closeFailure);
            }
            throw failure;
        }
        context.getStore(NAMESPACE).put(CONNECTION_KEY, connection);
    }

    @Override
    public void afterEach(@NotNull ExtensionContext context) throws Exception {
        Connection connection = context.getStore(NAMESPACE).remove(CONNECTION_KEY, Connection.class);
        if (connection != null) {
            connection.close();
        }
    }

    @Override
    public boolean supportsParameter(@NotNull ParameterContext parameterContext,
                                      @NotNull ExtensionContext extensionContext) throws ParameterResolutionException {
        return parameterContext.getParameter().getType() == Connection.class;
    }

    @Override
    public @NotNull Object resolveParameter(@NotNull ParameterContext parameterContext,
                                             @NotNull ExtensionContext extensionContext)
            throws ParameterResolutionException {
        Connection connection = extensionContext.getStore(NAMESPACE).get(CONNECTION_KEY, Connection.class);
        if (connection == null) {
            throw new ParameterResolutionException(
                    "SchemaResetExtension.beforeEach did not populate the connection store - this "
                            + "indicates the extension's own lifecycle contract was violated.");
        }
        return connection;
    }

    private static void resetSchema(@NotNull Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("DROP SCHEMA IF EXISTS public CASCADE");
            statement.execute("CREATE SCHEMA public");
        }
    }
}
