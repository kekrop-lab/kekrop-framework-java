package org.kekrop.it.sample;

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
 * This sandbox's own minimal schema-reset fixture (plan) — deliberately NOT a dependency on
 * {@code kekrop-database-it} (that module is {@code maven.install.skip}, so it cannot be seeded into this
 * sandbox's isolated invoker {@code it-repo}); this is a standalone re-implementation of the same idea, at
 * the scale this sandbox needs.
 *
 * <p>Opens one fresh {@link Connection} per test method against the live PostgreSQL addressed by {@link
 * SampleItConnectionConfig#fromEnvironment}, resets its {@code public} schema as two separate statements
 * ({@code DROP SCHEMA IF EXISTS public CASCADE} then {@code CREATE SCHEMA public} — never a single
 * semicolon-joined string) before handing the connection to the test, and closes it afterward.
 *
 * <p><b>Usage.</b> {@code @ExtendWith(SchemaResetExtension.class)} on the test class, then a {@link
 * Connection}-typed parameter on any {@code @Test} method that needs to inspect the database directly
 * (outside the {@code KekropDatabase} API under test) — e.g. confirming a table's presence/absence via
 * {@code information_schema}.
 */
public final class SchemaResetExtension implements BeforeEachCallback, AfterEachCallback, ParameterResolver {

    private static final @NotNull ExtensionContext.Namespace NAMESPACE =
            ExtensionContext.Namespace.create(SchemaResetExtension.class);
    private static final @NotNull String CONNECTION_KEY = "connection";

    @Override
    public void beforeEach(@NotNull ExtensionContext context) throws Exception {
        SampleItConnectionConfig config = SampleItConnectionConfig.fromEnvironment();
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
