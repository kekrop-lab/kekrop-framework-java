package org.kekrop.database.core.connection;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.Objects;
import java.util.function.Supplier;
import javax.sql.DataSource;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.database.KekropDatabaseException;

/**
 * The transaction primitive ({@code DATABASE-CORE-TRANSACTION-1}), one per open {@code
 * KekropDatabase}: {@link #withConnection} runs a unit of work on a connection, {@link #transaction}
 * groups several of them atomically on the calling thread, and {@link #joinableTransaction} does the same
 * while letting a nested {@link #transaction} or {@link #joinableTransaction} join it. A transaction
 * opened by {@link #transaction} cannot be joined: a nested call is refused. The binding is per thread,
 * so a transaction does not cover work handed to another thread.
 *
 * <p>Safe for concurrent use from many threads; each thread sees only its own bound transaction.
 *
 * <p>Default mode: {@code DATABASE-CORE-TRANSACTION-1}, {@code DATABASE-CORE-TRANSACTION-2}.
 *
 * <p>Explicit grouping: {@code DATABASE-CORE-TRANSACTION-4}, {@code DATABASE-CORE-TRANSACTION-11}.
 *
 * <p>Joinable transactions: {@code DATABASE-CORE-TRANSACTION-12} to {@code DATABASE-CORE-TRANSACTION-14}.
 *
 * <p>Thread binding: {@code DATABASE-CORE-TRANSACTION-10}.
 *
 * <p>Connection hygiene: {@code DATABASE-CORE-TRANSACTION-7}, {@code DATABASE-CORE-TRANSACTION-8}.
 */
public final class TransactionContext {

    /**
     * The connection bound to a thread by {@link #transaction}, paired with whether it is joinable. The
     * ORIGINAL auto-commit value read off it before {@code transaction(...)} switched it to manual-commit
     * mode stays a local of the owning call, which {@link #commit}/{@link #rollback} restore at the end,
     * instead of a hard-coded {@code true} ({@code DATABASE-CORE-TRANSACTION-7}).
     */
    private static final class BoundConnection {
        private final @NotNull Connection connection;
        private final boolean joinable;

        /** Set when a joined {@code transaction(...)} failed; only the owning thread touches it. */
        private boolean rollbackOnly;

        private BoundConnection(@NotNull Connection connection, boolean joinable) {
            this.connection = connection;
            this.joinable = joinable;
        }

        private @NotNull Connection connection() {
            return connection;
        }
    }

    private final @NotNull DataSource dataSource;
    private final ThreadLocal<BoundConnection> bound = new ThreadLocal<>();

    /**
     * Creates the transaction primitive over {@code dataSource}.
     *
     * @param dataSource the source of every connection this context borrows
     * @throws NullPointerException if {@code dataSource} is {@code null}
     */
    public TransactionContext(@NotNull DataSource dataSource) {
        this.dataSource = Objects.requireNonNull(dataSource, "dataSource");
    }

    /**
     * Runs {@code work} inside one transaction bound to the calling thread: normal return commits, any
     * {@link Throwable} the work raises — including a checked exception smuggled past {@code
     * Supplier<T>.get}'s unchecked-only signature via a sneaky-throw type-system bypass — rolls back
     * and rethrows unchanged.
     *
     * <p>The opened transaction is ordinary, so it cannot be joined. Called while a joinable transaction
     * is already bound to the calling thread, it opens nothing and joins that one instead, as {@link
     * #joinableTransaction} does ({@code DATABASE-CORE-TRANSACTION-13}).
     *
     * @param <T>  the type {@code work} produces
     * @param work the callback to run inside the bound transaction
     * @return {@code work}'s own result
     * @throws KekropDatabaseException if an ordinary (non-joinable) transaction is already bound to this
     *                                 thread (a nested call joins only a joinable one, {@code
     *                                 DATABASE-CORE-TRANSACTION-6}, {@code DATABASE-CORE-TRANSACTION-13}),
     *                                 if a connection could not be obtained or switched to manual-commit
     *                                 mode, or if the final commit itself fails
     * @throws NullPointerException    if {@code work} is {@code null}
     */
    public <T> @Nullable T transaction(@NotNull Supplier<T> work) {
        Objects.requireNonNull(work, "work");
        BoundConnection existing = bound.get();
        if (existing != null) {
            if (existing.joinable) {
                return join(existing, work);
            }
            throw new KekropDatabaseException(
                    "Nested transaction(...) is not supported: a transaction is already bound to this "
                            + "thread and it is not joinable (DATABASE-CORE-TRANSACTION-6). Open the outer "
                            + "one with joinableTransaction(...) to let nested calls join it.");
        }
        return run(work, false);
    }

    /**
     * Like {@link #transaction} but the opened transaction can be joined by a nested {@link
     * #transaction} or {@code joinableTransaction} on the same thread ({@code
     * DATABASE-CORE-TRANSACTION-12}). A joined call is a flat
     * participant (no savepoints): only this outer transaction commits or rolls back.
     *
     * <p>When {@code work} itself throws, that throwable is rethrown unchanged after the rollback, as for
     * {@link #transaction}. The {@link KekropDatabaseException} below for a failed joined call is raised
     * only when {@code work} returns normally, that is, when the caller swallowed the failure.
     *
     * @param <T>  the type {@code work} produces
     * @param work the callback to run inside the bound transaction
     * @return {@code work}'s own result
     * @throws KekropDatabaseException if an ordinary (non-joinable) transaction is already bound to this
     *                                 thread ({@code DATABASE-CORE-TRANSACTION-6}; a nested call joins a
     *                                 joinable one, {@code DATABASE-CORE-TRANSACTION-13}); as for
     *                                 {@link #transaction} for the connection and commit failures; or
     *                                 when {@code work} returned normally but a joined transaction
     *                                 failed inside it, in which case the outer one is rolled back
     *                                 instead of committed ({@code DATABASE-CORE-TRANSACTION-14})
     * @throws NullPointerException    if {@code work} is {@code null}
     */
    public <T> @Nullable T joinableTransaction(@NotNull Supplier<T> work) {
        Objects.requireNonNull(work, "work");
        BoundConnection existing = bound.get();
        if (existing != null) {
            if (existing.joinable) {
                return join(existing, work);
            }
            throw new KekropDatabaseException(
                    "Nested joinableTransaction(...) is not supported: a transaction is already "
                            + "bound to this thread and it is not joinable "
                            + "(DATABASE-CORE-TRANSACTION-6). Open the outer one with "
                            + "joinableTransaction(...) to let nested calls join it.");
        }
        return run(work, true);
    }

    /**
     * Runs {@code work} as a flat participant of the bound joinable transaction: any {@link Throwable}
     * marks the outer one rollback-only, so a caller that swallows it cannot commit a half-done unit
     * ({@code DATABASE-CORE-TRANSACTION-14}); the throwable itself propagates unchanged.
     */
    private <T> @Nullable T join(@NotNull BoundConnection outer, @NotNull Supplier<T> work) {
        try {
            return work.get();
        } catch (Throwable e) {
            outer.rollbackOnly = true;
            throw sneakyThrow(e);
        }
    }

    private <T> @Nullable T run(@NotNull Supplier<T> work, boolean joinable) {

        Connection connection = openConnection();
        boolean originalAutoCommit;
        try {
            // Read the ORIGINAL value before switching and restore it verbatim in
            // commit(...)/rollback(...)
            // below, the same read-before-switch shape as enforceAutoCommit in withConnection(...).
            originalAutoCommit = connection.getAutoCommit();
            connection.setAutoCommit(false);
        } catch (SQLException e) {
            closeQuietly(connection);
            throw new KekropDatabaseException(
                    "Failed to switch the connection to manual-commit mode for transaction(...).",
                    e);
        }

        BoundConnection self = new BoundConnection(connection, joinable);
        bound.set(self);
        try {
            T result;
            try {
                result = work.get();
            } catch (Throwable e) {
                // Catching Throwable (not just RuntimeException|Error) is deliberate:
                // Supplier<T>.get()
                // declares no checked exceptions, but the JVM does not enforce that at the bytecode
                // level,
                // so a checked exception smuggled through via a sneaky-throw would otherwise bypass
                // this
                // catch and abandon the connection with an open transaction, never rolled back,
                // committed
                // or released. sneakyThrow rethrows the exact same instance unchecked, preserving
                // the
                // "rethrows unchanged" contract for every Throwable kind.
                rollback(connection, originalAutoCommit);
                throw sneakyThrow(e);
            }
            if (self.rollbackOnly) {
                rollback(connection, originalAutoCommit);
                throw new KekropDatabaseException(
                        "A joined transaction(...) or joinableTransaction(...) failed, so the enclosing "
                                + "joinableTransaction(...) was rolled back instead of committed "
                                + "(DATABASE-CORE-TRANSACTION-14).");
            }
            commit(connection, originalAutoCommit);
            return result;
        } finally {
            bound.remove();
        }
    }

    /**
     * Whether a transaction of either kind, from {@link #transaction} or {@link
     * #joinableTransaction}, is bound to the calling thread. A nested {@link #transaction} or {@link
     * #joinableTransaction} joins the bound one only when it is joinable, and is refused otherwise, so
     * this tells a caller whether it is inside a transaction at all. It backs the public {@code
     * KekropDatabase.isTransactionBound()} ({@code DATABASE-CORE-TRANSACTION-16}); for example, an
     * operation that needs atomicity across several statements (the upsert) rides the caller's
     * transaction when there is one and opens its own when there is none.
     *
     * @return {@code true} if the calling thread is inside a transaction of either kind
     */
    public boolean isTransactionBound() {
        return bound.get() != null;
    }

    /**
     * The single internal execution point every generated persistence method and the raw lane route
     * through: rides the transaction connection bound to the calling thread (if {@link #transaction} or
     * {@link #joinableTransaction} is active on it), otherwise borrows a fresh connection from {@link
     * #dataSource}, runs {@code action} once in auto-commit mode, and always releases it — the
     * "auto-commit per operation" default.
     *
     * @param <T>    the type {@code action} produces
     * @param action the callback to run against a connection (fresh and auto-committed, or the bound
     *               transaction's)
     * @return {@code action}'s own result
     * @throws KekropDatabaseException wrapping any {@link SQLException} thrown by {@code action} or by
     *                                 obtaining the connection
     * @throws NullPointerException    if {@code action} is {@code null}
     */
    public <T> @Nullable T withConnection(@NotNull ConnectionCallback<T> action) {
        Objects.requireNonNull(action, "action");

        BoundConnection existing = bound.get();
        if (existing != null) {
            return runCallback(existing.connection(), action);
        }

        Connection connection = openConnection();
        boolean restoreAutoCommitOff = enforceAutoCommit(connection);
        try {
            return runCallback(connection, action);
        } finally {
            // A connection whose auto-commit restoration itself failed was already discarded by
            // restoreAutoCommitOffQuietly() (via discardQuietly -> abort()); closing it here too
            // would
            // re-queue an aborted physical connection into the pool's idle set (release() after
            // discard), silently drifting the pool above its documented fixed size.
            // Only close when restoration succeeded (or was not needed).
            if (!restoreAutoCommitOff || restoreAutoCommitOffQuietly(connection)) {
                closeQuietly(connection);
            }
        }
    }

    /**
     * Guarantees auto-commit mode on a freshly borrowed connection for the "auto-commit per operation"
     * default. The guarantee otherwise holds only for a {@link ConnectionPool}-backed {@link
     * #dataSource}; the injected-{@link javax.sql.DataSource} seam ({@code KekropDatabase.open(DataSource,
     * KekropDatabaseConfig)}) is commonly a production pool (e.g. HikariCP) that may be configured with
     * {@code autoCommit=false}, in which case every non-transactional {@code save}/{@code delete}
     * would otherwise run inside an implicit transaction that is never committed — a silent data loss on
     * connection return.
     *
     * @return {@code true} if the connection's original auto-commit value was {@code false} and had to be
     *         switched — the caller must restore it (see {@link #restoreAutoCommitOffQuietly}) before the
     *         connection returns to {@link #dataSource}
     * @throws KekropDatabaseException if reading or switching the auto-commit mode fails; the connection
     *                                 is released before this method throws
     */
    private boolean enforceAutoCommit(@NotNull Connection connection) {
        boolean originalAutoCommit;
        try {
            originalAutoCommit = connection.getAutoCommit();
        } catch (SQLException e) {
            closeQuietly(connection);
            throw new KekropDatabaseException(
                    "Failed to read the auto-commit mode of a connection borrowed for withConnection(...).",
                    e);
        }
        if (originalAutoCommit) {
            return false;
        }
        try {
            connection.setAutoCommit(true);
        } catch (SQLException e) {
            closeQuietly(connection);
            throw new KekropDatabaseException(
                    "Failed to switch a borrowed connection to auto-commit mode for withConnection(...).",
                    e);
        }
        return true;
    }

    /**
     * Restores {@code autoCommit=false} on a connection {@link #enforceAutoCommit} switched, before it
     * returns to {@link #dataSource} — the connection must go back exactly as it was borrowed, since its
     * lifecycle belongs to whoever configured and supplied that {@link javax.sql.DataSource}.
     *
     * @return {@code true} if restoration succeeded and the connection is still safe to {@link
     *         #closeQuietly}; {@code false} if restoration failed and the connection was already
     *         discarded via {@link #discardQuietly} — the caller MUST NOT close it afterward, or the
     *         already-aborted physical connection is re-queued into the pool's idle set
     */
    private boolean restoreAutoCommitOffQuietly(@NotNull Connection connection) {
        try {
            connection.setAutoCommit(false);
            return true;
        } catch (SQLException e) {
            discardQuietly(connection);
            return false;
        }
    }

    private <T> T runCallback(
            @NotNull Connection connection, @NotNull ConnectionCallback<T> action) {
        try {
            return action.doInConnection(connection);
        } catch (SQLException e) {
            throw new KekropDatabaseException("Database operation failed.", e);
        }
    }

    private @NotNull Connection openConnection() {
        try {
            return dataSource.getConnection();
        } catch (SQLException e) {
            throw new KekropDatabaseException("Failed to obtain a connection.", e);
        }
    }

    private void commit(@NotNull Connection connection, boolean originalAutoCommit) {
        try {
            connection.commit();
        } catch (SQLException e) {
            discardQuietly(connection);
            throw new KekropDatabaseException("Failed to commit the transaction.", e);
        }
        restoreAndClose(connection, originalAutoCommit);
    }

    private void rollback(@NotNull Connection connection, boolean originalAutoCommit) {
        try {
            connection.rollback();
        } catch (SQLException e) {
            // The connection's state is unknown after a failed rollback — discard it rather than
            // risk
            // returning a corrupted connection to the pool (the connection-hygiene rule above). The
            // original work exception that triggered this rollback is what reaches the caller, not
            // this
            // secondary failure.
            discardQuietly(connection);
            return;
        }
        restoreAndClose(connection, originalAutoCommit);
    }

    /**
     * Restores {@code originalAutoCommit} — the value {@link #run} read off the connection BEFORE
     * switching it to manual-commit mode, never a hard-coded {@code true} — before the connection
     * returns to {@link #dataSource}.
     */
    private void restoreAndClose(@NotNull Connection connection, boolean originalAutoCommit) {
        try {
            connection.setAutoCommit(originalAutoCommit);
            connection.close();
        } catch (SQLException e) {
            discardQuietly(connection);
        }
    }

    private void closeQuietly(@NotNull Connection connection) {
        try {
            connection.close();
        } catch (SQLException e) {
            discardQuietly(connection);
        }
    }

    private void discardQuietly(@NotNull Connection connection) {
        try {
            connection.abort(Runnable::run);
        } catch (SQLException ignored) {
            // Best-effort: nothing further to do if even abort() fails.
        }
    }

    /**
     * Rethrows {@code t} unchecked, whatever its declared checked/unchecked status — the mirror image of
     * the sneaky-throw technique used to smuggle a checked exception past {@code Supplier<T>.get()}'s
     * unchecked-only signature in the first place. Delegates to {@link #sneakyThrow0} with the type
     * parameter inferred as {@link RuntimeException} (the type-erasure trick behind {@code
     * lombok.Lombok.sneakyThrow} / {@code @SneakyThrows}): the cast at that call site is unchecked but
     * always succeeds at runtime because the JVM does not verify a {@code throw}'s declared exception
     * type, only the compiler does — and only at the call site, which this bypasses. Returning {@link
     * RuntimeException} (rather than {@code void}) lets every caller write {@code throw sneakyThrow(t);},
     * so the compiler recognizes the statement as unreachable-after, exactly like a normal unchecked
     * throw.
     */
    private static @NotNull RuntimeException sneakyThrow(@NotNull Throwable t) {
        return sneakyThrow0(t);
    }

    @SuppressWarnings("unchecked")
    private static <T extends Throwable> T sneakyThrow0(@NotNull Throwable t) throws T {
        throw (T) t;
    }
}
