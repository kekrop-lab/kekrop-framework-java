package org.kekrop.database.core.schema;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.database.core.changelog.AppliedChangeLogEntry;
import org.kekrop.database.core.changelog.ChangeLogOperation;
import org.kekrop.database.core.dialect.Dialect;
import org.kekrop.database.core.dialect.DmlStatement;
import org.kekrop.database.core.dialect.SortKey;
import org.kekrop.database.core.dialect.WherePredicate;
import org.kekrop.database.core.metadata.AttributeMeta;
import org.kekrop.database.core.metadata.TableMeta;

/**
 * A deliberately misbehaving {@link Dialect} for {@link SchemaReconcilerAdversarialTest}:
 * violates its own {@code @NotNull} return-type contract on {@link #introspect} or {@link #ddl} at
 * runtime (the annotation is a compile-time/IDE-inspection contract only, per {@code AGENTS.md} §1 —
 * nothing stops a misbehaving implementation from returning {@code null} anyway), to probe {@link
 * SchemaReconciler}'s own trust-boundary {@code Objects.requireNonNull} guards against exactly the
 * failure a real, buggy third-party dialect could produce.
 */
final class HostileDialect implements Dialect {

    enum Misbehavior {
        NULL_INTROSPECT,
        NULL_DDL
    }

    private final @NotNull Misbehavior misbehavior;

    HostileDialect(@NotNull Misbehavior misbehavior) {
        this.misbehavior = misbehavior;
    }

    @Override
    public @NotNull String name() {
        return "hostile-test-dialect";
    }

    @Override
    public int supportedServerMajorVersion() {
        // Exercised only through SchemaReconciler.reconcile(...) directly (class Javadoc), never
        // through
        // KekropDatabase.open()'s version guard, so this is never actually called.
        throw new UnsupportedOperationException(
                "HostileDialect covers schema reconciliation only.");
    }

    @Override
    public @NotNull DmlStatement insertSql(
            @NotNull String physicalTableName, @NotNull TableMeta table) {
        throw new UnsupportedOperationException(
                "HostileDialect covers schema reconciliation only.");
    }

    @Override
    public @NotNull DmlStatement updateSql(
            @NotNull String physicalTableName,
            @NotNull TableMeta table,
            @Nullable WherePredicate versionPredicate) {
        throw new UnsupportedOperationException(
                "HostileDialect covers schema reconciliation only.");
    }

    @Override
    public @NotNull DmlStatement selectByIdSql(
            @NotNull String physicalTableName, @NotNull TableMeta table) {
        throw new UnsupportedOperationException(
                "HostileDialect covers schema reconciliation only.");
    }

    @Override
    public @NotNull DmlStatement countSql(
            @NotNull String physicalTableName,
            @NotNull TableMeta table,
            @Nullable WherePredicate where) {
        throw new UnsupportedOperationException(
                "HostileDialect covers schema reconciliation only.");
    }

    @Override
    public @NotNull DmlStatement deleteSql(
            @NotNull String physicalTableName, @NotNull TableMeta table) {
        throw new UnsupportedOperationException(
                "HostileDialect covers schema reconciliation only.");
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
    @SuppressWarnings(
            "DataFlowIssue") // intentional contract violation: probing the caller's own guard
    public @NotNull List<@NotNull ActualTable> introspect(
            @NotNull Connection connection, @NotNull String tableNamePrefix) throws SQLException {
        if (misbehavior == Misbehavior.NULL_INTROSPECT) {
            return null;
        }
        return List.of();
    }

    @Override
    @SuppressWarnings(
            "DataFlowIssue") // intentional contract violation: probing the caller's own guard
    public @NotNull List<@NotNull String> ddl(@NotNull SchemaOperation operation) {
        if (misbehavior == Misbehavior.NULL_DDL) {
            return null;
        }
        return List.of("-- " + operation.getClass().getSimpleName());
    }

    @Override
    public @NotNull DmlStatement pagedSelectSql(
            @NotNull String physicalTableName,
            @NotNull TableMeta table,
            @NotNull List<@NotNull SortKey> sortKeys,
            boolean paged,
            @Nullable WherePredicate where) {
        throw new UnsupportedOperationException(
                "HostileDialect covers schema reconciliation only.");
    }

    @Override
    public @NotNull DmlStatement pagedSelectWithTotalSql(
            @NotNull String physicalTableName,
            @NotNull TableMeta table,
            @NotNull List<@NotNull SortKey> sortKeys,
            @Nullable WherePredicate where) {
        throw new UnsupportedOperationException(
                "HostileDialect covers schema reconciliation only.");
    }

    @Override
    public @NotNull List<@NotNull String> externalIdBackfillDdl(
            @NotNull String physicalTableName, @NotNull AttributeMeta column) {
        // This class's own ddl() above handles every SchemaOperation kind generically (never a
        // switch),
        // so nothing in this suite ever calls into this separate method — matching this
        // class's own DML-methods precedent for a method not exercised through its actual test
        // usage.
        throw new UnsupportedOperationException(
                "HostileDialect covers schema reconciliation only.");
    }

    @Override
    public @NotNull List<@NotNull String> timestampBackfillDdl(
            @NotNull String physicalTableName, @NotNull AttributeMeta column) {
        // Same precedent as externalIdBackfillDdl above: this class's own ddl handles
        // every SchemaOperation kind generically, so nothing in this suite ever calls into this
        // method.
        throw new UnsupportedOperationException(
                "HostileDialect covers schema reconciliation only.");
    }

    @Override
    public void lockChangeLog(
            @NotNull Connection connection,
            @NotNull String databaseName,
            @NotNull String tableNamePrefix) {
        throw new UnsupportedOperationException(
                "HostileDialect covers schema reconciliation only.");
    }

    @Override
    public void unlockChangeLog(
            @NotNull Connection connection,
            @NotNull String databaseName,
            @NotNull String tableNamePrefix) {
        throw new UnsupportedOperationException(
                "HostileDialect covers schema reconciliation only.");
    }

    @Override
    public void ensureChangeLogHistoryTable(
            @NotNull Connection connection, @NotNull String tableNamePrefix) {
        throw new UnsupportedOperationException(
                "HostileDialect covers schema reconciliation only.");
    }

    @Override
    public @NotNull List<@NotNull AppliedChangeLogEntry> appliedChangeLogEntries(
            @NotNull Connection connection, @NotNull String tableNamePrefix) {
        throw new UnsupportedOperationException(
                "HostileDialect covers schema reconciliation only.");
    }

    @Override
    public void recordChangeLogApplied(
            @NotNull Connection connection,
            @NotNull String tableNamePrefix,
            @NotNull String id,
            @NotNull String checksum,
            boolean baseline) {
        throw new UnsupportedOperationException(
                "HostileDialect covers schema reconciliation only.");
    }

    @Override
    public @NotNull List<@NotNull String> changeLogDdl(@NotNull ChangeLogOperation operation) {
        throw new UnsupportedOperationException(
                "HostileDialect covers schema reconciliation only.");
    }
}
