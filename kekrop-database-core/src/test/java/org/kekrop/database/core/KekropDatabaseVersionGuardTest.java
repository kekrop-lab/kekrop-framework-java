package org.kekrop.database.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.util.List;
import javax.sql.DataSource;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.core.changelog.AppliedChangeLogEntry;
import org.kekrop.database.core.changelog.ChangeLogOperation;
import org.kekrop.database.core.config.KekropDatabaseConfig;
import org.kekrop.database.core.config.SchemaChangesMode;
import org.kekrop.database.core.dialect.Dialect;
import org.kekrop.database.core.dialect.DmlStatement;
import org.kekrop.database.core.dialect.SortKey;
import org.kekrop.database.core.dialect.WherePredicate;
import org.kekrop.database.core.metadata.AttributeMeta;
import org.kekrop.database.core.metadata.TableMeta;
import org.kekrop.database.core.schema.ActualTable;
import org.kekrop.database.core.schema.SchemaOperation;

// Pins DATABASE-CORE-OPEN-3.
/**
 * Bucket-A oracle for the server major-version guard: {@link
 * KekropDatabase}'s shared open path refuses a mismatched server major version before {@link
 * org.kekrop.database.core.schema.SchemaReconciler} ever runs — never merely on {@link Dialect#name},
 * and never after any DDL has been planned or executed.
 *
 * <p>Exercised through the package-private {@link KekropDatabase#reconcileSchema} test seam (precedent:
 * {@link KekropDatabase#openInternal}), which lets this suite inject a {@link Dialect} declaring a fixed
 * version and a {@link Connection} reporting a configurable one, bypassing {@code DialectResolver}'s
 * real {@link java.util.ServiceLoader} discovery — the guard's own logic is what is under test here, not
 * dialect selection.
 */
@DisplayName("KekropDatabase server major-version guard")
class KekropDatabaseVersionGuardTest {

    private static final int DECLARED_MAJOR = 18;

    @Test
    @DisplayName("a matching server major version opens normally and reaches schema reconciliation")
    void matchingMajorVersionOpensNormallyAndReachesReconciliation() {
        DeclaringDialect dialect = new DeclaringDialect();
        Connection connection = connectionReportingMajor(DECLARED_MAJOR);

        KekropDatabase.reconcileSchema(
                dialect, dataSourceFor(connection), configNamed("version-guard-match"));

        assertThat(dialect.introspectReached())
                .as("a matching major version must let execution reach schema reconciliation")
                .isTrue();
    }

    @Test
    @DisplayName(
            "a mismatched server major version fails fast naming both versions, and never reaches "
                    + "schema reconciliation — no DDL is ever planned or executed")
    void mismatchedMajorVersionFailsFastBeforeAnyReconciliation() throws java.sql.SQLException {
        DeclaringDialect dialect = new DeclaringDialect();
        int foundMajor = DECLARED_MAJOR + 1;
        try (Connection connection = connectionReportingMajor(foundMajor)) {
            assertThatThrownBy(() ->
                            KekropDatabase.reconcileSchema(
                                    dialect,
                                    dataSourceFor(connection),
                                    configNamed("version-guard-mismatch")))
                    .isInstanceOf(KekropDatabaseException.class)
                    .hasMessageContaining(String.valueOf(DECLARED_MAJOR))
                    .hasMessageContaining(String.valueOf(foundMajor));

            assertThat(dialect.introspectReached())
                    .as(
                            "schema reconciliation — and therefore any DDL planning/execution — must never be "
                                    + "reached after a version mismatch")
                    .isFalse();
        }
    }

    @Test
    @DisplayName(
            "a driver failure while reading the server's own metadata is diagnosed separately from "
                    + "a genuine mismatch, names the dialect, and never reaches schema reconciliation")
    void metadataReadFailureIsDiagnosedSeparatelyAndNeverReachesReconciliation()
            throws java.sql.SQLException {
        DeclaringDialect dialect = new DeclaringDialect();
        java.sql.SQLException driverFailure = new java.sql.SQLException("driver connection reset");
        try (Connection connection = connectionFailingMetadataRead(driverFailure)) {
            assertThatThrownBy(() ->
                            KekropDatabase.reconcileSchema(
                                    dialect,
                                    dataSourceFor(connection),
                                    configNamed("version-guard-metadata-failure")))
                    .isInstanceOf(KekropDatabaseException.class)
                    .hasMessageContaining("Failed to read the connected server's major version")
                    .hasMessageContaining(dialect.name())
                    .hasCause(driverFailure);

            assertThat(dialect.introspectReached())
                    .as(
                            "a metadata-read failure must never let execution reach schema reconciliation "
                                    + "either")
                    .isFalse();
        }
    }

    // ------------------------------------------------------------------------------------------------
    // Test doubles
    // ------------------------------------------------------------------------------------------------

    /**
     * A minimal {@link Dialect} test double declaring {@link #DECLARED_MAJOR} (precedent: {@code
     * org.kekrop.database.core.dialect.FakeServiceLoaderDialect}). {@link #introspect} records whether
     * it was ever reached — the load-bearing observation that a mismatch never lets execution reach
     * schema reconciliation at all; {@link #ddl} always answers "nothing to execute", so no {@link
     * Connection#createStatement()} call is ever made even on the matching happy path, regardless of
     * whatever entities other test classes in this JVM have left registered in {@code EntityRegistry}.
     */
    private static class DeclaringDialect implements Dialect {
        private boolean introspectReached;

        @Override
        public @NotNull String name() {
            return "version-guard-test-dialect";
        }

        @Override
        public int supportedServerMajorVersion() {
            return DECLARED_MAJOR;
        }

        boolean introspectReached() {
            return introspectReached;
        }

        @Override
        public @NotNull DmlStatement insertSql(
                @NotNull String physicalTableName, @NotNull TableMeta table) {
            throw new UnsupportedOperationException(
                    "DeclaringDialect covers the version guard only.");
        }

        @Override
        public @NotNull DmlStatement updateSql(
                @NotNull String physicalTableName,
                @NotNull TableMeta table,
                @Nullable WherePredicate versionPredicate) {
            throw new UnsupportedOperationException(
                    "DeclaringDialect covers the version guard only.");
        }

        @Override
        public @NotNull DmlStatement selectByIdSql(
                @NotNull String physicalTableName, @NotNull TableMeta table) {
            throw new UnsupportedOperationException(
                    "DeclaringDialect covers the version guard only.");
        }

        @Override
        public @NotNull DmlStatement countSql(
                @NotNull String physicalTableName,
                @NotNull TableMeta table,
                @Nullable WherePredicate where) {
            throw new UnsupportedOperationException(
                    "DeclaringDialect covers the version guard only.");
        }

        @Override
        public @NotNull DmlStatement deleteSql(
                @NotNull String physicalTableName, @NotNull TableMeta table) {
            throw new UnsupportedOperationException(
                    "DeclaringDialect covers the version guard only.");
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
            introspectReached = true;
            return List.of();
        }

        @Override
        public @NotNull List<@NotNull String> ddl(@NotNull SchemaOperation operation) {
            return List.of();
        }

        @Override
        public @NotNull List<@NotNull String> externalIdBackfillDdl(
                @NotNull String physicalTableName, @NotNull AttributeMeta column) {
            // Same "always answers nothing to execute" precedent as ddl above.
            return List.of();
        }

        @Override
        public @NotNull List<@NotNull String> timestampBackfillDdl(
                @NotNull String physicalTableName, @NotNull AttributeMeta column) {
            // Same "always answers nothing to execute" precedent as ddl()/externalIdBackfillDdl()
            // above
            return List.of();
        }

        @Override
        public @NotNull DmlStatement pagedSelectSql(
                @NotNull String physicalTableName,
                @NotNull TableMeta table,
                @NotNull List<@NotNull SortKey> sortKeys,
                boolean paged,
                @Nullable WherePredicate where) {
            throw new UnsupportedOperationException(
                    "DeclaringDialect covers the version guard only.");
        }

        @Override
        public @NotNull DmlStatement pagedSelectWithTotalSql(
                @NotNull String physicalTableName,
                @NotNull TableMeta table,
                @NotNull List<@NotNull SortKey> sortKeys,
                @Nullable WherePredicate where) {
            throw new UnsupportedOperationException(
                    "DeclaringDialect covers the version guard only.");
        }

        @Override
        public void lockChangeLog(
                @NotNull Connection connection,
                @NotNull String databaseName,
                @NotNull String tableNamePrefix) {
            throw new UnsupportedOperationException(
                    "DeclaringDialect covers the version guard only.");
        }

        @Override
        public void unlockChangeLog(
                @NotNull Connection connection,
                @NotNull String databaseName,
                @NotNull String tableNamePrefix) {
            throw new UnsupportedOperationException(
                    "DeclaringDialect covers the version guard only.");
        }

        @Override
        public void ensureChangeLogHistoryTable(
                @NotNull Connection connection, @NotNull String tableNamePrefix) {
            throw new UnsupportedOperationException(
                    "DeclaringDialect covers the version guard only.");
        }

        @Override
        public @NotNull List<@NotNull AppliedChangeLogEntry> appliedChangeLogEntries(
                @NotNull Connection connection, @NotNull String tableNamePrefix) {
            throw new UnsupportedOperationException(
                    "DeclaringDialect covers the version guard only.");
        }

        @Override
        public void recordChangeLogApplied(
                @NotNull Connection connection,
                @NotNull String tableNamePrefix,
                @NotNull String id,
                @NotNull String checksum,
                boolean baseline) {
            throw new UnsupportedOperationException(
                    "DeclaringDialect covers the version guard only.");
        }

        @Override
        public @NotNull List<@NotNull String> changeLogDdl(@NotNull ChangeLogOperation operation) {
            throw new UnsupportedOperationException(
                    "DeclaringDialect covers the version guard only.");
        }
    }

    /** A {@link Connection} test double reporting a configurable {@code getDatabaseMajorVersion()} via
     * {@link Connection#getMetaData()} (precedent: {@code org.kekrop.database.core.schema.FakeConnection}). */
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
                                    case "toString" -> "VersionGuardFakeConnection";
                                    default -> defaultValueFor(method.getReturnType());
                                });
    }

    /** A {@link Connection} test double whose {@link Connection#getMetaData()} raises {@code failure} —
     * the driver-failure branch of {@code verifyServerMajorVersion}, distinct from a genuine mismatch. */
    private static @NotNull Connection connectionFailingMetadataRead(
            @NotNull java.sql.SQLException failure) {
        return (Connection)
                Proxy.newProxyInstance(
                        Connection.class.getClassLoader(),
                        new Class<?>[] {Connection.class},
                        (proxy, method, args) ->
                                switch (method.getName()) {
                                    case "getMetaData" -> throw failure;
                                    case "isClosed" -> false;
                                    case "equals" -> proxy == args[0];
                                    case "hashCode" -> System.identityHashCode(proxy);
                                    case "toString" -> "VersionGuardMetadataFailureFakeConnection";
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
                                    case "toString" -> "VersionGuardFakeMetaData";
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
        };
    }

    private static @NotNull KekropDatabaseConfig configNamed(@NotNull String name) {
        return new KekropDatabaseConfig(
                "jdbc:x", null, null, null, name, "kekrop_", 10, true, SchemaChangesMode.AUTO);
    }
}
