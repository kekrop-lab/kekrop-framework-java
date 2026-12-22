package org.kekrop.database.core.connection;

import java.io.PrintWriter;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.time.Duration;
import java.util.Collections;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import javax.sql.DataSource;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.metrics.KekropMetrics;

/**
 * The core-owned minimal connection pool ({@code DATABASE-CORE-POOL-1}): the
 * default {@link DataSource} {@code KekropDatabase.open(cfg)} builds when the caller injects none.
 *
 * <p>Scope of the pool: {@code DATABASE-CORE-POOL-1}.
 *
 * <p><b>{@link #getConnection} returns a dynamic {@link Proxy}</b> over the physical {@link
 * Connection}: {@code close} on it returns the physical connection to the pool instead of closing it,
 * and {@code abort(Executor)} permanently discards it — the "closed, never pooled" connection-hygiene
 * path {@link TransactionContext} uses after a commit/rollback that itself fails. Every other {@link
 * Connection} method delegates straight through to the physical connection.
 *
 * <p><b>Metrics, through {@code kekrop-metrics} only — never a Micrometer type here.</b> Every pool
 * registers, at construction, one gauge each for the number of currently borrowed ("active"), idle, and
 * blocked-waiting-to-borrow ("pending") connections, plus the configured maximum size; a timer records
 * how long every {@link #getConnection} call spent waiting for a connection (near-zero on the common
 * fast path); a counter counts a borrow that gave up with a timeout. Every one is tagged {@code pool}
 * with this instance's pool name — see {@link #ConnectionPool(String, String, String, int, String)} — so
 * two pools opened in the same JVM (two named {@code KekropDatabase}s) report distinguishable series
 * rather than one pool's gauge shadowing the other's (see {@code KekropMetrics#gauge}: the same
 * name/tags identity keeps the FIRST supplier). This does not apply to an injected {@link DataSource}
 * the caller builds itself (e.g. a HikariCP pool passed to {@code KekropDatabase.open(DataSource,
 * ...)}); that pool's metrics are its own.
 *
 * <p>Thread-safe: any number of threads may borrow concurrently. A borrow beyond the pool size blocks
 * for a release up to the borrow timeout ({@value #DEFAULT_BORROW_TIMEOUT_SECONDS} seconds for the
 * public constructors), then fails.
 */
public final class ConnectionPool implements DataSource {

    /** The default borrow timeout applied by the public, {@link DriverManager}-backed constructor. */
    public static final int DEFAULT_BORROW_TIMEOUT_SECONDS = 30;

    /**
     * The {@code pool} metric tag value a constructor naming no explicit pool name falls back to.
     * Production code always names the real one, {@code KekropDatabaseConfig.name}, via {@link
     * #ConnectionPool(String, String, String, int, String)}.
     */
    static final String DEFAULT_POOL_NAME = "default";

    private static final String TAG_POOL = "pool";
    private static final String METRIC_CONNECTIONS_ACTIVE = "db.pool.connections.active";
    private static final String METRIC_CONNECTIONS_IDLE = "db.pool.connections.idle";
    private static final String METRIC_CONNECTIONS_PENDING = "db.pool.connections.pending";
    private static final String METRIC_CONNECTIONS_MAX = "db.pool.connections.max";
    private static final String METRIC_BORROW_WAIT = "db.pool.borrow";
    private static final String METRIC_BORROW_TIMEOUTS = "db.pool.borrow.timeouts";

    /**
     * The upper bound accepted for {@code poolSize}. This guards only against absurd/misconfigured input
     * (e.g. a stray {@code Integer.MAX_VALUE}) reaching {@link ArrayBlockingQueue}'s constructor
     * unfiltered and crashing with a raw, unaddressed {@link OutOfMemoryError} while eagerly allocating
     * the backing array — it is not a policy statement about a sane real-world pool size, which stays
     * orders of magnitude below this ceiling.
     */
    public static final int MAX_POOL_SIZE = 100_000;

    private static final int VALIDATION_TIMEOUT_SECONDS = 2;

    private final ConnectionFactory factory;
    private final int maxSize;
    private final long borrowTimeoutMillis;
    private final @NotNull String poolName;

    private final BlockingQueue<Connection> idle;
    private final Set<Connection> tracked = Collections.newSetFromMap(new ConcurrentHashMap<>());
    private final AtomicInteger size = new AtomicInteger();
    private final AtomicInteger pendingBorrows = new AtomicInteger();
    private volatile boolean closed;

    /**
     * Creates a pool that opens physical connections via {@link DriverManager}, tagging its metrics
     * {@value #DEFAULT_POOL_NAME} — see {@link #ConnectionPool(String, String, String, int,
     * String)} for a pool that names itself under its real {@code KekropDatabaseConfig.name}.
     *
     * @param url      the JDBC URL, never blank
     * @param user     the database user, or {@code null} to omit credentials from the connect call
     * @param password the database password; ignored when {@code user} is {@code null}
     * @param poolSize the maximum number of live physical connections, at least 1 and at most
     *                 {@value #MAX_POOL_SIZE}
     * @throws KekropDatabaseException if {@code url} is blank or {@code poolSize} is outside
     *                                 {@code [1, MAX_POOL_SIZE]}
     * @throws NullPointerException    if {@code url} is {@code null}
     */
    public ConnectionPool(
            @NotNull String url, @Nullable String user, @Nullable String password, int poolSize) {
        this(url, user, password, poolSize, DEFAULT_POOL_NAME);
    }

    /**
     * Creates a pool that opens physical connections via {@link DriverManager}, whose metrics
     * are tagged {@code pool=poolName} — {@code KekropDatabase.open(KekropDatabaseConfig)} passes
     * {@code config.name} here, so two named databases report distinguishable pool series.
     *
     * @param url      the JDBC URL, never blank
     * @param user     the database user, or {@code null} to omit credentials from the connect call
     * @param password the database password; ignored when {@code user} is {@code null}
     * @param poolSize the maximum number of live physical connections, at least 1 and at most
     *                 {@value #MAX_POOL_SIZE}
     * @param poolName this pool's metric tag value, never {@code null} (see the class Javadoc,
     *                 "Metrics")
     * @throws KekropDatabaseException if {@code url} is blank or {@code poolSize} is outside
     *                                 {@code [1, MAX_POOL_SIZE]}
     * @throws NullPointerException    if {@code url} or {@code poolName} is {@code null}
     */
    public ConnectionPool(
            @NotNull String url,
            @Nullable String user,
            @Nullable String password,
            int poolSize,
            @NotNull String poolName) {
        this(
                driverManagerFactory(url, user, password),
                poolSize,
                DEFAULT_BORROW_TIMEOUT_SECONDS,
                TimeUnit.SECONDS,
                poolName);
    }

    /**
     * Test seam: an explicit {@link ConnectionFactory} and borrow timeout, so pool mechanics (lazy
     * creation up to size, borrow timeout, dead-connection replacement, close-all) are exercisable
     * against a fake {@link Connection} without a real JDBC driver on the classpath (precedent:
     * {@code DialectResolver}'s package-private candidate-list overload). Metrics are
     * tagged {@value #DEFAULT_POOL_NAME} — see the 5-argument overload for an explicit pool name.
     *
     * @throws KekropDatabaseException if {@code poolSize} is outside {@code [1, MAX_POOL_SIZE]} or
     *                                 {@code borrowTimeout <= 0}
     * @throws NullPointerException    if {@code factory} or {@code borrowTimeoutUnit} is {@code null}
     */
    @SuppressWarnings("SameParameterValue")
    // borrowTimeoutUnit generalizes the test seam declared in the Javadoc above; every current
    // caller
    // passes TimeUnit.SECONDS, but the parameter documents the seam's real degree of freedom rather
    // than a value that happens to be reused (INFRA-SUPPRESS-7).
    ConnectionPool(
            @NotNull ConnectionFactory factory,
            int poolSize,
            long borrowTimeout,
            @NotNull TimeUnit borrowTimeoutUnit) {
        this(factory, poolSize, borrowTimeout, borrowTimeoutUnit, DEFAULT_POOL_NAME);
    }

    /**
     * Test seam, with an explicit pool name: lets a metrics-focused test register more than
     * one {@link ConnectionPool} in the same JVM without one's gauges shadowing the other's (see the
     * class Javadoc's "Metrics" paragraph).
     *
     * @throws KekropDatabaseException if {@code poolSize} is outside {@code [1, MAX_POOL_SIZE]} or
     *                                 {@code borrowTimeout <= 0}
     * @throws NullPointerException    if {@code factory}, {@code borrowTimeoutUnit} or {@code poolName}
     *                                 is {@code null}
     */
    ConnectionPool(
            @NotNull ConnectionFactory factory,
            int poolSize,
            long borrowTimeout,
            @NotNull TimeUnit borrowTimeoutUnit,
            @NotNull String poolName) {
        Objects.requireNonNull(factory, "factory");
        Objects.requireNonNull(borrowTimeoutUnit, "borrowTimeoutUnit");
        this.poolName = Objects.requireNonNull(poolName, "poolName");
        if (poolSize < 1 || poolSize > MAX_POOL_SIZE) {
            throw new KekropDatabaseException(
                    "Connection pool size must be between 1 and "
                            + MAX_POOL_SIZE
                            + ", got "
                            + poolSize
                            + ".");
        }
        if (borrowTimeout <= 0) {
            throw new KekropDatabaseException(
                    "Connection pool borrow timeout must be positive, got "
                            + borrowTimeout
                            + " "
                            + borrowTimeoutUnit
                            + ".");
        }
        this.factory = factory;
        this.maxSize = poolSize;
        this.borrowTimeoutMillis = borrowTimeoutUnit.toMillis(borrowTimeout);
        this.idle = new ArrayBlockingQueue<>(poolSize);
        registerMetrics();
    }

    /**
     * Registers this pool's own gauges — see the class Javadoc's "Metrics" paragraph for
     * which ones and their tagging. Called once, at the end of construction, after every field the
     * gauge suppliers below close over is already assigned.
     */
    private void registerMetrics() {
        KekropMetrics.gauge(
                METRIC_CONNECTIONS_ACTIVE, () -> size.get() - idle.size(), TAG_POOL, poolName);
        KekropMetrics.gauge(METRIC_CONNECTIONS_IDLE, idle::size, TAG_POOL, poolName);
        KekropMetrics.gauge(METRIC_CONNECTIONS_PENDING, pendingBorrows::get, TAG_POOL, poolName);
        KekropMetrics.gauge(METRIC_CONNECTIONS_MAX, () -> maxSize, TAG_POOL, poolName);
    }

    private static @NotNull ConnectionFactory driverManagerFactory(
            @NotNull String url, @Nullable String user, @Nullable String password) {
        Objects.requireNonNull(url, "url");
        if (url.isBlank()) {
            throw new KekropDatabaseException("Connection pool JDBC url must not be blank.");
        }
        return () ->
                (user != null)
                        ? DriverManager.getConnection(url, user, password)
                        : DriverManager.getConnection(url);
    }

    /**
     * Borrows a connection: an idle one if available (replaced when it fails validation), a new one
     * while the pool is below its size, otherwise blocks until another borrower releases one. The
     * returned proxy's {@code close()} returns the physical connection to the pool.
     *
     * @return a pooled connection, never {@code null}
     * @throws SQLException            if opening a physical connection fails
     * @throws KekropDatabaseException if the pool is closed, the wait is interrupted (the interrupt flag
     *                                 is restored), or no connection is released within the borrow
     *                                 timeout
     */
    @Override
    public @NotNull Connection getConnection() throws SQLException {
        long startNanos = System.nanoTime();
        try {
            return wrap(borrow());
        } finally {
            // The wait timer covers the whole borrow — near-zero on the common fast path
            // (an idle connection or spare capacity found immediately), the full wait on the
            // blocking
            // path below. Recorded whether borrow() succeeds or throws (a timeout, or a borrow
            // attempted
            // on a closed pool), so the timer reflects every call, not only the successful ones.
            KekropMetrics.timer(METRIC_BORROW_WAIT, TAG_POOL, poolName)
                    .record(Duration.ofNanos(System.nanoTime() - startNanos));
        }
    }

    /**
     * Not supported: the pool uses the credentials fixed at construction.
     *
     * @throws SQLFeatureNotSupportedException always
     */
    @Override
    public @NotNull Connection getConnection(@Nullable String username, @Nullable String password)
            throws SQLException {
        throw new SQLFeatureNotSupportedException(
                "ConnectionPool is configured with a fixed user/password at construction and ignores "
                        + "per-call credentials; use getConnection() instead, or inject a different "
                        + "DataSource (KekropDatabase.open(dataSource, cfg)) if per-call credentials are "
                        + "needed.");
    }

    private @NotNull Connection borrow() throws SQLException {
        if (closed) {
            throw new KekropDatabaseException(
                    "Connection pool is closed — the owning KekropDatabase was closed.");
        }

        Connection connection = idle.poll();
        if (connection != null) {
            return reuseOrReplace(connection);
        }

        connection = createIfRoom();
        if (connection != null) {
            return connection;
        }

        // "pending" counts only a borrower actually blocked here, waiting for another
        // borrower to release a connection or for the pool to time it out — never the fast paths
        // above
        // (an idle connection found immediately, or room to create one), which never contend on
        // anything. Decremented in every exit from this block: found a connection, interrupted, or
        // timed out.
        pendingBorrows.incrementAndGet();
        try {
            connection = idle.poll(borrowTimeoutMillis, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new KekropDatabaseException(
                    "Interrupted while waiting to borrow a pooled connection.", e);
        } finally {
            pendingBorrows.decrementAndGet();
        }
        if (connection == null) {
            KekropMetrics.counter(METRIC_BORROW_TIMEOUTS, TAG_POOL, poolName).increment();
            throw new KekropDatabaseException(
                    "Timed out after "
                            + borrowTimeoutMillis
                            + "ms waiting for a pooled connection (pool "
                            + "size "
                            + maxSize
                            + " is exhausted).");
        }
        return reuseOrReplace(connection);
    }

    private @NotNull Connection reuseOrReplace(@NotNull Connection connection) throws SQLException {
        if (isAlive(connection)) {
            return connection;
        }
        // Dead connection found on borrow: drop it and create its replacement immediately,
        // occupying the
        // same slot — size() is intentionally left unchanged by this pair of calls. But if the
        // replacement itself fails to connect (e.g. the database is down — exactly the moment dead
        // connections are found), the slot must be given back: otherwise size() keeps counting a
        // connection that no longer exists and the slot is lost forever.
        discardTracked(connection);
        try {
            return physicallyConnect();
        } catch (SQLException e) {
            size.decrementAndGet();
            throw e;
        }
    }

    private @Nullable Connection createIfRoom() throws SQLException {
        while (true) {
            int current = size.get();
            if (current >= maxSize) {
                return null;
            }
            if (size.compareAndSet(current, current + 1)) {
                try {
                    return physicallyConnect();
                } catch (SQLException e) {
                    size.decrementAndGet();
                    throw e;
                }
            }
            // CAS lost the race with a concurrent borrow/discard; retry against the fresh count.
        }
    }

    private @NotNull Connection physicallyConnect() throws SQLException {
        Connection connection = factory.create();
        tracked.add(connection);
        return connection;
    }

    private boolean isAlive(@NotNull Connection connection) {
        try {
            return connection.isValid(VALIDATION_TIMEOUT_SECONDS);
        } catch (SQLException e) {
            return false;
        }
    }

    private void discardTracked(@NotNull Connection connection) {
        tracked.remove(connection);
        abortQuietly(connection);
    }

    /**
     * Returns a borrowed connection to the idle queue. Package-visible: invoked by {@link
     * PooledConnectionHandler} when a borrowed connection's {@code close()} is called.
     */
    void release(@NotNull Connection connection) {
        if (closed) {
            discard(connection);
            return;
        }
        // offer() cannot fail under normal operation (the queue is sized to maxSize and only
        // borrowed
        // connections are ever outside it), but if it ever does the connection must not be silently
        // stranded — neither pooled nor closed, still counted in size/tracked.
        if (!idle.offer(connection)) {
            discard(connection);
        }
    }

    /**
     * Permanently removes {@code connection} from the pool, freeing its slot for a future borrow.
     * Package-visible: invoked by {@link PooledConnectionHandler} when a borrowed connection's {@code
     * abort(Executor)} is called — the "closed, never pooled" connection-hygiene path {@link
     * TransactionContext} uses after a commit/rollback that itself fails.
     */
    void discard(@NotNull Connection connection) {
        if (tracked.remove(connection)) {
            size.decrementAndGet();
        }
        abortQuietly(connection);
    }

    private void abortQuietly(@NotNull Connection connection) {
        try {
            connection.abort(Runnable::run);
        } catch (SQLException | RuntimeException e) {
            // abort(Executor) is an optional JDBC method (Connection#abort javadoc): a driver may
            // throw
            // SQLFeatureNotSupportedException, and a SecurityManager without
            // SQLPermission("callAbort")
            // throws an unchecked SecurityException. Either way, fall back to a best-effort close()
            // so
            // the physical connection is still released rather than leaking.
            try {
                connection.close();
            } catch (SQLException ignored) {
                // Best-effort: nothing further to do if even the close() fallback fails.
            }
        }
    }

    /**
     * Closes every physical connection this pool has created and still tracks (idle, or best-effort if
     * still borrowed) and rejects any further {@link #getConnection()} call. Called by {@code
     * KekropDatabase.close()} when it owns this pool — never for an injected {@link DataSource}, whose
     * lifecycle stays with its caller. Best effort: an {@link SQLException} from aborting or closing a
     * connection is swallowed and the connection skipped; a {@link RuntimeException} thrown by the
     * fallback {@code close()} is not caught.
     */
    public void closeAll() {
        closed = true;
        idle.clear();
        for (Connection connection : tracked) {
            abortQuietly(connection);
        }
        tracked.clear();
    }

    private @NotNull Connection wrap(@NotNull Connection physical) {
        return (Connection)
                Proxy.newProxyInstance(
                        Connection.class.getClassLoader(),
                        new Class<?>[] {Connection.class},
                        new PooledConnectionHandler(physical));
    }

    private final class PooledConnectionHandler implements InvocationHandler {
        private final @NotNull Connection physical;

        PooledConnectionHandler(@NotNull Connection physical) {
            this.physical = physical;
        }

        @Override
        public Object invoke(Object proxy, @NotNull Method method, Object @Nullable [] args)
                throws Throwable {
            String name = method.getName();
            // Object methods are handled on the proxy itself, never delegated: delegating equals()/
            // hashCode() to the physical connection breaks reflexivity (proxy.equals(proxy) would
            // evaluate as physical.equals(proxy), which is false for any identity-based Connection)
            // and
            // desynchronizes the pair from hashCode. toString is harmless to
            // delegate and stays that way.
            if ("equals".equals(name) && args != null && args.length == 1) {
                return proxy == args[0];
            }
            if ("hashCode".equals(name) && (args == null || args.length == 0)) {
                return System.identityHashCode(proxy);
            }
            if ("close".equals(name) && (args == null || args.length == 0)) {
                release(physical);
                return null;
            }
            if ("abort".equals(name) && args != null && args.length == 1) {
                discard(physical);
                return null;
            }
            try {
                return method.invoke(physical, args);
            } catch (InvocationTargetException e) {
                Throwable cause = e.getCause();
                throw (cause != null) ? cause : e;
            }
        }
    }

    @Override
    public @Nullable PrintWriter getLogWriter() {
        return null;
    }

    @Override
    public void setLogWriter(@Nullable PrintWriter out) {
        // Not supported: this minimal pool has no logging configuration surface.
    }

    @Override
    public void setLoginTimeout(int seconds) {
        // Not supported: the borrow timeout (constructor) is this pool's only timeout knob.
    }

    @Override
    public int getLoginTimeout() {
        return 0;
    }

    @Override
    // JDBC DataSource mandates this java.util.logging signature; it is the one exempt use
    // (FRAMEWORK-LOGGING-2).
    public java.util.logging.@NotNull Logger getParentLogger()
            throws SQLFeatureNotSupportedException {
        throw new SQLFeatureNotSupportedException("ConnectionPool does not use java.util.logging.");
    }

    @Override
    public <T> @NotNull T unwrap(@NotNull Class<T> iface) throws SQLException {
        if (iface.isInstance(this)) {
            return iface.cast(this);
        }
        throw new SQLException("ConnectionPool is not a wrapper for " + iface);
    }

    @Override
    public boolean isWrapperFor(@NotNull Class<?> iface) {
        return iface.isInstance(this);
    }
}
