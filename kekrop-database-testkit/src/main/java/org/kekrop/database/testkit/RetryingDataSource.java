package org.kekrop.database.testkit;

import java.io.PrintWriter;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.time.Duration;
import java.util.Objects;
import java.util.function.LongSupplier;
import javax.sql.DataSource;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * A {@link DataSource} whose every connect applies the transport-only retry of {@link ConnectProbe}
 * ({@code DATABASE-TESTKIT-CONTAINERS-31}): the container mode hands it to the per-test {@code
 * KekropDatabase}, so a connect the Docker port proxy drops is retried instead of failing the test.
 *
 * <p>It opens connections only through its {@link ConnectionSource}, so it takes no credentials of its
 * own and {@link #getConnection(String, String)} is unsupported.
 */
final class RetryingDataSource implements DataSource {

    /** One plain connect, with the credentials already bound. */
    interface ConnectionSource {
        @NotNull
        Connection open() throws SQLException;
    }

    /** How long a single {@link #getConnection()} keeps retrying. */
    static final @NotNull Duration CONNECT_DEADLINE = Duration.ofSeconds(20);

    private final @NotNull ConnectionSource source;
    private final @NotNull Duration deadline;
    private final @NotNull LongSupplier nanoClock;
    private final @NotNull ConnectProbe.Sleeper sleeper;

    private @Nullable PrintWriter logWriter;
    private int loginTimeoutSeconds;

    RetryingDataSource(
            @NotNull ConnectionSource source,
            @NotNull Duration deadline,
            @NotNull LongSupplier nanoClock,
            @NotNull ConnectProbe.Sleeper sleeper) {
        this.source = Objects.requireNonNull(source, "source");
        this.deadline = Objects.requireNonNull(deadline, "deadline");
        this.nanoClock = Objects.requireNonNull(nanoClock, "nanoClock");
        this.sleeper = Objects.requireNonNull(sleeper, "sleeper");
    }

    /**
     * @return a data source over {@code settings} with the real clock and the {@link #CONNECT_DEADLINE}
     */
    static @NotNull RetryingDataSource over(@NotNull ConnectionSettings settings) {
        Objects.requireNonNull(settings, "settings");
        return new RetryingDataSource(
                settings::openConnection, CONNECT_DEADLINE, System::nanoTime, Thread::sleep);
    }

    /**
     * @return the connection of the first attempt that succeeded
     * @throws SQLException only, never an unchecked exception: a connection pool releases its slot just
     *                      for an {@code SQLException}. A non-transport failure is the original instance;
     *                      at the deadline it names the deadline and the last failure, carries that
     *                      failure as the cause and keeps its SQLState; on interrupt the flag is
     *                      restored. See {@link ConnectProbe#retry}
     */
    // The opened connection is the return value: the caller owns and closes it, so the leak finding
    // is a false positive.
    @SuppressWarnings("resource")
    @Override
    public @NotNull Connection getConnection() throws SQLException {
        Connection[] opened = new Connection[1];
        ConnectProbe.retry(() -> opened[0] = source.open(), deadline, nanoClock, sleeper);
        return opened[0];
    }

    @Override
    public @NotNull Connection getConnection(@Nullable String username, @Nullable String password)
            throws SQLException {
        throw new SQLFeatureNotSupportedException(
                "RetryingDataSource connects with the credentials its ConnectionSource carries");
    }

    @Override
    public @Nullable PrintWriter getLogWriter() {
        return logWriter;
    }

    @Override
    public void setLogWriter(@Nullable PrintWriter out) {
        this.logWriter = out;
    }

    @Override
    public void setLoginTimeout(int seconds) {
        this.loginTimeoutSeconds = seconds;
    }

    @Override
    public int getLoginTimeout() {
        return loginTimeoutSeconds;
    }

    @Override
    public java.util.logging.@NotNull Logger getParentLogger()
            throws SQLFeatureNotSupportedException {
        throw new SQLFeatureNotSupportedException(
                "RetryingDataSource does not use java.util.logging");
    }

    @Override
    public <T> @NotNull T unwrap(@NotNull Class<T> iface) throws SQLException {
        if (iface.isInstance(this)) {
            return iface.cast(this);
        }
        throw new SQLException("RetryingDataSource is not a wrapper for " + iface.getName());
    }

    @Override
    public boolean isWrapperFor(@NotNull Class<?> iface) {
        return iface.isInstance(this);
    }
}
