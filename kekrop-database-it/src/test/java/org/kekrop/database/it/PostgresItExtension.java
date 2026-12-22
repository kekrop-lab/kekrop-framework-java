package org.kekrop.database.it;

import java.sql.Connection;
import java.sql.SQLException;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.extension.AfterEachCallback;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.extension.ParameterContext;
import org.junit.jupiter.api.extension.ParameterResolutionException;
import org.junit.jupiter.api.extension.ParameterResolver;
import org.kekrop.database.testkit.KekropDatabaseExtension;
import org.kekrop.database.testkit.SchemaReset;

/**
 * The rig's shared JUnit 5 fixture ({@code DATABASE-IT-FIXTURE-1}): borrows one {@link Connection} per
 * test method from the JVM-wide pool {@link ItDataSource} serves, against the live PostgreSQL addressed
 * by {@link ItDatabaseSettings}, resets its {@code public} schema before handing the connection to the
 * test, and closes the connection afterward, which returns it to the pool. {@link ItDataSource} gives
 * every borrower a connection in the session state of a fresh connect and restores that state again on
 * return, so no transaction, lock or setting survives into the next test.
 *
 * <h2>Why this Connection-shaped fixture still exists beside the published testkit</h2>
 *
 * <p>put this rig onto {@code kekrop-database-testkit}, and this class is the recorded seam
 * decision: its two <b>mechanisms</b> — settings resolution and the schema reset — now come from the
 * testkit ({@link ItDatabaseSettings}, {@link SchemaReset}), while its <b>shape</b> stays what this
 * module's {@code *IT} suites need, a {@code java.sql.Connection} against an empty schema.
 *
 * <p>The alternative — teaching {@link KekropDatabaseExtension} to resolve a {@code Connection} as well
 * — was rejected, and not merely on published-contract grounds: that fixture opens a {@link
 * org.kekrop.database.core.KekropDatabase} per test, which runs registrar discovery and schema
 * reconciliation over whatever is in {@code EntityRegistry}. The suites here deliberately assert against
 * a schema containing <i>only</i> what the test itself created — {@link SmokeIT}'s reset proof,
 * the {@code SchemaIntrospection*IT} suites, {@code SchemaReconciliationConvergenceIT} — so handing them
 * a reconciled schema would change what every one of them measures. Changing the tests to fit the tool
 * is how a migration quietly stops proving the thing it was migrated to prove.
 *
 * <p>{@link KekropDatabaseExtension} is nonetheless exercised against this same live database, by
 * {@link KekropDatabaseExtensionIT} — the published fixture's own oracle.
 *
 * <p>Schema reset: {@code DATABASE-IT-FIXTURE-5}.
 *
 * <p>Unreachable database: {@code DATABASE-IT-FIXTURE-4}.
 *
 * <p><b>Usage.</b> {@code @ExtendWith(PostgresItExtension.class)} on the test class, then a {@link
 * Connection}-typed parameter on any {@code @Test} method — resolved via {@link ParameterResolver}.
 *
 * <p>No parallelism: {@code DATABASE-IT-RUNNING-5}.
 */
public final class PostgresItExtension
        implements BeforeEachCallback, AfterEachCallback, ParameterResolver {

    private static final @NotNull ExtensionContext.Namespace NAMESPACE =
            ExtensionContext.Namespace.create(PostgresItExtension.class);
    private static final @NotNull String CONNECTION_KEY = "connection";

    @Override
    public void beforeEach(@NotNull ExtensionContext context) throws Exception {
        Connection connection = ItDataSource.borrow();
        try {
            SchemaReset.resetPublicSchema(connection);
        } catch (Throwable failure) {
            // The connection is only handed to afterEach via the Store below, so a failure here
            // must
            // dispose of it itself - otherwise it leaks, and a run of failures would exhaust the
            // shared
            // pool and turn one real failure into a cascade of failed borrows. It is aborted, not
            // closed:
            // close() would return a connection of unknown state to the pool, abort discards it
            // (DATABASE-IT-FIXTURE-2).
            try {
                connection.abort(Runnable::run);
            } catch (SQLException abortFailure) {
                failure.addSuppressed(abortFailure);
            }
            throw failure;
        }
        context.getStore(NAMESPACE).put(CONNECTION_KEY, connection);
    }

    @Override
    public void afterEach(@NotNull ExtensionContext context) throws Exception {
        Connection connection =
                context.getStore(NAMESPACE).remove(CONNECTION_KEY, Connection.class);
        if (connection != null) {
            connection.close();
        }
    }

    @Override
    public boolean supportsParameter(
            @NotNull ParameterContext parameterContext, @NotNull ExtensionContext extensionContext)
            throws ParameterResolutionException {
        return parameterContext.getParameter().getType() == Connection.class;
    }

    @Override
    public @NotNull Object resolveParameter(
            @NotNull ParameterContext parameterContext, @NotNull ExtensionContext extensionContext)
            throws ParameterResolutionException {
        Connection connection =
                extensionContext.getStore(NAMESPACE).get(CONNECTION_KEY, Connection.class);
        if (connection == null) {
            // Structurally unreachable through the public API - beforeEach always populates the
            // store
            // before any @Test method (and hence any parameter resolution) can run - but a
            // defensive
            // check here fails fast with an addressed message instead of an NPE deeper in the test
            // body.
            throw new ParameterResolutionException(
                    "PostgresItExtension.beforeEach did not populate the connection store - this "
                            + "indicates the extension's own lifecycle contract was violated.");
        }
        return connection;
    }
}
