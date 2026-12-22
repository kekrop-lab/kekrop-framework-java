package org.kekrop.database.core.dialect;

import java.sql.Connection;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.database.core.changelog.AppliedChangeLogEntry;
import org.kekrop.database.core.changelog.ChangeLogOperation;
import org.kekrop.database.core.metadata.AttributeMeta;
import org.kekrop.database.core.metadata.TableMeta;
import org.kekrop.database.core.schema.ActualTable;
import org.kekrop.database.core.schema.SchemaOperation;

/**
 * The real {@link java.util.ServiceLoader} test double for {@link DialectResolverTest} — and, since
 * it is also the sole auto-selected dialect throughout {@code KekropDatabaseTest},
 * effectively every test that opens a {@code KekropDatabase} without configuring a dialect name.
 * Registered via {@code src/test/resources/META-INF/services/org.kekrop.database.core.dialect.Dialect}
 * so {@link DialectResolver#resolve(String)}'s public, {@link java.util.ServiceLoader}-backed path has
 * at least one real discovery to exercise, per the contract. Public with a public no-arg
 * constructor, as the {@link Dialect} implementation contract requires.
 *
 * <p>The DML methods below exist only to satisfy the interface: {@link DialectResolverTest}
 * exercises name-based selection only, never DML generation — a hand-written {@code TestDialect} in the
 * {@code crud} test package covers that (precedent: {@code EntityRegistry}'s package-private {@code
 * reset} test seam — narrow, purpose-built fakes over one shared do-everything fake).
 *
 * <p><b>The schema methods below are quiet no-ops, unlike the DML methods above.</b> {@code
 * KekropDatabase.open(...)} now unconditionally runs schema reconciliation, so —
 * unlike the DML methods, which only run when a test deliberately exercises CRUD through this dialect
 * — {@link #introspect}/{@link #ddl} run on <em>every</em> {@code open(...)} in {@code
 * KekropDatabaseTest}, including tests that have nothing to do with schema reconciliation. Throwing
 * here (the DML methods' "prove it's a stub" precedent) would break every one of them; an empty-list
 * no-op instead reports "the actual schema already matches whatever is desired", which is a legitimate
 * dialect answer, not a shortcut.
 */
public final class FakeServiceLoaderDialect implements Dialect {

    /**
     * The selection key this fake registers under. A name distinctive enough that a future real
     * dialect (e.g. {@code "postgres"}) can never collide with it.
     */
    public static final String NAME = "fake-serviceloader-dialect";

    @Override
    public @NotNull String name() {
        return NAME;
    }

    /**
     * A fixed, made-up major version: this fake has no real server,
     * but the guard is now unconditional — {@link Dialect#supportedServerMajorVersion} is abstract with
     * no opt-out at any layer. Deliberately distinct from {@code PostgresDialect}'s real {@code 18}, so a
     * mismatch between this value and what a connection fake reports would be obvious rather than an
     * accidental match. Every {@link java.sql.Connection} fake on this module's test classpath that this
     * dialect's own real {@code KekropDatabase.open(...)} path reaches (its {@code noOpConnection} test
     * doubles) reports this exact value from {@code getMetaData.getDatabaseMajorVersion}.
     */
    public static final int FAKE_MAJOR_VERSION = 1;

    @Override
    public int supportedServerMajorVersion() {
        return FAKE_MAJOR_VERSION;
    }

    @Override
    public @NotNull DmlStatement insertSql(
            @NotNull String physicalTableName, @NotNull TableMeta table) {
        throw new UnsupportedOperationException(
                "FakeServiceLoaderDialect covers name-based selection only.");
    }

    @Override
    public @NotNull DmlStatement updateSql(
            @NotNull String physicalTableName,
            @NotNull TableMeta table,
            @Nullable WherePredicate versionPredicate) {
        throw new UnsupportedOperationException(
                "FakeServiceLoaderDialect covers name-based selection only.");
    }

    @Override
    public @NotNull DmlStatement selectByIdSql(
            @NotNull String physicalTableName, @NotNull TableMeta table) {
        throw new UnsupportedOperationException(
                "FakeServiceLoaderDialect covers name-based selection only.");
    }

    @Override
    public @NotNull DmlStatement countSql(
            @NotNull String physicalTableName,
            @NotNull TableMeta table,
            @Nullable WherePredicate where) {
        throw new UnsupportedOperationException(
                "FakeServiceLoaderDialect covers name-based selection only.");
    }

    @Override
    public @NotNull DmlStatement deleteSql(
            @NotNull String physicalTableName, @NotNull TableMeta table) {
        throw new UnsupportedOperationException(
                "FakeServiceLoaderDialect covers name-based selection only.");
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
        // See the class Javadoc: a quiet "nothing under this prefix" answer, not a thrown stub —
        // this
        // runs unconditionally on every open(), unlike the DML methods above.
        return List.of();
    }

    @Override
    public @NotNull List<@NotNull String> ddl(@NotNull SchemaOperation operation) {
        // See the class Javadoc: never actually reached in KekropDatabaseTest, since introspect()
        // reporting an empty actual schema means every registered table is planned as a CreateTable
        // —
        // but this still needs a real (harmless) answer rather than a throw, in case a future test
        // registers an entity whose model genuinely diverges from this empty actual schema.
        return List.of();
    }

    @Override
    public @NotNull List<@NotNull String> externalIdBackfillDdl(
            @NotNull String physicalTableName, @NotNull AttributeMeta column) {
        // Same "quiet no-op, not a throw" rationale as ddl above: this fake's own
        // introspect() always reports an empty actual schema, so no entity ever reaches the
        // BackfillGeneratedExternalId path in practice — but a harmless empty answer is still the
        // safer
        // choice than a throw, for the same "a future test might diverge" reason.
        return List.of();
    }

    @Override
    public @NotNull List<@NotNull String> timestampBackfillDdl(
            @NotNull String physicalTableName, @NotNull AttributeMeta column) {
        // Same "quiet no-op, not a throw" rationale as externalIdBackfillDdl above: this
        // fake's own introspect() always reports an empty actual schema, so no entity ever reaches
        // the
        // BackfillGeneratedTimestamp path in practice either.
        return List.of();
    }

    @Override
    public @NotNull DmlStatement pagedSelectSql(
            @NotNull String physicalTableName,
            @NotNull TableMeta table,
            @NotNull List<@NotNull SortKey> sortKeys,
            boolean paged,
            @Nullable WherePredicate where) {
        // Same precedent as the other DML methods above: only ever run when a test
        // deliberately exercises the read chain through this dialect, which DialectResolverTest
        // never
        // does.
        throw new UnsupportedOperationException(
                "FakeServiceLoaderDialect covers name-based selection only.");
    }

    @Override
    public @NotNull DmlStatement pagedSelectWithTotalSql(
            @NotNull String physicalTableName,
            @NotNull TableMeta table,
            @NotNull List<@NotNull SortKey> sortKeys,
            @Nullable WherePredicate where) {
        // Same precedent as pagedSelectSql above.
        throw new UnsupportedOperationException(
                "FakeServiceLoaderDialect covers name-based selection only.");
    }

    // Change-log runtime methods: quiet no-ops, same "runs
    // unconditionally on every open()" rationale as introspect()/ddl() above. ChangeLogRunner IS
    // wired
    // into KekropDatabase.reconcileSchema — but it only ever runs when
    // ChangeLogRegistry.discoverAndResolve(config.name()) finds a registered ChangeLog, which
    // nothing in
    // KekropDatabaseTest's own suite registers, so none of these are actually reached there today.
    // A
    // harmless no-op is still the safer choice over a throw, in case a future test registers one.

    @Override
    public void lockChangeLog(
            @NotNull Connection connection,
            @NotNull String databaseName,
            @NotNull String tableNamePrefix) {
        // No-op: see the block comment above.
    }

    @Override
    public void unlockChangeLog(
            @NotNull Connection connection,
            @NotNull String databaseName,
            @NotNull String tableNamePrefix) {
        // No-op: see the block comment above.
    }

    @Override
    public void ensureChangeLogHistoryTable(
            @NotNull Connection connection, @NotNull String tableNamePrefix) {
        // No-op: see the block comment above.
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
        // No-op: see the block comment above.
    }

    @Override
    public @NotNull List<@NotNull String> changeLogDdl(@NotNull ChangeLogOperation operation) {
        // Same "quiet no-op, not a throw" rationale as ddl/externalIdBackfillDdl above:
        // nothing in KekropDatabaseTest's own suite registers a ChangeLog carrying a Declarative
        // entry.
        return List.of();
    }
}
