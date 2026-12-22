package org.kekrop.database.core.changelog;

import java.sql.Connection;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.database.core.dialect.Dialect;
import org.kekrop.database.core.dialect.DmlStatement;
import org.kekrop.database.core.dialect.SortKey;
import org.kekrop.database.core.dialect.WherePredicate;
import org.kekrop.database.core.metadata.AttributeMeta;
import org.kekrop.database.core.metadata.TableMeta;
import org.kekrop.database.core.schema.ActualTable;
import org.kekrop.database.core.schema.SchemaOperation;

/**
 * A narrow, purpose-built {@link Dialect} for {@link ChangeLogEntryDeclarativeTest}:
 * {@link #changeLogDdl} returns a canned, configurable statement list and records every {@link
 * ChangeLogOperation} it is asked to render; every other method throws, since this suite exercises {@link
 * ChangeLogEntry.Declarative#apply}'s own rendering/execution shape only, never real SQL correctness
 * (that is {@code PostgresDialectTest}'s job) — the same "narrow, purpose-built fake" precedent as {@code
 * FakeChangeLogDialect}/{@code RecordingDialect}.
 */
final class StubChangeLogDdlDialect implements Dialect {

    private final @NotNull List<@NotNull String> statements;
    private @Nullable ChangeLogOperation lastOperation;

    StubChangeLogDdlDialect(@NotNull List<@NotNull String> statements) {
        this.statements = statements;
    }

    @Override
    public @NotNull List<@NotNull String> changeLogDdl(@NotNull ChangeLogOperation operation) {
        this.lastOperation = operation;
        return statements;
    }

    @Nullable
    ChangeLogOperation lastOperation() {
        return lastOperation;
    }

    @Override
    public @NotNull String name() {
        throw new UnsupportedOperationException(
                "StubChangeLogDdlDialect covers changeLogDdl() only.");
    }

    @Override
    public int supportedServerMajorVersion() {
        throw new UnsupportedOperationException(
                "StubChangeLogDdlDialect covers changeLogDdl() only.");
    }

    @Override
    public @NotNull DmlStatement insertSql(
            @NotNull String physicalTableName, @NotNull TableMeta table) {
        throw new UnsupportedOperationException(
                "StubChangeLogDdlDialect covers changeLogDdl() only.");
    }

    @Override
    public @NotNull DmlStatement updateSql(
            @NotNull String physicalTableName,
            @NotNull TableMeta table,
            @Nullable WherePredicate versionPredicate) {
        throw new UnsupportedOperationException(
                "StubChangeLogDdlDialect covers changeLogDdl() only.");
    }

    @Override
    public @NotNull DmlStatement selectByIdSql(
            @NotNull String physicalTableName, @NotNull TableMeta table) {
        throw new UnsupportedOperationException(
                "StubChangeLogDdlDialect covers changeLogDdl() only.");
    }

    @Override
    public @NotNull DmlStatement countSql(
            @NotNull String physicalTableName,
            @NotNull TableMeta table,
            @Nullable WherePredicate where) {
        throw new UnsupportedOperationException(
                "StubChangeLogDdlDialect covers changeLogDdl() only.");
    }

    @Override
    public @NotNull DmlStatement deleteSql(
            @NotNull String physicalTableName, @NotNull TableMeta table) {
        throw new UnsupportedOperationException(
                "StubChangeLogDdlDialect covers changeLogDdl() only.");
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
        throw new UnsupportedOperationException(
                "StubChangeLogDdlDialect covers changeLogDdl() only.");
    }

    @Override
    public @NotNull List<@NotNull String> ddl(@NotNull SchemaOperation operation) {
        throw new UnsupportedOperationException(
                "StubChangeLogDdlDialect covers changeLogDdl() only.");
    }

    @Override
    public @NotNull List<@NotNull String> externalIdBackfillDdl(
            @NotNull String physicalTableName, @NotNull AttributeMeta column) {
        throw new UnsupportedOperationException(
                "StubChangeLogDdlDialect covers changeLogDdl() only.");
    }

    @Override
    public @NotNull List<@NotNull String> timestampBackfillDdl(
            @NotNull String physicalTableName, @NotNull AttributeMeta column) {
        throw new UnsupportedOperationException(
                "StubChangeLogDdlDialect covers changeLogDdl() only.");
    }

    @Override
    public @NotNull DmlStatement pagedSelectSql(
            @NotNull String physicalTableName,
            @NotNull TableMeta table,
            @NotNull List<@NotNull SortKey> sortKeys,
            boolean paged,
            @Nullable WherePredicate where) {
        throw new UnsupportedOperationException(
                "StubChangeLogDdlDialect covers changeLogDdl() only.");
    }

    @Override
    public @NotNull DmlStatement pagedSelectWithTotalSql(
            @NotNull String physicalTableName,
            @NotNull TableMeta table,
            @NotNull List<@NotNull SortKey> sortKeys,
            @Nullable WherePredicate where) {
        throw new UnsupportedOperationException(
                "StubChangeLogDdlDialect covers changeLogDdl() only.");
    }

    @Override
    public void lockChangeLog(
            @NotNull Connection connection,
            @NotNull String databaseName,
            @NotNull String tableNamePrefix) {
        throw new UnsupportedOperationException(
                "StubChangeLogDdlDialect covers changeLogDdl() only.");
    }

    @Override
    public void unlockChangeLog(
            @NotNull Connection connection,
            @NotNull String databaseName,
            @NotNull String tableNamePrefix) {
        throw new UnsupportedOperationException(
                "StubChangeLogDdlDialect covers changeLogDdl() only.");
    }

    @Override
    public void ensureChangeLogHistoryTable(
            @NotNull Connection connection, @NotNull String tableNamePrefix) {
        throw new UnsupportedOperationException(
                "StubChangeLogDdlDialect covers changeLogDdl() only.");
    }

    @Override
    public @NotNull List<@NotNull AppliedChangeLogEntry> appliedChangeLogEntries(
            @NotNull Connection connection, @NotNull String tableNamePrefix) {
        throw new UnsupportedOperationException(
                "StubChangeLogDdlDialect covers changeLogDdl() only.");
    }

    @Override
    public void recordChangeLogApplied(
            @NotNull Connection connection,
            @NotNull String tableNamePrefix,
            @NotNull String id,
            @NotNull String checksum,
            boolean baseline) {
        throw new UnsupportedOperationException(
                "StubChangeLogDdlDialect covers changeLogDdl() only.");
    }
}
