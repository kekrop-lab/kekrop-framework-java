package org.kekrop.database.core;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import javax.sql.DataSource;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.database.SchemaMode;
import org.kekrop.database.core.changelog.AppliedChangeLogEntry;
import org.kekrop.database.core.changelog.ChangeLog;
import org.kekrop.database.core.changelog.ChangeLogOperation;
import org.kekrop.database.core.changelog.ChangeLogRegistry;
import org.kekrop.database.core.changelog.ChangeLogRunner;
import org.kekrop.database.core.config.KekropDatabaseConfig;
import org.kekrop.database.core.config.SchemaChangesMode;
import org.kekrop.database.core.dialect.Dialect;
import org.kekrop.database.core.dialect.DmlStatement;
import org.kekrop.database.core.dialect.SortKey;
import org.kekrop.database.core.dialect.WherePredicate;
import org.kekrop.database.core.metadata.AttributeMeta;
import org.kekrop.database.core.metadata.TableMeta;
import org.kekrop.database.core.schema.ActualTable;
import org.kekrop.database.core.schema.IdColumnState;
import org.kekrop.database.core.schema.SchemaOperation;

// Pins DATABASE-CORE-OPEN-5, DATABASE-CORE-ORPHAN-6.
/**
 * Bucket-A oracle for {@code KekropDatabase.applyChangeLog} — the glue tying {@link ChangeLogRegistry}
 * discovery, {@link ChangeLogRunner#apply} and the change-log history table's orphan-protection set into
 * {@code reconcileSchema} ({@code
 * FakeServiceLoaderDialect}'s own "none of these are actually reached" note left this branch genuinely
 * untested — this suite closes it).
 *
 * <p>Exercised through the package-private {@link KekropDatabase#reconcileSchema} test seam (precedent:
 * {@link KekropDatabaseVersionGuardTest}), with a registered {@link ChangeLog} and a {@link
 * TrackingChangeLogDialect} that records every change-log/DDL call it receives — proving both halves of
 * the wiring in one pass: {@link ChangeLogRunner#apply} genuinely runs (lock/unlock, the history table,
 * the empty-content DAG walk), and {@link org.kekrop.database.core.schema.SchemaReconciler#reconcile(org.kekrop.database.core.dialect.Dialect, java.sql.Connection,
 * org.kekrop.database.core.config.KekropDatabaseConfig, java.util.Set) SchemaReconciler#reconcile}
 * genuinely receives the history table's own physical name as an always-known name — proven by asserting
 * no {@link SchemaOperation.DropTable} is ever planned against it, even though {@link
 * TrackingChangeLogDialect#introspect} reports it as an actual (and hence, without that protection,
 * orphan) table under a non-empty, orphan-dropping-eligible prefix.
 */
@DisplayName("KekropDatabase.applyChangeLog wiring")
class KekropDatabaseChangeLogWiringTest {

    private static final int DECLARED_MAJOR = 18;
    private static final @NotNull String PREFIX = "kekrop_";
    private static final @NotNull String HISTORY_PHYSICAL_NAME =
            PREFIX + ChangeLogRunner.HISTORY_TABLE_LOGICAL_NAME;

    @Test
    @DisplayName(
            "a registered ChangeLog is discovered and applied via ChangeLogRunner before "
                    + "SchemaReconciler.reconcile runs, and the history table is protected from orphan-table "
                    + "dropping")
    void appliesARegisteredChangeLogAndProtectsTheHistoryTableFromOrphanDropping() {
        String databaseName = "changelog-wiring-test-" + UUID.randomUUID();
        TrackingChangeLogDialect dialect = new TrackingChangeLogDialect();
        Connection connection = connectionReportingMajor(DECLARED_MAJOR);

        // An empty ChangeLog is enough to prove the wiring: no release, no current entry, so the
        // DAG
        // walk trivially completes with nothing to apply -
        // lockChangeLog/ensureChangeLogHistoryTable
        // still both run, which is exactly the glue under test.
        ChangeLogRegistry.register(new ChangeLog(databaseName, List.of(), List.of(), List.of()));

        KekropDatabase.reconcileSchema(dialect, dataSourceFor(connection), config(databaseName));

        assertThat(dialect.lockCalls()).as("the change-log lock was acquired").isEqualTo(1);
        assertThat(dialect.unlockCalls()).as("the change-log lock was released").isEqualTo(1);
        assertThat(dialect.ensureTableCalls()).as("the history table was ensured").isEqualTo(1);
        assertThat(dialect.introspectCalls())
                .as(
                        "introspect runs twice: once for ChangeLogRunner's own baseline check, once inside "
                                + "SchemaReconciler.reconcile")
                .isEqualTo(2);
        assertThat(dialect.renderedOperations())
                .as(
                        "without alwaysKnownPhysicalNames protection, the history table (reported as an "
                                + "actual table under a non-empty, orphan-eligible prefix, but registered nowhere "
                                + "in EntityRegistry) would be planned as an orphan DropTable - it must not be")
                .noneMatch(operation ->
                        operation instanceof SchemaOperation.DropTable(String table)
                                && table.equals(HISTORY_PHYSICAL_NAME));
    }

    @Test
    @DisplayName(
            "reconcileSchema skips the change-log mechanism entirely when no ChangeLog is registered "
                    + "for this database name - every earlier caller's behaviour is unchanged")
    void skipsTheChangeLogMechanismWhenNoChangeLogIsRegistered() {
        String databaseName = "changelog-wiring-test-none-" + UUID.randomUUID();
        TrackingChangeLogDialect dialect = new TrackingChangeLogDialect();
        Connection connection = connectionReportingMajor(DECLARED_MAJOR);

        KekropDatabase.reconcileSchema(dialect, dataSourceFor(connection), config(databaseName));

        assertThat(dialect.lockCalls())
                .as("no ChangeLog registered: the lock is never even attempted")
                .isZero();
        assertThat(dialect.ensureTableCalls()).isZero();
        assertThat(dialect.introspectCalls())
                .as(
                        "introspect still runs exactly once - SchemaReconciler.reconcile's own call, "
                                + "unaffected by the change-log mechanism being skipped")
                .isEqualTo(1);
    }

    private static @NotNull KekropDatabaseConfig config(@NotNull String databaseName) {
        return new KekropDatabaseConfig(
                "jdbc:x", null, null, null, databaseName, PREFIX, 10, true, SchemaChangesMode.AUTO);
    }

    /**
     * A hand-written {@link Dialect} recording every change-log/DDL call, and reporting the history
     * table itself as an already-existing actual table on every {@link #introspect} call — the shape
     * needed to prove the orphan-protection wiring actually does something (an unprotected, unregistered
     * actual table under a non-empty prefix with {@code schemaDropOrphans() == true} is exactly the
     * orphan-table case). Every DML method throws (precedent: {@code
     * org.kekrop.database.core.schema.RecordingDialect}'s "narrow, purpose-built fake" stance) — this
     * suite exercises schema reconciliation and the change-log runtime only.
     */
    private static final class TrackingChangeLogDialect implements Dialect {

        private int lockCalls;
        private int unlockCalls;
        private int ensureTableCalls;
        private int introspectCalls;
        private final @NotNull List<@NotNull SchemaOperation> renderedOperations =
                new ArrayList<>();

        int lockCalls() {
            return lockCalls;
        }

        int unlockCalls() {
            return unlockCalls;
        }

        int ensureTableCalls() {
            return ensureTableCalls;
        }

        int introspectCalls() {
            return introspectCalls;
        }

        @NotNull
        List<@NotNull SchemaOperation> renderedOperations() {
            return renderedOperations;
        }

        @Override
        public @NotNull String name() {
            return "tracking-changelog-dialect";
        }

        @Override
        public int supportedServerMajorVersion() {
            return DECLARED_MAJOR;
        }

        @Override
        public @NotNull DmlStatement insertSql(
                @NotNull String physicalTableName, @NotNull TableMeta table) {
            throw new UnsupportedOperationException("TrackingChangeLogDialect covers wiring only.");
        }

        @Override
        public @NotNull DmlStatement updateSql(
                @NotNull String physicalTableName,
                @NotNull TableMeta table,
                @Nullable WherePredicate versionPredicate) {
            throw new UnsupportedOperationException("TrackingChangeLogDialect covers wiring only.");
        }

        @Override
        public @NotNull DmlStatement selectByIdSql(
                @NotNull String physicalTableName, @NotNull TableMeta table) {
            throw new UnsupportedOperationException("TrackingChangeLogDialect covers wiring only.");
        }

        @Override
        public @NotNull DmlStatement countSql(
                @NotNull String physicalTableName,
                @NotNull TableMeta table,
                @Nullable WherePredicate where) {
            throw new UnsupportedOperationException("TrackingChangeLogDialect covers wiring only.");
        }

        @Override
        public @NotNull DmlStatement deleteSql(
                @NotNull String physicalTableName, @NotNull TableMeta table) {
            throw new UnsupportedOperationException("TrackingChangeLogDialect covers wiring only.");
        }

        @Override
        public @NotNull DmlStatement upsertSql(
                @NotNull String physicalTableName,
                @NotNull TableMeta table,
                @NotNull List<@NotNull String> keyColumns,
                boolean overwrite) {
            throw new UnsupportedOperationException(
                    "not exercised: this dialect does not cover upsert");
        }

        @Override
        public @NotNull DmlStatement deleteWhereSql(
                @NotNull String physicalTableName,
                @NotNull TableMeta table,
                @NotNull WherePredicate where) {
            throw new UnsupportedOperationException(
                    "not exercised: this dialect does not cover delete by predicate");
        }

        @Override
        public @NotNull DmlStatement lockedBatchSelectSql(
                @NotNull String physicalTableName,
                @NotNull TableMeta table,
                @NotNull WherePredicate where,
                int limit) {
            throw new UnsupportedOperationException(
                    "not exercised: this dialect does not cover batched locking reads");
        }

        @Override
        public @NotNull DmlStatement lockedSelectSql(
                @NotNull String physicalTableName,
                @NotNull TableMeta table,
                @NotNull WherePredicate where) {
            throw new UnsupportedOperationException(
                    "not exercised: this dialect does not cover upsert");
        }

        @Override
        public @NotNull List<@NotNull ActualTable> introspect(
                @NotNull Connection connection, @NotNull String tableNamePrefix) {
            introspectCalls++;
            TableMeta meta =
                    new TableMeta(
                            ChangeLogRunner.HISTORY_TABLE_LOGICAL_NAME,
                            SchemaMode.MANAGED,
                            List.of(),
                            List.of());
            return List.of(
                    new ActualTable(
                            HISTORY_PHYSICAL_NAME,
                            meta,
                            IdColumnState.OK,
                            List.of(),
                            List.of(),
                            List.of()));
        }

        @Override
        public @NotNull List<@NotNull String> ddl(@NotNull SchemaOperation operation) {
            renderedOperations.add(operation);
            return List.of();
        }

        @Override
        public @NotNull List<@NotNull String> externalIdBackfillDdl(
                @NotNull String physicalTableName, @NotNull AttributeMeta column) {
            throw new UnsupportedOperationException("TrackingChangeLogDialect covers wiring only.");
        }

        @Override
        public @NotNull List<@NotNull String> timestampBackfillDdl(
                @NotNull String physicalTableName, @NotNull AttributeMeta column) {
            throw new UnsupportedOperationException("TrackingChangeLogDialect covers wiring only.");
        }

        @Override
        public @NotNull DmlStatement pagedSelectSql(
                @NotNull String physicalTableName,
                @NotNull TableMeta table,
                @NotNull List<@NotNull SortKey> sortKeys,
                boolean paged,
                @Nullable WherePredicate where) {
            throw new UnsupportedOperationException("TrackingChangeLogDialect covers wiring only.");
        }

        @Override
        public @NotNull DmlStatement pagedSelectWithTotalSql(
                @NotNull String physicalTableName,
                @NotNull TableMeta table,
                @NotNull List<@NotNull SortKey> sortKeys,
                @Nullable WherePredicate where) {
            throw new UnsupportedOperationException("TrackingChangeLogDialect covers wiring only.");
        }

        @Override
        public void lockChangeLog(
                @NotNull Connection connection,
                @NotNull String databaseName,
                @NotNull String tableNamePrefix) {
            lockCalls++;
        }

        @Override
        public void unlockChangeLog(
                @NotNull Connection connection,
                @NotNull String databaseName,
                @NotNull String tableNamePrefix) {
            unlockCalls++;
        }

        @Override
        public void ensureChangeLogHistoryTable(
                @NotNull Connection connection, @NotNull String tableNamePrefix) {
            ensureTableCalls++;
        }

        @Override
        public @NotNull List<@NotNull AppliedChangeLogEntry> appliedChangeLogEntries(
                @NotNull Connection connection, @NotNull String tableNamePrefix) {
            return List.of();
        }

        @Override
        public void recordChangeLogApplied(
                @NotNull Connection connection,
                @NotNull String tableNamePrefix,
                @NotNull String id,
                @NotNull String checksum,
                boolean baseline) {
            throw new UnsupportedOperationException(
                    "TrackingChangeLogDialect's own ChangeLog is empty - nothing should ever be recorded.");
        }

        @Override
        public @NotNull List<@NotNull String> changeLogDdl(@NotNull ChangeLogOperation operation) {
            throw new UnsupportedOperationException("TrackingChangeLogDialect covers wiring only.");
        }
    }

    // --- Connection/DataSource fakes (precedent: KekropDatabaseVersionGuardTest's own)
    // -----------------

    private static @NotNull Connection connectionReportingMajor(int major) {
        return (Connection)
                Proxy.newProxyInstance(
                        Connection.class.getClassLoader(),
                        new Class<?>[] {Connection.class},
                        (proxy, method, args) ->
                                switch (method.getName()) {
                                    case "getMetaData" -> metadataReportingMajor(major);
                                    case "isClosed" -> false;
                                    case "equals" -> proxy == args[0];
                                    case "hashCode" -> System.identityHashCode(proxy);
                                    case "toString" -> "ChangeLogWiringFakeConnection";
                                    default -> defaultValueFor(method.getReturnType());
                                });
    }

    private static @NotNull DatabaseMetaData metadataReportingMajor(int major) {
        return (DatabaseMetaData)
                Proxy.newProxyInstance(
                        DatabaseMetaData.class.getClassLoader(),
                        new Class<?>[] {DatabaseMetaData.class},
                        (proxy, method, args) ->
                                switch (method.getName()) {
                                    case "getDatabaseMajorVersion" -> major;
                                    case "equals" -> proxy == args[0];
                                    case "hashCode" -> System.identityHashCode(proxy);
                                    case "toString" -> "ChangeLogWiringFakeMetaData";
                                    default -> defaultValueFor(method.getReturnType());
                                });
    }

    private static Object defaultValueFor(@NotNull Class<?> returnType) {
        if (!returnType.isPrimitive()) {
            return null;
        }
        if (returnType == boolean.class) {
            return false;
        }
        if (returnType == void.class) {
            return null;
        }
        return 0;
    }

    private static @NotNull DataSource dataSourceFor(@NotNull Connection connection) {
        return new DataSource() {
            @Override
            public Connection getConnection() {
                return connection;
            }

            @Override
            public Connection getConnection(String username, String password) {
                return connection;
            }

            @Override
            public <T> T unwrap(Class<T> iface) {
                throw new UnsupportedOperationException("not exercised");
            }

            @Override
            public boolean isWrapperFor(Class<?> iface) {
                return false;
            }

            @Override
            public java.io.PrintWriter getLogWriter() {
                return null;
            }

            @Override
            public void setLogWriter(java.io.PrintWriter out) {
                // not exercised
            }

            @Override
            public void setLoginTimeout(int seconds) {
                // not exercised
            }

            @Override
            public int getLoginTimeout() {
                return 0;
            }

            @Override
            public java.util.logging.Logger getParentLogger() {
                throw new UnsupportedOperationException("not exercised");
            }
        };
    }
}
