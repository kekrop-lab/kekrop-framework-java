package org.kekrop.database.core.changelog;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.core.config.KekropDatabaseConfig;
import org.kekrop.database.core.dialect.Dialect;
import org.kekrop.database.core.schema.SchemaReconciler;

/**
 * The change-log runtime engine ({@code DATABASE-CORE-RUNNER-1}): applies a data-preserving change
 * log at {@code open(...)}, called by {@code KekropDatabase.reconcileSchema} strictly before
 * {@link SchemaReconciler#reconcile(Dialect, Connection, KekropDatabaseConfig, Set)} runs on the same
 * connection. Stateless; all state lives in the database's history table.
 *
 * <p>History table: {@code DATABASE-CORE-RUNNER-12}.
 *
 * <p>Lock: {@code DATABASE-CORE-RUNNER-3}, {@code DATABASE-CORE-RUNNER-4}.
 *
 * <p>Baseline: {@code DATABASE-CORE-RUNNER-5}.
 *
 * <p>DAG walk: {@code DATABASE-CORE-RUNNER-7}, {@code DATABASE-CORE-RUNNER-8}.
 *
 * <p>Per-entry transaction: {@code DATABASE-CORE-RUNNER-11}.
 *
 * <p>Not instantiable — every member is static.
 */
public final class ChangeLogRunner {

    /**
     * The history table's logical name — {@code tableNamePrefix + HISTORY_TABLE_LOGICAL_NAME} is its
     * physical name, the exact value {@link Dialect#ensureChangeLogHistoryTable} creates.
     */
    public static final @NotNull String HISTORY_TABLE_LOGICAL_NAME = "schema_history";

    private ChangeLogRunner() {}

    /**
     * Applies every missing change-log release/entry against {@code connection}, then returns; {@link
     * SchemaReconciler#reconcile(Dialect, Connection, KekropDatabaseConfig, Set) SchemaReconciler#reconcile}
     * is the caller's next step and is not called from here. The change-log lock is held for the whole
     * call and released before it returns, also on failure.
     *
     * @param dialect    the resolved dialect, supplying the lock/history-table SPI methods, never
     *                   {@code null}
     * @param connection the connection to apply the change log on — borrowed and released by the
     *                   caller, as for {@link SchemaReconciler#reconcile(Dialect, Connection,
     *                   KekropDatabaseConfig, Set) reconcile}; its autocommit mode is restored after each
     *                   entry; never {@code null}
     * @param config     the open database's configuration, supplying the registry name and table-name
     *                   prefix the lock key and the history table are both scoped under, never
     *                   {@code null}
     * @param changeLog  the change log to apply, never {@code null} — {@link ChangeLog#databaseName()}
     *                   is expected (not enforced) to equal {@code config.name()}
     * @throws NullPointerException    if an argument is {@code null}
     * @throws KekropDatabaseException wrapping a lock/table/history {@link SQLException}, an entry's own
     *                                 {@link SQLException} (rolled back before being wrapped), a checksum
     *                                 mismatch on an already-applied release/entry, an applied release
     *                                 outside this artifact's own history, a release referenced but not
     *                                 supplied, a duplicate release id, a cycle in the supplied release
     *                                 history, or a {@link ChangeLogEntry} that commits, rolls back,
     *                                 closes or changes the autocommit mode of its connection
     */
    public static void apply(
            @NotNull Dialect dialect,
            @NotNull Connection connection,
            @NotNull KekropDatabaseConfig config,
            @NotNull ChangeLog changeLog) {
        Objects.requireNonNull(dialect, "dialect");
        Objects.requireNonNull(connection, "connection");
        Objects.requireNonNull(config, "config");
        Objects.requireNonNull(changeLog, "changeLog");

        String prefix = config.tableNamePrefix();
        String databaseName = config.name();
        try {
            dialect.lockChangeLog(connection, databaseName, prefix);
        } catch (SQLException e) {
            throw new KekropDatabaseException("Failed to acquire the change-log lock.", e);
        }
        try {
            applyLocked(dialect, connection, prefix, changeLog);
        } catch (RuntimeException e) {
            // Never let a lock-release failure below REPLACE the real failure above (a plain
            // try/finally
            // shape would, per the JLS: an exception thrown from a finally block discards whatever
            // the
            // try block was already throwing) — attach it as suppressed instead, so both are
            // visible on
            // the one exception that actually propagates.
            unlockQuietly(dialect, connection, databaseName, prefix, e);
            throw e;
        }
        try {
            dialect.unlockChangeLog(connection, databaseName, prefix);
        } catch (SQLException e) {
            throw new KekropDatabaseException("Failed to release the change-log lock.", e);
        }
    }

    private static void unlockQuietly(
            @NotNull Dialect dialect,
            @NotNull Connection connection,
            @NotNull String databaseName,
            @NotNull String tableNamePrefix,
            @NotNull RuntimeException primaryFailure) {
        try {
            dialect.unlockChangeLog(connection, databaseName, tableNamePrefix);
        } catch (SQLException unlockFailure) {
            primaryFailure.addSuppressed(unlockFailure);
        }
    }

    private static void applyLocked(
            @NotNull Dialect dialect,
            @NotNull Connection connection,
            @NotNull String tableNamePrefix,
            @NotNull ChangeLog changeLog) {
        try {
            // Introspected BEFORE the history table is created, so that table's imminent creation
            // never
            // counts as "a framework table already exists" in the baseline check below. The history
            // table's physical name is ALSO excluded even if it already exists from an earlier
            // open():
            // it is change-log bookkeeping, not a model table, so it must not by itself defeat
            // baseline
            // detection on an otherwise empty database.
            String historyTablePhysicalName = tableNamePrefix + HISTORY_TABLE_LOGICAL_NAME;
            boolean hasFrameworkTable =
                    dialect.introspect(connection, tableNamePrefix).stream()
                            .anyMatch(table ->
                                    !table.physicalName().equals(historyTablePhysicalName));
            dialect.ensureChangeLogHistoryTable(connection, tableNamePrefix);
            List<AppliedChangeLogEntry> applied =
                    dialect.appliedChangeLogEntries(connection, tableNamePrefix);
            Map<String, AppliedChangeLogEntry> appliedById = indexById(applied);

            Map<String, ChangeLogRelease> byId = indexReleasesById(changeLog.releases());
            Set<String> appliedReleaseIds = new HashSet<>(appliedById.keySet());
            appliedReleaseIds.retainAll(byId.keySet());
            List<ChangeLogRelease> ancestry =
                    ancestryInOrder(changeLog.heads(), byId, appliedReleaseIds);

            boolean baseline = applied.isEmpty() && !hasFrameworkTable;
            if (baseline) {
                applyBaseline(dialect, connection, tableNamePrefix, ancestry, changeLog.current());
            } else {
                for (ChangeLogRelease release : ancestry) {
                    applyRelease(dialect, connection, tableNamePrefix, release, appliedById);
                }
                for (ChangeLogEntry entry : changeLog.current()) {
                    applyOrVerifyEntry(dialect, connection, tableNamePrefix, entry, appliedById);
                }
            }
        } catch (SQLException e) {
            throw new KekropDatabaseException("Change-log application failed.", e);
        }
    }

    /**
     * Baseline path (empty database): nothing is actually run — every release/entry in {@code ancestry}, and every {@code
     * current} entry, is recorded as applied with {@code baseline = true} (the schema was already built
     * straight from the model by the {@link SchemaReconciler#reconcile(Dialect, Connection,
     * KekropDatabaseConfig, Set) reconcile} call that runs immediately after
     * {@link #apply} returns). A crash partway through this pass is a known limitation ({@code
     * DATABASE-CORE-RUNNER-6}): a resumed {@code open(...)} would see SOME rows already recorded —
     * {@code applied.isEmpty} would then be {@code false} — and fall through to the ordinary path.
     */
    private static void applyBaseline(
            @NotNull Dialect dialect,
            @NotNull Connection connection,
            @NotNull String tableNamePrefix,
            @NotNull List<@NotNull ChangeLogRelease> ancestry,
            @NotNull List<@NotNull ChangeLogEntry> currentEntries)
            throws SQLException {
        for (ChangeLogRelease release : ancestry) {
            for (ChangeLogEntry entry : release.entries()) {
                dialect.recordChangeLogApplied(
                        connection, tableNamePrefix, entry.id(), entry.checksum(), true);
            }
            dialect.recordChangeLogApplied(
                    connection, tableNamePrefix, release.id(), release.checksum(), true);
        }
        for (ChangeLogEntry entry : currentEntries) {
            dialect.recordChangeLogApplied(
                    connection, tableNamePrefix, entry.id(), entry.checksum(), true);
        }
    }

    /**
     * Applies one release from {@code ancestry} (ordinary, non-baseline path): a release whose OWN row
     * already exists in {@code appliedById} is checksum-verified and never re-touched (its
     * entries are not re-visited even individually); otherwise every one of its entries is individually
     * checksum-verified/skipped/applied ({@link #applyOrVerifyEntry}, safe to call on an entry already
     * recorded from an earlier, interrupted attempt at this same release), and only once every entry has
     * succeeded is the release's own row recorded — a plain follow-up statement outside any entry's
     * transaction (the per-entry transaction covers an ENTRY's row, never the release-level one).
     */
    private static void applyRelease(
            @NotNull Dialect dialect,
            @NotNull Connection connection,
            @NotNull String tableNamePrefix,
            @NotNull ChangeLogRelease release,
            @NotNull Map<@NotNull String, @NotNull AppliedChangeLogEntry> appliedById)
            throws SQLException {
        AppliedChangeLogEntry releaseRow = appliedById.get(release.id());
        if (releaseRow != null) {
            verifyChecksum(release.id(), releaseRow.checksum(), release.checksum());
            return;
        }
        for (ChangeLogEntry entry : release.entries()) {
            applyOrVerifyEntry(dialect, connection, tableNamePrefix, entry, appliedById);
        }
        dialect.recordChangeLogApplied(
                connection, tableNamePrefix, release.id(), release.checksum(), false);
    }

    private static @NotNull Map<@NotNull String, @NotNull AppliedChangeLogEntry> indexById(
            @NotNull List<@NotNull AppliedChangeLogEntry> applied) {
        Map<String, AppliedChangeLogEntry> byId = new HashMap<>();
        for (AppliedChangeLogEntry entry : applied) {
            byId.put(entry.id(), entry);
        }
        return byId;
    }

    private static @NotNull Map<@NotNull String, @NotNull ChangeLogRelease> indexReleasesById(
            @NotNull List<@NotNull ChangeLogRelease> releases) {
        Map<String, ChangeLogRelease> byId = new LinkedHashMap<>();
        for (ChangeLogRelease release : releases) {
            if (byId.put(release.id(), release) != null) {
                throw new KekropDatabaseException(
                        "Duplicate change-log release id '"
                                + release.id()
                                + "' in the supplied release "
                                + "history.");
            }
        }
        return byId;
    }

    /**
     * The DAG walk ({@code DATABASE-CORE-RUNNER-7}): every {@code heads} entry is walked backward
     * through {@code after} to build the full ancestry (never stopping at the first already-applied
     * node, so a diamond is covered), every already-applied release id outside that ancestry fails
     * startup by name, and the WHOLE ancestry — not only a "not yet applied" subset, since {@link
     * #applyRelease} handles the already-applied case per release — is returned in topological
     * (parents-first) order.
     */
    private static @NotNull List<@NotNull ChangeLogRelease> ancestryInOrder(
            @NotNull List<@NotNull String> heads,
            @NotNull Map<@NotNull String, @NotNull ChangeLogRelease> byId,
            @NotNull Set<@NotNull String> appliedReleaseIds) {
        Set<String> ancestry = new LinkedHashSet<>();
        Deque<String> stack = new ArrayDeque<>(heads);
        while (!stack.isEmpty()) {
            String id = stack.pop();
            if (!ancestry.add(id)) {
                continue;
            }
            ChangeLogRelease release = byId.get(id);
            if (release == null) {
                throw new KekropDatabaseException(
                        "Change-log release '"
                                + id
                                + "' is referenced (directly, or via an 'after' "
                                + "pointer) but not present in the supplied release history.");
            }
            for (String parent : release.after()) {
                stack.push(parent);
            }
        }

        for (String appliedId : appliedReleaseIds) {
            if (!ancestry.contains(appliedId)) {
                throw new KekropDatabaseException(
                        "The database already holds change-log release '"
                                + appliedId
                                + "' applied, but this artifact's own release history (heads "
                                + heads
                                + ") does not contain it — deploy a version that includes it.");
            }
        }

        return topologicalOrder(ancestry, byId);
    }

    /**
     * Depth-first, parents-before-children ordering of {@code ancestryIds} via each release's {@link
     * ChangeLogRelease#after()} pointers, walked in list order — deterministic for a merge node with two
     * or more parents. A {@code visiting} marker detects a cycle in the supplied history and fails fast
     * rather than recursing forever; the DAG is expected acyclic, but this method does not assume it.
     */
    private static @NotNull List<@NotNull ChangeLogRelease> topologicalOrder(
            @NotNull Set<@NotNull String> ancestryIds,
            @NotNull Map<@NotNull String, @NotNull ChangeLogRelease> byId) {
        List<ChangeLogRelease> ordered = new ArrayList<>();
        Set<String> visited = new HashSet<>();
        Set<String> visiting = new HashSet<>();
        for (String id : ancestryIds) {
            visit(id, ancestryIds, byId, visited, visiting, ordered);
        }
        return ordered;
    }

    private static void visit(
            @NotNull String id,
            @NotNull Set<@NotNull String> ancestryIds,
            @NotNull Map<@NotNull String, @NotNull ChangeLogRelease> byId,
            @NotNull Set<@NotNull String> visited,
            @NotNull Set<@NotNull String> visiting,
            @NotNull List<@NotNull ChangeLogRelease> ordered) {
        if (visited.contains(id) || !ancestryIds.contains(id)) {
            return;
        }
        if (!visiting.add(id)) {
            throw new KekropDatabaseException(
                    "Change-log release history contains a cycle involving release '" + id + "'.");
        }
        ChangeLogRelease release =
                Objects.requireNonNull(
                        byId.get(id),
                        "release '"
                                + id
                                + "' was already validated present during ancestry computation");
        for (String parent : release.after()) {
            visit(parent, ancestryIds, byId, visited, visiting, ordered);
        }
        visiting.remove(id);
        visited.add(id);
        ordered.add(release);
    }

    /**
     * Applies one entry, or verifies it needs no (re-)application: an entry already present in {@code
     * appliedById} (by {@link ChangeLogEntry#id}) is never re-applied — only checksum-compared, failing
     * fast on a mismatch.
     */
    private static void applyOrVerifyEntry(
            @NotNull Dialect dialect,
            @NotNull Connection connection,
            @NotNull String tableNamePrefix,
            @NotNull ChangeLogEntry entry,
            @NotNull Map<@NotNull String, @NotNull AppliedChangeLogEntry> appliedById)
            throws SQLException {
        AppliedChangeLogEntry already = appliedById.get(entry.id());
        if (already != null) {
            verifyChecksum(entry.id(), already.checksum(), entry.checksum());
            return;
        }

        boolean originalAutoCommit = connection.getAutoCommit();
        connection.setAutoCommit(false);
        boolean committed = false;
        try {
            // ChangeLogEntry#apply and SchemaChange#apply both promise never to commit, roll back
            // or
            // change the autocommit mode of the connection (ChangeLogRunner owns that boundary). A
            // promise alone would let an entry commit prematurely and survive even when the entry
            // is
            // never recorded as applied, breaking crash safety. The connection passed to apply() is
            // therefore a guarding proxy that rejects exactly those calls (plus close()), so a
            // violation
            // fails loudly here and is rolled back like any other entry failure (the finally block
            // below). The resolved dialect is passed through unwrapped; only the connection is
            // guarded.
            entry.apply(rejectingTransactionControl(connection), dialect);
            dialect.recordChangeLogApplied(
                    connection, tableNamePrefix, entry.id(), entry.checksum(), false);
            connection.commit();
            committed = true;
        } finally {
            if (!committed) {
                connection.rollback();
            }
            connection.setAutoCommit(originalAutoCommit);
        }
    }

    /**
     * Wraps {@code connection} in a dynamic {@link Proxy} that delegates every call to it unchanged,
     * except {@code commit}/{@code rollback}/{@code setAutoCommit(boolean)}/{@code close}, which
     * fail with a {@link KekropDatabaseException} instead of reaching the real connection — the
     * runtime-enforced half of {@link ChangeLogEntry#apply}'s "never commits, rolls back, or changes
     * connection's autocommit mode" and "must not close connection — it is borrowed, not owned" contract.
     * Used only around the one {@link ChangeLogEntry#apply} call; {@link #applyOrVerifyEntry}'s own
     * commit/rollback/setAutoCommit calls keep using the real, unwrapped {@code connection}.
     */
    private static @NotNull Connection rejectingTransactionControl(@NotNull Connection connection) {
        return (Connection)
                Proxy.newProxyInstance(
                        Connection.class.getClassLoader(),
                        new Class<?>[] {Connection.class},
                        new TransactionControlGuard(connection));
    }

    /** {@link InvocationHandler} backing {@link #rejectingTransactionControl}, which documents what it guards against. */
    private static final class TransactionControlGuard implements InvocationHandler {
        private final @NotNull Connection delegate;

        TransactionControlGuard(@NotNull Connection delegate) {
            this.delegate = delegate;
        }

        @Override
        public Object invoke(Object proxy, @NotNull Method method, Object @Nullable [] args)
                throws Throwable {
            String name = method.getName();
            // Object methods are handled on the proxy itself, never delegated (ConnectionPool's own
            // PooledConnectionHandler precedent): delegating equals()/hashCode() to the real
            // connection
            // breaks reflexivity and desynchronizes the pair.
            if ("equals".equals(name) && args != null && args.length == 1) {
                return proxy == args[0];
            }
            if ("hashCode".equals(name) && (args == null || args.length == 0)) {
                return System.identityHashCode(proxy);
            }
            switch (name) {
                case "commit":
                    throw new KekropDatabaseException(
                            "Change-log entry must not commit the connection itself — the change-log "
                                    + "runtime owns the transaction boundary ("
                                    + "ChangeLogEntry#apply / SchemaChange#apply).");
                case "rollback":
                    throw new KekropDatabaseException(
                            "Change-log entry must not roll back the connection itself — the change-log "
                                    + "runtime owns the transaction boundary ("
                                    + "ChangeLogEntry#apply / SchemaChange#apply).");
                case "setAutoCommit":
                    throw new KekropDatabaseException(
                            "Change-log entry must not change the connection's autocommit mode itself — "
                                    + "the change-log runtime owns the transaction boundary ("
                                    + "ChangeLogEntry#apply / SchemaChange#apply).");
                case "close":
                    // close() is rejected by name too: otherwise the runner's later
                    // commit()/rollback() on
                    // the now-closed real connection would throw, and the rollback failure in the
                    // applyOrVerifyEntry finally block would discard the commit failure (JLS
                    // 14.20.2),
                    // surfacing a generic "connection is closed" error that masks the real
                    // violation.
                    throw new KekropDatabaseException(
                            "Change-log entry must not close the connection itself — it is borrowed, not "
                                    + "owned (ChangeLogEntry#apply / "
                                    + "SchemaChange#apply).");
                default:
                    break;
            }
            try {
                return method.invoke(delegate, args);
            } catch (InvocationTargetException e) {
                Throwable cause = e.getCause();
                throw (cause != null) ? cause : e;
            }
        }
    }

    private static void verifyChecksum(
            @NotNull String id,
            @NotNull String recordedChecksum,
            @NotNull String suppliedChecksum) {
        if (!recordedChecksum.equals(suppliedChecksum)) {
            throw new KekropDatabaseException(
                    "Change-log '"
                            + id
                            + "' was already applied with checksum '"
                            + recordedChecksum
                            + "' but now resolves to a different checksum '"
                            + suppliedChecksum
                            + "' — an already-applied release/entry must never change.");
        }
    }
}
