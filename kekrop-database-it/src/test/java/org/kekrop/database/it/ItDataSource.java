package org.kekrop.database.it;

import java.io.PrintWriter;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.sql.Statement;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Logger;
import javax.sql.DataSource;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.database.core.connection.ConnectionPool;
import org.kekrop.database.testkit.ConnectionSettings;

/**
 * A minimal {@link DataSource} for the rig's suites that drive the core through an injected {@link
 * DataSource}: every {@link #getConnection} call is served from one small {@link ConnectionPool} shared
 * by the whole JVM (one per failsafe fork), so a test run crosses the host-mapped database port far
 * fewer times than one physical connect per operation. The pool is built lazily, on the first request,
 * from the {@link ConnectionSettings} {@link ItDatabaseSettings#resolve()} returns, through the pool's
 * public {@code (url, user, password, poolSize)} constructor ({@code DATABASE-IT-FIXTURE-6}).
 *
 * <p>A borrowed connection comes in the session state of a fresh connect, and its {@code close()}
 * restores that state (rolls back any open transaction, resets session settings, temporary tables and
 * advisory locks) and returns it to the pool instead of ending its physical session, so nothing a test
 * leaves behind reaches the next borrower or holds a lock while idle; a connection whose state cannot be
 * restored is aborted, never pooled. That is what {@code org.kekrop.database.core.connection.TransactionContext#withConnection}
 * needs: it borrows one connection per operation and closes it afterward, so the next {@code
 * CrudExecutor} call borrows a usable connection again ({@code DATABASE-IT-FIXTURE-7}).
 * {@link ItDatabaseSettings#open()} is deliberately not served from the pool: tests needing their own
 * concurrent physical connections (locks, races) keep opening them there. Test-only: every method
 * beyond {@link #getConnection} either delegates trivially or is simply never called by {@code
 * TransactionContext}.
 *
 * <p>{@code getConnection(String, String)} ignores its arguments and behaves like {@link
 * #getConnection()}. {@link #getParentLogger()} throws {@link SQLFeatureNotSupportedException}, {@link
 * #unwrap} throws {@link SQLException}, {@link #isWrapperFor} answers {@code false}, {@link
 * #getLogWriter} and {@link #getLoginTimeout} answer {@code null} and {@code 0}, and the setters are
 * no-ops.
 */
final class ItDataSource implements DataSource {

    /**
     * The shared pool's size. A test holds one connection through {@link PostgresItExtension} and a
     * transaction on this source borrows at most a couple more (an outer and a joined one), and the module
     * forbids parallel execution, so eight leaves ample headroom against a deadlock on the borrow while
     * staying small: connections are only opened lazily, as concurrent borrows actually need them.
     */
    static final int POOL_SIZE = 8;

    /**
     * The pools built so far, keyed by the settings they were built from; read and written only through
     * {@link #pool()}, which serializes on this class's monitor. A run resolves one set of settings, so
     * there is exactly one pool per JVM; the key exists so that {@code RigFailurePathsIT}, which swaps the
     * cached settings to drive the failure paths, borrows from a pool built for the swapped settings
     * instead of silently reusing the healthy one.
     */
    private static final @NotNull Map<ConnectionSettings, ConnectionPool> POOLS = new HashMap<>();

    private static synchronized @NotNull ConnectionPool pool() {
        ConnectionSettings settings = ItDatabaseSettings.resolve();
        return POOLS.computeIfAbsent(
                settings,
                key -> new ConnectionPool(key.jdbcUrl(), key.user(), key.password(), POOL_SIZE));
    }

    /**
     * Borrows one connection from the shared pool in the session state of a fresh connect; {@code
     * close()} restores that state again and returns the connection. The one entry point both this
     * {@link DataSource} and {@link PostgresItExtension} draw on ({@code DATABASE-IT-FIXTURE-6}), so every
     * borrower gets the same guarantee. A connection whose state cannot be restored is aborted - closed,
     * never pooled - so one poisoned connection cannot fail every later borrower.
     */
    static @NotNull Connection borrow() throws SQLException {
        Connection pooled = pool().getConnection();
        try {
            restoreFreshSessionState(pooled);
        } catch (SQLException | RuntimeException failure) {
            discard(pooled, failure);
            throw failure;
        }
        return (Connection)
                Proxy.newProxyInstance(
                        Connection.class.getClassLoader(),
                        new Class<?>[] {Connection.class},
                        new ReturningHandler(pooled));
    }

    /**
     * Gives a connection the session state of a fresh connect, whatever its previous user changed
     * ({@code DATABASE-IT-FIXTURE-1}): any open transaction is rolled back (as a statement of its own,
     * so an explicit {@code BEGIN} under autocommit, even an aborted one, is ended too), autocommit,
     * read-only and isolation return to the driver defaults, and one further server round trip drops
     * every session-scoped setting ({@code search_path}, {@code lock_timeout},
     * {@code default_transaction_read_only}, ...), temporary table, session advisory lock, notification
     * subscription and open cursor. Deliberately not {@code DISCARD ALL}: that also deallocates
     * server-side prepared statements behind the driver's back.
     */
    static void restoreFreshSessionState(@NotNull Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            // In autocommit mode with no open transaction the server only answers with a warning.
            statement.execute("ROLLBACK");
        }
        connection.setAutoCommit(true);
        connection.setReadOnly(false);
        // PostgreSQL's default isolation level.
        connection.setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);
        try (Statement statement = connection.createStatement()) {
            statement.execute(
                    "RESET ALL; DISCARD TEMP; UNLISTEN *; CLOSE ALL; SELECT pg_advisory_unlock_all()");
        }
        connection.clearWarnings();
    }

    /** Aborts a pooled connection (closed, never pooled); a failure to do so is attached to {@code failure}. */
    private static void discard(@NotNull Connection pooled, @NotNull Throwable failure) {
        try {
            pooled.abort(Runnable::run);
        } catch (SQLException | RuntimeException abortFailure) {
            failure.addSuppressed(abortFailure);
        }
    }

    /**
     * Returns {@code pooled} to the pool after restoring its fresh-connect state; when the restore
     * fails the connection is aborted instead, and the failure is swallowed (it is not the caller's to
     * handle: the connection is gone, and the pool opens a replacement on the next borrow).
     */
    static void returnToPool(@NotNull Connection pooled) throws SQLException {
        try {
            restoreFreshSessionState(pooled);
        } catch (SQLException | RuntimeException failure) {
            discard(pooled, failure);
            return;
        }
        pooled.close();
    }

    /**
     * The handler of the connection handed to a borrower: {@code close()} goes through {@link
     * #returnToPool} (at most once - a second {@code close()} would otherwise queue the same connection
     * twice), everything else, {@code abort} included, is the pooled connection's own.
     */
    private static final class ReturningHandler implements InvocationHandler {
        private final @NotNull Connection pooled;
        private final AtomicBoolean returned = new AtomicBoolean();

        ReturningHandler(@NotNull Connection pooled) {
            this.pooled = pooled;
        }

        @Override
        public Object invoke(Object proxy, @NotNull Method method, Object @Nullable [] args)
                throws Throwable {
            String name = method.getName();
            int argCount = (args == null) ? 0 : args.length;
            if ("equals".equals(name) && argCount == 1) {
                return proxy == args[0];
            }
            if ("hashCode".equals(name) && argCount == 0) {
                return System.identityHashCode(proxy);
            }
            if ("close".equals(name) && argCount == 0) {
                if (returned.compareAndSet(false, true)) {
                    returnToPool(pooled);
                }
                return null;
            }
            if ("abort".equals(name) && argCount == 1) {
                returned.set(true);
            }
            try {
                return method.invoke(pooled, args);
            } catch (InvocationTargetException e) {
                Throwable cause = e.getCause();
                throw (cause != null) ? cause : e;
            }
        }
    }

    @Override
    public @NotNull Connection getConnection() throws SQLException {
        return borrow();
    }

    @Override
    public @NotNull Connection getConnection(String username, String password) throws SQLException {
        return getConnection();
    }

    @Override
    public PrintWriter getLogWriter() {
        return null;
    }

    @Override
    public void setLogWriter(PrintWriter out) {
        // Not needed by this fixture.
    }

    @Override
    public void setLoginTimeout(int seconds) {
        // Not needed by this fixture.
    }

    @Override
    public int getLoginTimeout() {
        return 0;
    }

    @Override
    public Logger getParentLogger() throws SQLFeatureNotSupportedException {
        throw new SQLFeatureNotSupportedException(
                "ItDataSource does not support java.util.logging");
    }

    @Override
    public <T> T unwrap(Class<T> iface) throws SQLException {
        throw new SQLException("ItDataSource wraps nothing: " + iface);
    }

    @Override
    public boolean isWrapperFor(Class<?> iface) {
        return false;
    }
}
