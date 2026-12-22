package org.kekrop.database.core.connection;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import javax.sql.DataSource;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.database.KekropDatabaseException;

// Pins DATABASE-CORE-TRANSACTION-2, DATABASE-CORE-TRANSACTION-3, DATABASE-CORE-TRANSACTION-4,
// DATABASE-CORE-TRANSACTION-5, DATABASE-CORE-TRANSACTION-6, DATABASE-CORE-TRANSACTION-7,
// DATABASE-CORE-TRANSACTION-8, DATABASE-CORE-TRANSACTION-12, DATABASE-CORE-TRANSACTION-13,
// DATABASE-CORE-TRANSACTION-14.
/**
 * Bucket-A contract oracle for {@link TransactionContext}, pinning the contract:
 * auto-commit-per-operation {@link TransactionContext#withConnection}, callback-grouped {@link
 * TransactionContext#transaction}, commit-on-success/rollback-on-exception, nested-transaction fail-fast,
 * and connection hygiene (auto-commit restored on return, discard-not-pool on commit/rollback failure).
 * Runs against {@link FakeConnection} — no real JDBC driver.
 */
@DisplayName("TransactionContext contract")
class TransactionContextTest {

    /** A {@link DataSource} handing out one {@link FakeConnection} per {@link #getConnection()} call. */
    private static class FakeDataSource implements DataSource {
        final List<FakeConnection.State> issued = new ArrayList<>();

        @Override
        public @NotNull Connection getConnection() {
            FakeConnection.State state = new FakeConnection.State();
            issued.add(state);
            return FakeConnection.create(state);
        }

        @Override
        public Connection getConnection(String username, String password) {
            throw new UnsupportedOperationException();
        }

        @Override
        public java.io.PrintWriter getLogWriter() {
            return null;
        }

        @Override
        public void setLogWriter(java.io.PrintWriter out) {}

        @Override
        public void setLoginTimeout(int seconds) {}

        @Override
        public int getLoginTimeout() {
            return 0;
        }

        @Override
        public java.util.logging.Logger getParentLogger() {
            throw new UnsupportedOperationException();
        }

        @Override
        public <T> T unwrap(Class<T> iface) {
            throw new UnsupportedOperationException();
        }

        @Override
        public boolean isWrapperFor(Class<?> iface) {
            return false;
        }
    }

    @Test
    @DisplayName(
            "withConnection() outside a transaction borrows a fresh connection and always closes it")
    void withConnectionOutsideTransactionBorrowsAndCloses() {
        FakeDataSource dataSource = new FakeDataSource();
        TransactionContext context = new TransactionContext(dataSource);

        String result = context.withConnection(connection -> "ok");

        assertThat(result).isEqualTo("ok");
        assertThat(dataSource.issued).hasSize(1);
        assertThat(dataSource.issued.getFirst().closeCount).hasValue(1);
    }

    @Test
    @DisplayName(
            "withConnection() enforces auto-commit on a freshly borrowed connection whose autoCommit "
                    + "is false, and restores it to false before the connection is released")
    void withConnectionEnforcesAutoCommitOnAConnectionBorrowedWithItOff() {
        FakeDataSource dataSource =
                new FakeDataSource() {
                    @Override
                    public @NotNull Connection getConnection() {
                        // Simulates the injected-DataSource seam (e.g. a HikariCP pool configured
                        // with
                        // autoCommit=false) — the guarantee otherwise only held for a
                        // ConnectionPool-backed
                        // DataSource.
                        FakeConnection.State state = new FakeConnection.State();
                        state.autoCommit = false;
                        issued.add(state);
                        return FakeConnection.create(state);
                    }
                };
        TransactionContext context = new TransactionContext(dataSource);

        context.withConnection(connection -> {
            assertThat(connection.getAutoCommit()).isTrue();
            return null;
        });

        FakeConnection.State state = dataSource.issued.getFirst();
        assertThat(state.autoCommit).isFalse(); // restored to its original value before release
        assertThat(state.closeCount).hasValue(1);
    }

    @Test
    @DisplayName(
            "withConnection() wraps a thrown SQLException in a KekropDatabaseException, and still "
                    + "releases the connection")
    void withConnectionWrapsSqlExceptionAndReleasesConnection() {
        FakeDataSource dataSource = new FakeDataSource();
        TransactionContext context = new TransactionContext(dataSource);

        assertThatThrownBy(() ->
                        context.<Void>withConnection(connection -> {
                            throw new SQLException("boom");
                        }))
                .isInstanceOf(KekropDatabaseException.class)
                .hasCauseInstanceOf(SQLException.class);

        assertThat(dataSource.issued.getFirst().closeCount).hasValue(1);
    }

    @Test
    @DisplayName(
            "transaction(): normal return commits, switches to manual-commit and back, and closes "
                    + "the connection")
    void transactionCommitsOnNormalReturn() {
        FakeDataSource dataSource = new FakeDataSource();
        TransactionContext context = new TransactionContext(dataSource);

        Integer result = context.transaction(() -> 42);

        assertThat(result).isEqualTo(42);
        FakeConnection.State state = dataSource.issued.getFirst();
        assertThat(state.commitCount).hasValue(1);
        assertThat(state.rollbackCount).hasValue(0);
        assertThat(state.autoCommit).isTrue(); // restored before close
        assertThat(state.closeCount).hasValue(1);
        assertThat(state.abortCount).hasValue(0);
    }

    @Test
    @DisplayName(
            "transaction(): a connection borrowed with autoCommit=false is returned with "
                    + "autoCommit=false after a successful commit — never a hard-coded true ("
                    + "transaction() previously restored true unconditionally, unlike withConnection(), "
                    + "handing an injected DataSource's pool a connection in a mode it never asked for)")
    void transactionRestoresTheConnectionsOwnOriginalAutoCommitAfterCommit() {
        FakeDataSource dataSource =
                new FakeDataSource() {
                    @Override
                    public @NotNull Connection getConnection() {
                        // Simulates the injected-DataSource seam (e.g. a HikariCP pool configured
                        // with
                        // autoCommit=false) — the same scenario
                        // withConnectionEnforcesAutoCommitOnAConnection...
                        // above already covers for withConnection(); this test is transaction()'s
                        // counterpart.
                        FakeConnection.State state = new FakeConnection.State();
                        state.autoCommit = false;
                        issued.add(state);
                        return FakeConnection.create(state);
                    }
                };
        TransactionContext context = new TransactionContext(dataSource);

        context.transaction(() -> 1);

        FakeConnection.State state = dataSource.issued.getFirst();
        assertThat(state.commitCount).hasValue(1);
        assertThat(state.autoCommit)
                .as(
                        "restored to the connection's OWN original value (false), not a hard-coded true")
                .isFalse();
        assertThat(state.closeCount).hasValue(1);
    }

    @Test
    @DisplayName(
            "transaction(): a connection borrowed with autoCommit=false is returned with "
                    + "autoCommit=false after a rollback too")
    void transactionRestoresTheConnectionsOwnOriginalAutoCommitAfterRollback() {
        FakeDataSource dataSource =
                new FakeDataSource() {
                    @Override
                    public @NotNull Connection getConnection() {
                        FakeConnection.State state = new FakeConnection.State();
                        state.autoCommit = false;
                        issued.add(state);
                        return FakeConnection.create(state);
                    }
                };
        TransactionContext context = new TransactionContext(dataSource);
        RuntimeException failure = new IllegalStateException("work failed");

        assertThatThrownBy(() ->
                        context.transaction(() -> {
                            throw failure;
                        }))
                .isSameAs(failure);

        FakeConnection.State state = dataSource.issued.getFirst();
        assertThat(state.rollbackCount).hasValue(1);
        assertThat(state.autoCommit)
                .as(
                        "restored to the connection's OWN original value (false), not a hard-coded true")
                .isFalse();
        assertThat(state.closeCount).hasValue(1);
    }

    @Test
    @DisplayName(
            "transaction(): a RuntimeException thrown by the work rolls back and rethrows unchanged")
    void transactionRollsBackAndRethrowsOnRuntimeException() {
        FakeDataSource dataSource = new FakeDataSource();
        TransactionContext context = new TransactionContext(dataSource);
        RuntimeException failure = new IllegalStateException("work failed");

        assertThatThrownBy(() ->
                        context.transaction(() -> {
                            throw failure;
                        }))
                .isSameAs(failure);

        FakeConnection.State state = dataSource.issued.getFirst();
        assertThat(state.rollbackCount).hasValue(1);
        assertThat(state.commitCount).hasValue(0);
    }

    @Test
    @DisplayName(
            "transaction(): every withConnection() call inside the callback rides the same bound "
                    + "connection, on the same thread")
    void withConnectionInsideTransactionRidesTheBoundConnection() {
        FakeDataSource dataSource = new FakeDataSource();
        TransactionContext context = new TransactionContext(dataSource);

        context.transaction(() -> {
            Connection first = context.withConnection(connection -> connection);
            Connection second = context.withConnection(connection -> connection);
            assertThat(first).isSameAs(second);
            return null;
        });

        // Exactly one physical connection was ever issued for the whole transaction.
        assertThat(dataSource.issued).hasSize(1);
    }

    @Test
    @DisplayName("a nested transaction(...) call on the same thread fails fast")
    void nestedTransactionFailsFast() {
        FakeDataSource dataSource = new FakeDataSource();
        TransactionContext context = new TransactionContext(dataSource);

        assertThatThrownBy(() -> context.transaction(() -> context.transaction(() -> 1)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("Nested");
    }

    @Test
    @DisplayName(
            "joinableTransaction(...) nested in a joinable transaction joins it: one connection, one commit, "
                    + "the callback's result returned")
    void joinableTransactionNestedInAJoinableOneJoinsIt() {
        FakeDataSource dataSource = new FakeDataSource();
        TransactionContext context = new TransactionContext(dataSource);

        String result =
                context.joinableTransaction(() -> {
                    String inner =
                            context.joinableTransaction(() -> {
                                FakeConnection.State state = dataSource.issued.getFirst();
                                assertThat(state.commitCount)
                                        .as("the joined call commits nothing")
                                        .hasValue(0);
                                return "inner";
                            });
                    return "outer+" + inner;
                });

        assertThat(result).isEqualTo("outer+inner");
        assertThat(dataSource.issued).as("the joined call runs on the outer connection").hasSize(1);
        FakeConnection.State state = dataSource.issued.getFirst();
        assertThat(state.commitCount).hasValue(1);
        assertThat(state.rollbackCount).hasValue(0);
    }

    @Test
    @DisplayName(
            "a joinableTransaction(...) nested three deep joins the same outermost transaction")
    void joinableTransactionNestedThreeDeepJoinsTheOutermostOne() {
        FakeDataSource dataSource = new FakeDataSource();
        TransactionContext context = new TransactionContext(dataSource);

        Integer result =
                context.joinableTransaction(
                        () -> context.transaction(() -> context.joinableTransaction(() -> 7)));

        assertThat(result).isEqualTo(7);
        assertThat(dataSource.issued).hasSize(1);
        assertThat(dataSource.issued.getFirst().commitCount).hasValue(1);
    }

    @Test
    @DisplayName(
            "a Throwable from a joined joinableTransaction(...), swallowed by the caller, rolls the outer "
                    + "back and the outer completion throws KekropDatabaseException")
    void swallowedFailureOfAJoinedJoinableTransactionRollsTheOuterBack() {
        FakeDataSource dataSource = new FakeDataSource();
        TransactionContext context = new TransactionContext(dataSource);
        IllegalStateException failure = new IllegalStateException("joined failed");
        List<Throwable> seenByCaller = new ArrayList<>();

        assertThatThrownBy(() ->
                        context.joinableTransaction(() -> {
                            try {
                                context.joinableTransaction(() -> {
                                    throw failure;
                                });
                            } catch (IllegalStateException swallowed) {
                                seenByCaller.add(swallowed);
                            }
                            return "looked fine";
                        }))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("joined");

        assertThat(seenByCaller).singleElement().isSameAs(failure);
        FakeConnection.State state = dataSource.issued.getFirst();
        assertThat(state.commitCount).hasValue(0);
        assertThat(state.rollbackCount).hasValue(1);
    }

    @Test
    @DisplayName("joinableTransaction(...) inside an ordinary transaction is still refused")
    void joinableTransactionInsideAnOrdinaryTransactionFailsFast() {
        FakeDataSource dataSource = new FakeDataSource();
        TransactionContext context = new TransactionContext(dataSource);

        assertThatThrownBy(() -> context.transaction(() -> context.joinableTransaction(() -> 1)))
                .isInstanceOf(KekropDatabaseException.class);

        assertThat(dataSource.issued).hasSize(1);
        assertThat(dataSource.issued.getFirst().rollbackCount).hasValue(1);
    }

    @Test
    @DisplayName(
            "a connection whose commit itself throws is discarded (abort), never returned to the pool")
    void connectionWhoseCommitThrowsIsDiscarded() {
        FakeDataSource dataSource =
                new FakeDataSource() {
                    @Override
                    public @NotNull Connection getConnection() {
                        FakeConnection.State state = new FakeConnection.State();
                        state.failOnCommit = new SQLException("commit failed");
                        issued.add(state);
                        return FakeConnection.create(state);
                    }
                };
        TransactionContext context = new TransactionContext(dataSource);

        assertThatThrownBy(() -> context.transaction(() -> 1))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("commit");

        FakeConnection.State state = dataSource.issued.getFirst();
        assertThat(state.abortCount).hasValue(1);
        assertThat(state.closeCount).hasValue(0);
    }

    @Test
    @DisplayName(
            "withConnection(): a connection whose auto-commit restoration itself throws is discarded "
                    + "(abort), never also closed and re-queued into the pool")
    void withConnectionDiscardsConnectionWhoseAutoCommitRestorationThrows() {
        FakeDataSource dataSource =
                new FakeDataSource() {
                    @Override
                    public @NotNull Connection getConnection() {
                        // Borrowed with autoCommit off (the
                        // ConnectionPool/HikariCP-with-autoCommit=false seam),
                        // so withConnection() switches it to true to run the action, then must
                        // restore it to
                        // false before release — that restoration is where this state makes
                        // setAutoCommit throw.
                        FakeConnection.State state = new FakeConnection.State();
                        state.autoCommit = false;
                        state.failOnSetAutoCommit = new SQLException("restore failed");
                        issued.add(state);
                        return FakeConnection.create(state);
                    }
                };
        TransactionContext context = new TransactionContext(dataSource);

        context.withConnection(connection -> "ok");

        FakeConnection.State state = dataSource.issued.getFirst();
        // Exactly one of the two terminal paths ran: the connection was aborted, and close() was
        // never
        // also invoked afterward (the defect: abort() then close() re-queues the aborted physical
        // connection into the pool's idle set, drifting size above the documented fixed maxSize).
        assertThat(state.abortCount).hasValue(1);
        assertThat(state.closeCount).hasValue(0);
    }

    @Test
    @DisplayName(
            "a connection whose rollback itself throws is discarded (abort), and the original work "
                    + "exception still reaches the caller")
    void connectionWhoseRollbackThrowsIsDiscardedAndOriginalExceptionSurvives() {
        FakeDataSource dataSource =
                new FakeDataSource() {
                    @Override
                    public @NotNull Connection getConnection() {
                        FakeConnection.State state = new FakeConnection.State();
                        state.failOnRollback = new SQLException("rollback failed");
                        issued.add(state);
                        return FakeConnection.create(state);
                    }
                };
        TransactionContext context = new TransactionContext(dataSource);
        RuntimeException original = new IllegalStateException("work failed");

        assertThatThrownBy(() ->
                        context.transaction(() -> {
                            throw original;
                        }))
                .isSameAs(original);

        FakeConnection.State state = dataSource.issued.getFirst();
        assertThat(state.abortCount).hasValue(1);
        assertThat(state.closeCount).hasValue(0);
    }

    @Test
    @DisplayName(
            "transaction(): a checked exception the work throws via a type-system bypass (sneaky-throw, "
                    + "the well-known Lombok @SneakyThrows technique — no reflection, no SecurityManager needed) "
                    + "still rolls back and releases the connection instead of abandoning it")
    void transactionRollsBackAndReleasesTheConnectionWhenWorkSneakilyThrowsACheckedException() {
        FakeDataSource dataSource = new FakeDataSource();
        TransactionContext context = new TransactionContext(dataSource);
        SQLException sneaky = new SQLException("checked failure smuggled past Supplier<T>.get()");

        assertThatThrownBy(() ->
                        context.transaction(() ->
                                TransactionContextTest.<RuntimeException, Integer>sneakyThrow(
                                        sneaky)))
                .isSameAs(sneaky);

        // Supplier<T>.get() declares no checked exceptions, so TransactionContext.transaction()
        // only
        // catches RuntimeException|Error around the work call — but the JVM does not enforce
        // checked
        // exceptions at the bytecode level, so a sneaky-thrown checked Throwable slips past that
        // catch
        // entirely. The outer finally still clears the ThreadLocal binding (no cross-operation
        // context
        // leak), but neither the inner catch's rollback(connection) nor commit(connection) ever
        // runs: the
        // physical connection is left with autoCommit=false and an open transaction, never rolled
        // back,
        // never committed, never closed, never aborted — a silent connection AND pool-slot leak on
        // every
        // occurrence.
        FakeConnection.State state = dataSource.issued.getFirst();
        assertThat(state.rollbackCount).hasValue(1);
    }

    // --- null-safety on the public entry points ------------------------
    // Every scenario above builds a TransactionContext from a real (fake) DataSource and drives it
    // with
    // real work/actions — none of them exercised the class's own three Objects.requireNonNull
    // guards
    // (constructor, withConnection(), transaction()), which had no test anywhere in the suite.

    @Test
    @DisplayName("constructor rejects a null dataSource")
    @SuppressWarnings("DataFlowIssue") // intentional null to a @NotNull param, asserting fail-fast
    // (INFRA-SUPPRESS-9)
    void constructorRejectsNullDataSource() {
        assertThatThrownBy(() -> new TransactionContext(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("dataSource");
    }

    @Test
    @DisplayName("withConnection() rejects a null action")
    @SuppressWarnings("DataFlowIssue") // intentional null to a @NotNull param, asserting fail-fast
    // (INFRA-SUPPRESS-9)
    void withConnectionRejectsNullAction() {
        TransactionContext context = new TransactionContext(new FakeDataSource());

        assertThatThrownBy(() -> context.withConnection(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("action");
    }

    @Test
    @DisplayName("transaction() rejects a null work Supplier")
    @SuppressWarnings("DataFlowIssue") // intentional null to a @NotNull param, asserting fail-fast
    // (INFRA-SUPPRESS-9)
    void transactionRejectsNullWork() {
        TransactionContext context = new TransactionContext(new FakeDataSource());

        assertThatThrownBy(() -> context.<Void>transaction(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("work");
    }

    @SuppressWarnings("unchecked")
    private static <E extends Throwable, R> R sneakyThrow(@NotNull Throwable t) throws E {
        throw (E) t;
    }
}
