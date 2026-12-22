package org.kekrop.database.core.connection;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.database.KekropDatabaseException;

// Pins DATABASE-CORE-POOL-2, DATABASE-CORE-POOL-3, DATABASE-CORE-POOL-4, DATABASE-CORE-POOL-5,
// DATABASE-CORE-POOL-6, DATABASE-CORE-POOL-7, DATABASE-CORE-POOL-8.
/**
 * Bucket-A contract oracle for {@link ConnectionPool}, pinning the contract:
 * lazy creation up to size, borrow-timeout fail-fast, {@code isValid} replace-on-dead, and the {@code
 * close}-returns/{@code abort}-discards pooled-connection wrapping. Runs entirely against {@link
 * FakeConnection} through the package-private {@link ConnectionFactory} test seam — no real JDBC driver.
 */
@DisplayName("ConnectionPool contract")
class ConnectionPoolTest {

    private static @NotNull ConnectionPool poolOf(
            int size, @NotNull List<FakeConnection.State> created) {
        ConnectionFactory factory =
                () -> {
                    FakeConnection.State state = new FakeConnection.State();
                    created.add(state);
                    return FakeConnection.create(state);
                };
        return new ConnectionPool(factory, size, 1, TimeUnit.SECONDS);
    }

    @Test
    @DisplayName("lazily creates connections up to the configured size, never more")
    void lazilyCreatesConnectionsUpToConfiguredSize() throws SQLException {
        AtomicInteger creations = new AtomicInteger();
        ConnectionFactory factory =
                () -> {
                    creations.incrementAndGet();
                    return FakeConnection.create(new FakeConnection.State());
                };
        ConnectionPool pool = new ConnectionPool(factory, 2, 1, TimeUnit.SECONDS);

        Connection first = pool.getConnection();
        Connection second = pool.getConnection();

        assertThat(creations).hasValue(2);
        first.close();
        second.close();
    }

    @Test
    @DisplayName("a released connection is reused instead of creating a new physical connection")
    void releasedConnectionIsReused() throws SQLException {
        List<FakeConnection.State> created = new ArrayList<>();
        ConnectionPool pool = poolOf(1, created);

        Connection first = pool.getConnection();
        first.close();
        Connection second = pool.getConnection();
        second.close();

        assertThat(created).hasSize(1);
    }

    @Test
    @DisplayName(
            "borrowing beyond the pool size times out with an addressed KekropDatabaseException, "
                    + "never an indefinite hang")
    void borrowingBeyondPoolSizeTimesOut() throws SQLException {
        List<FakeConnection.State> created = new ArrayList<>();
        ConnectionPool pool = poolOf(1, created);
        Connection borrowed = pool.getConnection();

        assertThatThrownBy(pool::getConnection)
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("Timed out");

        borrowed.close();
    }

    @Test
    @DisplayName(
            "a dead idle connection (isValid() == false) is replaced transparently on the next borrow")
    void deadIdleConnectionIsReplacedOnBorrow() throws SQLException {
        List<FakeConnection.State> created = new ArrayList<>();
        ConnectionPool pool = poolOf(1, created);

        Connection first = pool.getConnection();
        first.close();
        created.getFirst().valid = false;

        Connection second = pool.getConnection();

        assertThat(created).hasSize(2);
        assertThat(created.getFirst().abortCount).hasValue(1);
        second.close();
    }

    @Test
    @DisplayName(
            "a failed replacement connect after a dead-connection discard frees the slot instead of "
                    + "losing it permanently")
    void failedReplacementConnectFreesTheSlotInsteadOfLosingIt() throws SQLException {
        List<FakeConnection.State> created = new ArrayList<>();
        AtomicInteger attempts = new AtomicInteger();
        ConnectionFactory factory =
                () -> {
                    if (attempts.getAndIncrement() == 1) {
                        // The second physical connect — the replacement for the dead connection
                        // discarded below
                        // — fails once, simulating the database being down at exactly the moment a
                        // dead
                        // connection is discovered on borrow.
                        throw new SQLException("connect refused");
                    }
                    FakeConnection.State state = new FakeConnection.State();
                    created.add(state);
                    return FakeConnection.create(state);
                };
        ConnectionPool pool = new ConnectionPool(factory, 1, 1, TimeUnit.SECONDS);

        Connection first = pool.getConnection();
        first.close();
        created.getFirst().valid = false;

        assertThatThrownBy(pool::getConnection)
                .isInstanceOf(SQLException.class)
                .hasMessageContaining("refused");

        // The slot must be free again: this borrow succeeds instead of timing out (the pre-fix
        // defect
        // left size() permanently over-counted, wedging the pool for its whole remaining lifetime).
        Connection recovered = pool.getConnection();
        assertThat(recovered).isNotNull();
        recovered.close();
    }

    @Test
    @DisplayName(
            "getConnection().close() returns the physical connection to the pool rather than "
                    + "closing it")
    void closeOnPooledConnectionReturnsItToThePool() throws SQLException {
        List<FakeConnection.State> created = new ArrayList<>();
        ConnectionPool pool = poolOf(1, created);

        Connection connection = pool.getConnection();
        connection.close();

        assertThat(created.getFirst().closeCount).hasValue(0);
        assertThat(created.getFirst().closed).isFalse();
    }

    @Test
    @DisplayName(
            "getConnection().abort(executor) permanently discards the connection instead of "
                    + "returning it to the pool")
    void abortOnPooledConnectionDiscardsIt() throws SQLException {
        List<FakeConnection.State> created = new ArrayList<>();
        ConnectionPool pool = poolOf(1, created);

        Connection connection = pool.getConnection();
        connection.abort(Runnable::run);

        assertThat(created.getFirst().abortCount).hasValue(1);
        // The discarded slot is free again: a fresh borrow creates a second physical connection
        // rather
        // than timing out.
        Connection replacement = pool.getConnection();
        assertThat(created).hasSize(2);
        replacement.close();
    }

    @Test
    @DisplayName(
            "the pooled-connection proxy's equals()/hashCode() are reflexive and identity-based, "
                    + "never delegated to the physical connection")
    void pooledConnectionEqualsAndHashCodeAreReflexive() throws SQLException {
        List<FakeConnection.State> created = new ArrayList<>();
        ConnectionPool pool = poolOf(2, created);

        Connection connection = pool.getConnection();
        Connection other = pool.getConnection();

        assertThat(connection).isEqualTo(connection);
        assertThat(connection.hashCode()).isEqualTo(connection.hashCode());
        assertThat(connection).isNotEqualTo(other);

        connection.close();
        other.close();
    }

    @Test
    @DisplayName(
            "every other Connection method delegates straight through to the physical connection")
    void everyOtherMethodDelegatesToThePhysicalConnection() throws SQLException {
        List<FakeConnection.State> created = new ArrayList<>();
        ConnectionPool pool = poolOf(1, created);

        Connection connection = pool.getConnection();
        connection.setAutoCommit(false);

        assertThat(created.getFirst().autoCommit).isFalse();
        connection.close();
    }

    @Test
    @DisplayName("closeAll() discards every tracked connection and rejects further borrows")
    void closeAllDiscardsEveryConnectionAndRejectsFurtherBorrows() throws SQLException {
        List<FakeConnection.State> created = new ArrayList<>();
        ConnectionPool pool = poolOf(2, created);
        Connection first = pool.getConnection();
        first.close();

        pool.closeAll();

        assertThat(created.getFirst().abortCount).hasValue(1);
        assertThatThrownBy(pool::getConnection)
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("closed");
    }

    @Test
    @DisplayName(
            "closeAll() falls back to close() when abort() is unsupported by the driver, and still "
                    + "physically releases the connection")
    void closeAllFallsBackToCloseWhenAbortIsUnsupported() throws SQLException {
        List<FakeConnection.State> created = new ArrayList<>();
        ConnectionPool pool = poolOf(1, created);
        Connection first = pool.getConnection();
        first.close();
        created.getFirst().failOnAbort = new SQLFeatureNotSupportedException("abort unsupported");

        pool.closeAll();

        assertThat(created.getFirst().closeCount).hasValue(1);
    }

    @Test
    @DisplayName("rejects a pool size below 1")
    void rejectsPoolSizeBelowOne() {
        ConnectionFactory factory = () -> FakeConnection.create(new FakeConnection.State());

        assertThatThrownBy(() -> new ConnectionPool(factory, 0, 1, TimeUnit.SECONDS))
                .isInstanceOf(KekropDatabaseException.class);
    }

    @Test
    @DisplayName(
            "getConnection(username, password) is unsupported: the pool uses fixed, "
                    + "construction-time credentials")
    void perCallCredentialsAreUnsupported() {
        List<FakeConnection.State> created = new ArrayList<>();
        ConnectionPool pool = poolOf(1, created);

        assertThatThrownBy(() -> pool.getConnection("someone", "secret"))
                .isInstanceOf(SQLException.class);
    }

    @Test
    @DisplayName(
            "an unreasonably large pool size fails fast with an addressed KekropDatabaseException, "
                    + "instead of crashing with a raw OutOfMemoryError while allocating the backing queue")
    void unreasonablyLargePoolSizeFailsFastInsteadOfCrashingWithOutOfMemoryError() {
        ConnectionFactory factory = () -> FakeConnection.create(new FakeConnection.State());

        // Integer.MAX_VALUE is not "malformed" (KekropDatabaseConfig.poolSize only floors at 1, no
        // ceiling), so it reaches ArrayBlockingQueue's constructor unfiltered, which eagerly
        // allocates a
        // backing array of that capacity and fails with a raw, unaddressed OutOfMemoryError —
        // everywhere
        // else in this class a construction-time misconfiguration is reported as an addressed
        // KekropDatabaseException (borrow timeout, pool size below 1, blank URL), never a bare JVM
        // error.
        assertThatThrownBy(
                        () -> new ConnectionPool(factory, Integer.MAX_VALUE, 1, TimeUnit.SECONDS))
                .isInstanceOf(KekropDatabaseException.class);
    }

    // --- the public, DriverManager-backed constructor's own url validation --
    // KekropDatabase.open(cfg) always calls this constructor with a url already validated non-blank
    // by
    // KekropDatabaseConfig's own compact constructor — but this constructor is PUBLIC, so an app
    // can
    // reach it directly, and its own url guard (driverManagerFactory) had no test anywhere in the
    // suite.

    @Test
    @DisplayName("the public constructor rejects a null url")
    @SuppressWarnings("DataFlowIssue") // intentional null to a @NotNull param, asserting fail-fast
    // (INFRA-SUPPRESS-9)
    void publicConstructorRejectsNullUrl() {
        assertThatThrownBy(() -> new ConnectionPool(null, "user", "secret", 1))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("url");
    }

    @Test
    @DisplayName(
            "the public constructor rejects a blank url with an addressed KekropDatabaseException")
    void publicConstructorRejectsBlankUrl() {
        assertThatThrownBy(() -> new ConnectionPool("   ", "user", "secret", 1))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("blank");
    }

    @Test
    @DisplayName("the public constructor accepts a null user, connecting without credentials")
    void publicConstructorAcceptsNullUser() {
        // Not a fail-fast case: a null user is a legitimate configuration (some setups authenticate
        // via
        // the URL itself or trust auth, DATABASE-CORE-CONFIG-2). This just pins that the
        // constructor itself does not reject it — connecting for real is out of scope here (no real
        // JDBC driver in kekrop-database-core tests).
        ConnectionPool pool = new ConnectionPool("jdbc:postgresql://localhost/db", null, null, 1);

        assertThat(pool).isNotNull();
    }
}
