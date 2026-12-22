package org.kekrop.database.core.changelog;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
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
 * A hand-written {@link Dialect} for {@link ChangeLogRunnerTest}:
 * simulates the change-log history table entirely in memory, plus a configurable {@link #introspect}
 * result for the baseline-detection check. Every DML/schema-reconciliation method this suite never
 * exercises throws (precedent: {@code org.kekrop.database.core.schema.RecordingDialect}'s own "narrow,
 * purpose-built fake" stance).
 */
final class FakeChangeLogDialect implements Dialect {

    private final @NotNull List<@NotNull AppliedChangeLogEntry> applied;
    private @NotNull List<@NotNull ActualTable> actualTables = List.of();
    private int lockCalls;
    private int unlockCalls;
    private int ensureTableCalls;
    private @Nullable SQLException lockFailure;
    private @Nullable SQLException unlockFailure;
    private final @NotNull Set<@NotNull String> recordFailureIds = new HashSet<>();

    FakeChangeLogDialect() {
        this(List.of());
    }

    FakeChangeLogDialect(@NotNull List<@NotNull AppliedChangeLogEntry> initiallyApplied) {
        this.applied = new ArrayList<>(initiallyApplied);
    }

    /** Configures what {@link #introspect} reports — the baseline-detection check's own "does at least
     * one framework table already exist" read. */
    void seedActualTables(@NotNull List<@NotNull ActualTable> actualTables) {
        this.actualTables = actualTables;
    }

    void failNextLockWith(@NotNull SQLException failure) {
        this.lockFailure = failure;
    }

    /** Makes {@link #recordChangeLogApplied} throw for this exact id instead of recording it — simulates
     * the history-row INSERT itself failing (e.g. a constraint violation) after the entry's own DDL has
     * already run, to prove the two are rolled back together (atomicity). */
    void failRecordFor(@NotNull String id) {
        recordFailureIds.add(id);
    }

    int lockCalls() {
        return lockCalls;
    }

    int unlockCalls() {
        return unlockCalls;
    }

    int ensureTableCalls() {
        return ensureTableCalls;
    }

    @NotNull
    List<@NotNull AppliedChangeLogEntry> appliedSnapshot() {
        return new ArrayList<>(applied);
    }

    /** A minimal, valid {@link ActualTable} — enough to make {@link #introspect} report "at least one
     * framework table already exists" for the baseline-detection check, nothing about its own shape
     * matters to this suite. */
    static @NotNull ActualTable arbitraryActualTable(@NotNull String physicalName) {
        TableMeta meta =
                new TableMeta(
                        physicalName, org.kekrop.database.SchemaMode.MANAGED, List.of(), List.of());
        return new ActualTable(
                physicalName,
                meta,
                org.kekrop.database.core.schema.IdColumnState.OK,
                List.of(),
                List.of(),
                List.of());
    }

    @Override
    public @NotNull String name() {
        return "fake-changelog-dialect";
    }

    @Override
    public int supportedServerMajorVersion() {
        throw new UnsupportedOperationException(
                "FakeChangeLogDialect covers the change-log runtime only.");
    }

    @Override
    public @NotNull DmlStatement insertSql(
            @NotNull String physicalTableName, @NotNull TableMeta table) {
        throw new UnsupportedOperationException(
                "FakeChangeLogDialect covers the change-log runtime only.");
    }

    @Override
    public @NotNull DmlStatement updateSql(
            @NotNull String physicalTableName,
            @NotNull TableMeta table,
            @Nullable WherePredicate versionPredicate) {
        throw new UnsupportedOperationException(
                "FakeChangeLogDialect covers the change-log runtime only.");
    }

    @Override
    public @NotNull DmlStatement selectByIdSql(
            @NotNull String physicalTableName, @NotNull TableMeta table) {
        throw new UnsupportedOperationException(
                "FakeChangeLogDialect covers the change-log runtime only.");
    }

    @Override
    public @NotNull DmlStatement countSql(
            @NotNull String physicalTableName,
            @NotNull TableMeta table,
            @Nullable WherePredicate where) {
        throw new UnsupportedOperationException(
                "FakeChangeLogDialect covers the change-log runtime only.");
    }

    @Override
    public @NotNull DmlStatement deleteSql(
            @NotNull String physicalTableName, @NotNull TableMeta table) {
        throw new UnsupportedOperationException(
                "FakeChangeLogDialect covers the change-log runtime only.");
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
        return actualTables;
    }

    @Override
    public @NotNull List<@NotNull String> ddl(@NotNull SchemaOperation operation) {
        throw new UnsupportedOperationException(
                "FakeChangeLogDialect covers the change-log runtime only.");
    }

    @Override
    public @NotNull List<@NotNull String> externalIdBackfillDdl(
            @NotNull String physicalTableName, @NotNull AttributeMeta column) {
        throw new UnsupportedOperationException(
                "FakeChangeLogDialect covers the change-log runtime only.");
    }

    @Override
    public @NotNull List<@NotNull String> timestampBackfillDdl(
            @NotNull String physicalTableName, @NotNull AttributeMeta column) {
        throw new UnsupportedOperationException(
                "FakeChangeLogDialect covers the change-log runtime only.");
    }

    @Override
    public @NotNull DmlStatement pagedSelectSql(
            @NotNull String physicalTableName,
            @NotNull TableMeta table,
            @NotNull List<@NotNull SortKey> sortKeys,
            boolean paged,
            @Nullable WherePredicate where) {
        throw new UnsupportedOperationException(
                "FakeChangeLogDialect covers the change-log runtime only.");
    }

    @Override
    public @NotNull DmlStatement pagedSelectWithTotalSql(
            @NotNull String physicalTableName,
            @NotNull TableMeta table,
            @NotNull List<@NotNull SortKey> sortKeys,
            @Nullable WherePredicate where) {
        throw new UnsupportedOperationException(
                "FakeChangeLogDialect covers the change-log runtime only.");
    }

    @Override
    public void lockChangeLog(
            @NotNull Connection connection,
            @NotNull String databaseName,
            @NotNull String tableNamePrefix)
            throws SQLException {
        lockCalls++;
        if (lockFailure != null) {
            SQLException failure = lockFailure;
            lockFailure = null;
            throw failure;
        }
    }

    @Override
    public void unlockChangeLog(
            @NotNull Connection connection,
            @NotNull String databaseName,
            @NotNull String tableNamePrefix)
            throws SQLException {
        unlockCalls++;
        if (unlockFailure != null) {
            SQLException failure = unlockFailure;
            unlockFailure = null;
            throw failure;
        }
    }

    /** Makes the next {@link #unlockChangeLog} call throw {@code failure} (still counted in {@link #unlockCalls()}). */
    void failNextUnlockWith(@NotNull SQLException failure) {
        this.unlockFailure = failure;
    }

    @Override
    public void ensureChangeLogHistoryTable(
            @NotNull Connection connection, @NotNull String tableNamePrefix) {
        ensureTableCalls++;
    }

    @Override
    public @NotNull List<@NotNull AppliedChangeLogEntry> appliedChangeLogEntries(
            @NotNull Connection connection, @NotNull String tableNamePrefix) {
        return appliedSnapshot();
    }

    @Override
    public void recordChangeLogApplied(
            @NotNull Connection connection,
            @NotNull String tableNamePrefix,
            @NotNull String id,
            @NotNull String checksum,
            boolean baseline)
            throws SQLException {
        if (recordFailureIds.contains(id)) {
            throw new SQLException("simulated history-row insert failure for: " + id);
        }
        applied.add(new AppliedChangeLogEntry(id, checksum, Instant.EPOCH, baseline));
    }

    @Override
    public @NotNull List<@NotNull String> changeLogDdl(@NotNull ChangeLogOperation operation) {
        // ChangeLogRunnerTest constructs only ChangeLogEntry.RawStatement (see this class's own
        // class
        // Javadoc and ChangeLogEntry's own "Sealed hierarchy" paragraph) - a Declarative entry, the
        // only
        // caller of this method, is never exercised through this fake.
        throw new UnsupportedOperationException(
                "FakeChangeLogDialect covers the change-log runtime only.");
    }
}
