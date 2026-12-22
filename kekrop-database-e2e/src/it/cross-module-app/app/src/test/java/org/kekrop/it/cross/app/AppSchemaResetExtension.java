package org.kekrop.it.cross.app;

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
 * This module's own minimal schema-reset fixture, copied (not shared as a dependency, per {@link
 * AppConnectionConfig}'s own javadoc) from {@code entity-module}'s {@code
 * CrossModuleSchemaResetExtension} / {@code sample-app}'s {@code SchemaResetExtension} (plan).
 *
 * <p>Opens one fresh {@link Connection} per test method against the live PostgreSQL addressed by
 * {@link AppConnectionConfig#fromEnvironment}, resets its {@code public} schema as two separate
 * statements ({@code DROP SCHEMA IF EXISTS public CASCADE} then {@code CREATE SCHEMA public} — never a
 * single semicolon-joined string) before handing the connection to the test, and closes it afterward.
 */
public final class AppSchemaResetExtension
        implements BeforeEachCallback, AfterEachCallback, ParameterResolver {

    private static final @NotNull ExtensionContext.Namespace NAMESPACE =
            ExtensionContext.Namespace.create(AppSchemaResetExtension.class);
    private static final @NotNull String CONNECTION_KEY = "connection";

    @Override
    public void beforeEach(@NotNull ExtensionContext context) throws Exception {
        AppConnectionConfig config = AppConnectionConfig.fromEnvironment();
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
                    "AppSchemaResetExtension.beforeEach did not populate the connection store - this "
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
