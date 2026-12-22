package org.kekrop.database.core.schema;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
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
 * A hand-written {@link Dialect} for {@link SchemaReconcilerTest}: {@link #introspect}
 * hands back a canned {@link ActualTable} list fed in at construction (the "fake recording dialect fed
 * with canned {@code ActualTable} sets"); {@link #ddl} records every {@link
 * SchemaOperation} it is asked to render, in call order — the recorded {@link #recordedOperations}
 * list IS the plan {@link SchemaReconciler} computed, so tests assert directly against it rather than
 * against rendered SQL text (deliberately not a real dialect implementation — that is {@code
 * kekrop-database-postgres}'s job).
 *
 * <p>Not implementing the DML methods: this suite never builds a {@code CrudExecutor}, so they
 * throw, matching the {@code TestDialect}/{@code FakeServiceLoaderDialect} precedent of narrow,
 * purpose-built fakes.
 */
final class RecordingDialect implements Dialect {

    private final @NotNull List<@NotNull ActualTable> actualTables;
    private final @NotNull List<@NotNull SchemaOperation> recordedOperations = new ArrayList<>();
    private final @NotNull Function<SchemaOperation, List<String>> ddlRenderer;
    private @Nullable SQLException introspectFailure;

    RecordingDialect(@NotNull List<@NotNull ActualTable> actualTables) {
        this(actualTables, operation -> List.of("-- " + operation.getClass().getSimpleName()));
    }

    RecordingDialect(
            @NotNull List<@NotNull ActualTable> actualTables,
            @NotNull Function<SchemaOperation, List<String>> ddlRenderer) {
        this.actualTables = actualTables;
        this.ddlRenderer = ddlRenderer;
    }

    /** Makes {@link #introspect} throw {@code failure} instead of returning {@link #actualTables}. */
    void failIntrospectionWith(@NotNull SQLException failure) {
        this.introspectFailure = failure;
    }

    @Override
    public @NotNull String name() {
        return "recording-test-dialect";
    }

    @Override
    public int supportedServerMajorVersion() {
        // Exercised only through SchemaReconciler.reconcile(...) directly (class Javadoc), never
        // through
        // KekropDatabase.open()'s version guard, so this is never actually called.
        throw new UnsupportedOperationException(
                "RecordingDialect covers schema reconciliation only.");
    }

    @Override
    public @NotNull DmlStatement insertSql(
            @NotNull String physicalTableName, @NotNull TableMeta table) {
        throw new UnsupportedOperationException(
                "RecordingDialect covers schema reconciliation only.");
    }

    @Override
    public @NotNull DmlStatement updateSql(
            @NotNull String physicalTableName,
            @NotNull TableMeta table,
            @Nullable WherePredicate versionPredicate) {
        throw new UnsupportedOperationException(
                "RecordingDialect covers schema reconciliation only.");
    }

    @Override
    public @NotNull DmlStatement selectByIdSql(
            @NotNull String physicalTableName, @NotNull TableMeta table) {
        throw new UnsupportedOperationException(
                "RecordingDialect covers schema reconciliation only.");
    }

    @Override
    public @NotNull DmlStatement countSql(
            @NotNull String physicalTableName,
            @NotNull TableMeta table,
            @Nullable WherePredicate where) {
        throw new UnsupportedOperationException(
                "RecordingDialect covers schema reconciliation only.");
    }

    @Override
    public @NotNull DmlStatement deleteSql(
            @NotNull String physicalTableName, @NotNull TableMeta table) {
        throw new UnsupportedOperationException(
                "RecordingDialect covers schema reconciliation only.");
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
            @NotNull Connection connection, @NotNull String tableNamePrefix) throws SQLException {
        if (introspectFailure != null) {
            throw introspectFailure;
        }
        return actualTables;
    }

    @Override
    public @NotNull List<@NotNull String> ddl(@NotNull SchemaOperation operation) {
        recordedOperations.add(operation);
        return ddlRenderer.apply(operation);
    }

    @Override
    public @NotNull List<@NotNull String> externalIdBackfillDdl(
            @NotNull String physicalTableName, @NotNull AttributeMeta column) {
        // This class's own ddl() above already records every SchemaOperation kind generically
        // (never a
        // switch), so nothing in this suite ever calls into this separate method —
        // matching this class's own "Not implementing the DML methods" precedent.
        throw new UnsupportedOperationException(
                "RecordingDialect covers schema reconciliation only.");
    }

    @Override
    public @NotNull List<@NotNull String> timestampBackfillDdl(
            @NotNull String physicalTableName, @NotNull AttributeMeta column) {
        // Same precedent as externalIdBackfillDdl above: this class's own ddl already
        // records every SchemaOperation kind generically, so nothing in this suite ever calls into
        // this
        // separate method.
        throw new UnsupportedOperationException(
                "RecordingDialect covers schema reconciliation only.");
    }

    @Override
    public @NotNull DmlStatement pagedSelectSql(
            @NotNull String physicalTableName,
            @NotNull TableMeta table,
            @NotNull List<@NotNull SortKey> sortKeys,
            boolean paged,
            @Nullable WherePredicate where) {
        throw new UnsupportedOperationException(
                "RecordingDialect covers schema reconciliation only.");
    }

    @Override
    public @NotNull DmlStatement pagedSelectWithTotalSql(
            @NotNull String physicalTableName,
            @NotNull TableMeta table,
            @NotNull List<@NotNull SortKey> sortKeys,
            @Nullable WherePredicate where) {
        throw new UnsupportedOperationException(
                "RecordingDialect covers schema reconciliation only.");
    }

    @Override
    public void lockChangeLog(
            @NotNull Connection connection,
            @NotNull String databaseName,
            @NotNull String tableNamePrefix) {
        throw new UnsupportedOperationException(
                "RecordingDialect covers schema reconciliation only.");
    }

    @Override
    public void unlockChangeLog(
            @NotNull Connection connection,
            @NotNull String databaseName,
            @NotNull String tableNamePrefix) {
        throw new UnsupportedOperationException(
                "RecordingDialect covers schema reconciliation only.");
    }

    @Override
    public void ensureChangeLogHistoryTable(
            @NotNull Connection connection, @NotNull String tableNamePrefix) {
        throw new UnsupportedOperationException(
                "RecordingDialect covers schema reconciliation only.");
    }

    @Override
    public @NotNull List<@NotNull AppliedChangeLogEntry> appliedChangeLogEntries(
            @NotNull Connection connection, @NotNull String tableNamePrefix) {
        throw new UnsupportedOperationException(
                "RecordingDialect covers schema reconciliation only.");
    }

    @Override
    public void recordChangeLogApplied(
            @NotNull Connection connection,
            @NotNull String tableNamePrefix,
            @NotNull String id,
            @NotNull String checksum,
            boolean baseline) {
        throw new UnsupportedOperationException(
                "RecordingDialect covers schema reconciliation only.");
    }

    @Override
    public @NotNull List<@NotNull String> changeLogDdl(@NotNull ChangeLogOperation operation) {
        // This class's own ddl above covers SchemaOperation reconciliation only (is a
        // separate, declarative-change-log concern) - matching this class's own "Not implementing
        // the DML
        // methods" precedent for a method not exercised through its actual test usage.
        throw new UnsupportedOperationException(
                "RecordingDialect covers schema reconciliation only.");
    }

    /** Every {@link SchemaOperation} passed to {@link #ddl}, in call order — the computed plan. */
    @NotNull
    List<@NotNull SchemaOperation> recordedOperations() {
        return recordedOperations;
    }
}
