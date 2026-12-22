package org.kekrop.database.core.schema;

import java.sql.BatchUpdateException;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.database.ColumnType;
import org.kekrop.database.GinOperatorClass;
import org.kekrop.database.IndexMethod;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.SchemaMode;
import org.kekrop.database.StrictSchemaClassifier;
import org.kekrop.database.StrictSchemaOperation;
import org.kekrop.database.core.config.KekropDatabaseConfig;
import org.kekrop.database.core.config.SchemaChangesMode;
import org.kekrop.database.core.dialect.Dialect;
import org.kekrop.database.core.metadata.AttributeMeta;
import org.kekrop.database.core.metadata.EntityRegistry;
import org.kekrop.database.core.metadata.IndexMeta;
import org.kekrop.database.core.metadata.TableMeta;
import org.kekrop.logger.KekropLogger;

/**
 * The schema reconciliation engine ({@code DATABASE-CORE-RECONCILE-1}), called from {@code
 * KekropDatabase.open(...)} on a pooled connection, after dialect resolution and before the database
 * becomes usable: introspect the actual schema, verify every matched table's id state,
 * diff desired against actual, order the resulting plan, log it, render
 * each operation via {@link Dialect#ddl}, and execute the rendered SQL as one transaction.
 *
 * <p>Ownership model: {@code DATABASE-CORE-RECONCILE-1}.
 *
 * <p>The prefix is the ownership marker: {@code DATABASE-CORE-ORPHAN-8}.
 *
 * <p>Identifier comparison: {@code DATABASE-CORE-RECONCILE-8}.
 *
 * <p>Model columns: {@code DATABASE-CORE-RECONCILE-14}.
 *
 * <p>Orphans: {@code DATABASE-CORE-ORPHAN-1}, {@code DATABASE-CORE-ORPHAN-2}; the idempotency-key table is
 * never an orphan: {@code DATABASE-CORE-ORPHAN-11}.
 *
 * <p>Indexes and foreign keys: {@code DATABASE-CORE-RECONCILE-6}.
 *
 * <p>Dependents of a dropped column: {@code DATABASE-CORE-RECONCILE-20}.
 *
 * <p>Plan ordering and execution: {@code DATABASE-CORE-RECONCILE-10}.
 *
 * <p>Id column: {@code DATABASE-CORE-RECONCILE-11}.
 *
 * <p><b>Strict reconciliation mode ({@code DATABASE-CORE-STRICT-1}).</b> {@link
 * KekropDatabaseConfig#schemaChanges()} {@code == } {@link SchemaChangesMode#STRICT} (the default) is
 * checked once the plan above is fully computed, before any DDL is rendered or executed: if the plan
 * holds at least one destructive operation — {@link SchemaOperation.DropColumn}, {@link
 * SchemaOperation.DropTable}, or an {@link SchemaOperation.AddColumn} whose column is {@code NOT NULL}
 * (a user column added with no seed value to backfill existing rows; the framework-owned seeding
 * triple's {@link SchemaOperation.AddColumn} is always emitted nullable, see {@link
 * #planSeededColumnAdd}/{@link #planGeneratedExternalIdColumnAdd}/{@link
 * #planGeneratedTimestampColumnAdd}, so it is never flagged here) — {@code open(...)} fails with a
 * {@link KekropDatabaseException} naming every offending table/column and suggesting ready-to-paste
 * change-log entry text (one suggestion per plausible intent), and NOTHING in the plan is executed, not
 * only the offending operation(s) (see {@link #enforceStrictMode}). Every other operation kind —
 * including drop + recreate of an index/foreign key (no data carried) and the framework-owned {@link
 * SchemaOperation.BackfillColumn}/{@link SchemaOperation.BackfillGeneratedExternalId}/{@link
 * SchemaOperation.BackfillGeneratedTimestamp}/{@link SchemaOperation.SetNotNull} triple members — is
 * always allowed, in both modes. {@link SchemaChangesMode#AUTO} executes the whole plan
 * unconditionally, but is never silent about it: every {@code AUTO} reconcile logs a loud per-open
 * warning (see {@link #autoModeWarning}), so a caller running in {@code AUTO} — by explicit choice or by
 * inheritance through {@link KekropDatabaseConfig}'s deprecated 8-arg constructor — is told so at every
 * {@code open(...)}. <b>The "covered by an entry" seam</b> ({@code DATABASE-CORE-STRICT-8}): {@code
 * KekropDatabase.reconcileSchema} runs {@code
 * org.kekrop.database.core.changelog.ChangeLogRunner#apply} on the SAME connection strictly BEFORE this
 * method, so no separate "coverage" parameter is accepted here.
 *
 * <p>Not instantiable — every member is static.
 */
public final class SchemaReconciler {

    private static final KekropLogger LOG = KekropLogger.getLogger(SchemaReconciler.class);

    /** The name {@code pg_collation} gives the database's own default collation. */
    private static final String DEFAULT_COLLATION = "default";

    /**
     * The logical name of the idempotency-key table owned by {@code kekrop-web-idempotency}; the table's
     * physical name is {@code tableNamePrefix + IDEMPOTENCY_TABLE_LOGICAL_NAME} ({@code
     * DATABASE-CORE-ORPHAN-11}). The reconciler knows the name without that module on the classpath.
     */
    public static final @NotNull String IDEMPOTENCY_TABLE_LOGICAL_NAME = "idempotency_key";

    private SchemaReconciler() {}

    /**
     * Reconciles the actual schema against every entity currently registered in {@link
     * EntityRegistry#all}.
     *
     * @param dialect    the resolved dialect, used for both introspection and DDL rendering
     * @param connection the connection to reconcile on — borrowed and released by the caller
     * @param config     the open database's configuration, supplying the table-name prefix and the
     *                   {@link KekropDatabaseConfig#schemaDropOrphans()} policy
     * @throws KekropDatabaseException on introspection failure, a corrupted id column, a plan holding
     *                                 a destructive operation under {@link SchemaChangesMode#STRICT}
     *                                 (nothing is executed then), or a failure of the plan's transaction
     *                                 (a failing DDL statement, or opening, committing or closing the
     *                                 transaction): the whole plan is rolled back and none of its
     *                                 statements stays ({@code DATABASE-CORE-RECONCILE-10})
     * @throws NullPointerException    if an argument is {@code null}, or if {@code Dialect.introspect}
     *                                 or {@code Dialect.ddl} returns {@code null}
     */
    public static void reconcile(
            @NotNull Dialect dialect,
            @NotNull Connection connection,
            @NotNull KekropDatabaseConfig config) {
        reconcile(dialect, connection, config, Set.of());
    }

    /**
     * Like the overload above, with {@code alwaysKnownPhysicalNames}: every physical name in this set
     * is treated exactly like a registered {@link TableMeta}'s physical name — never diffed (never
     * planned as a {@link SchemaOperation.CreateTable} either) and never mistaken for an orphan,
     * REGARDLESS of {@code config.tableNamePrefix} or {@link KekropDatabaseConfig#schemaDropOrphans()}.
     * This is the guarantee the change-log history table needs: it must be excluded from orphan-table
     * dropping whatever the prefix and {@code schema-drop-orphans} say. {@code
     * KekropDatabase.reconcileSchema} passes the history table's physical name here when a {@link
     * org.kekrop.database.core.changelog.ChangeLog} was applied on this same {@code open(...)}, and an
     * empty set otherwise.
     *
     * @param dialect                  the resolved dialect, used for both introspection and DDL rendering
     * @param connection               the connection to reconcile on — borrowed and released by the
     *                                 caller
     * @param config                   the open database's configuration
     * @param alwaysKnownPhysicalNames physical (already-prefixed) table names to protect from orphan
     *                                 dropping unconditionally, on top of {@link EntityRegistry#all}
     * @throws KekropDatabaseException on introspection failure, a corrupted id column, a plan holding
     *                                 a destructive operation under {@link SchemaChangesMode#STRICT}
     *                                 (nothing is executed then), or a failure of the plan's transaction
     *                                 (a failing DDL statement, or opening, committing or closing the
     *                                 transaction): the whole plan is rolled back and none of its
     *                                 statements stays ({@code DATABASE-CORE-RECONCILE-10})
     * @throws NullPointerException    if an argument is {@code null}, or if {@code Dialect.introspect}
     *                                 or {@code Dialect.ddl} returns {@code null}
     */
    public static void reconcile(
            @NotNull Dialect dialect,
            @NotNull Connection connection,
            @NotNull KekropDatabaseConfig config,
            @NotNull Set<@NotNull String> alwaysKnownPhysicalNames) {
        reconcile(
                dialect,
                connection,
                config,
                EntityRegistry.all(),
                Map.of(),
                alwaysKnownPhysicalNames);
    }

    /**
     * Package-private test seam: reconciles against an explicit desired-table list instead of {@link
     * EntityRegistry#all}, so the diff/plan/execute matrix is exercisable directly, without touching
     * the static registry (precedent: {@code DialectResolver}'s package-private candidate-list
     * overload). Delegates to the seed-value-aware overload below with no seed values.
     */
    static void reconcile(
            @NotNull Dialect dialect,
            @NotNull Connection connection,
            @NotNull KekropDatabaseConfig config,
            @NotNull List<@NotNull TableMeta> desiredTables) {
        reconcile(dialect, connection, config, desiredTables, Map.of(), Set.of());
    }

    /**
     * Package-private test seam widening the overload above with an explicit column-seed source:
     * where a desired {@code NOT NULL} column is absent from an already-populated (matched)
     * table AND {@code columnSeedValues} carries an entry keyed by a {@link ColumnSeedKey} identifying
     * that exact (table, column) pair, it is added via the {@link SchemaOperation.AddColumn} (nullable)
     * -&gt; {@link SchemaOperation.BackfillColumn} -&gt; {@link SchemaOperation.SetNotNull} triple
     * instead of a single {@link SchemaOperation.AddColumn} — see {@link
     * SchemaOperation.BackfillColumn} for why. A brand-new table never consults this map: {@link
     * #planNewTable} always creates the column already matching the model, seed value or not.
     *
     * <p><b>The map is keyed by {@link ColumnSeedKey} — the physical table name paired with the desired
     * column's full shape</b> ({@code DATABASE-CORE-SEED-2}), so an ordinary {@link Map#of} expresses
     * seeds for structurally identical columns of different tables. A seed whose column shape does not
     * equal the desired one misses the lookup and degrades to the plain {@link
     * SchemaOperation.AddColumn} path. No production caller populates this map: {@link
     * #reconcile(Dialect, Connection, KekropDatabaseConfig, List)} above always passes an empty map.
     */
    static void reconcile(
            @NotNull Dialect dialect,
            @NotNull Connection connection,
            @NotNull KekropDatabaseConfig config,
            @NotNull List<@NotNull TableMeta> desiredTables,
            @NotNull Map<@NotNull ColumnSeedKey, @NotNull Object> columnSeedValues) {
        reconcile(dialect, connection, config, desiredTables, columnSeedValues, Set.of());
    }

    /**
     * Widest overload — see the public {@link #reconcile(Dialect, Connection, KekropDatabaseConfig, Set)}
     * for the contract of {@code alwaysKnownPhysicalNames}.
     */
    static void reconcile(
            @NotNull Dialect dialect,
            @NotNull Connection connection,
            @NotNull KekropDatabaseConfig config,
            @NotNull List<@NotNull TableMeta> desiredTables,
            @NotNull Map<@NotNull ColumnSeedKey, @NotNull Object> columnSeedValues,
            @NotNull Set<@NotNull String> alwaysKnownPhysicalNames) {
        Objects.requireNonNull(dialect, "dialect");
        Objects.requireNonNull(connection, "connection");
        Objects.requireNonNull(config, "config");
        Objects.requireNonNull(desiredTables, "desiredTables");
        Objects.requireNonNull(columnSeedValues, "columnSeedValues");
        Objects.requireNonNull(alwaysKnownPhysicalNames, "alwaysKnownPhysicalNames");

        String prefix = config.tableNamePrefix();
        List<ActualTable> actualTables = introspect(dialect, connection, prefix);
        Map<String, ActualTable> actualByPhysicalName = indexByPhysicalName(actualTables);

        List<SchemaOperation> createOps = new ArrayList<>();
        List<SchemaOperation> columnOps = new ArrayList<>();
        List<SchemaOperation> indexAndForeignKeyOps = new ArrayList<>();
        Set<String> knownPhysicalNames = new HashSet<>();

        for (TableMeta desired : desiredTables) {
            Objects.requireNonNull(desired, "desiredTables element");
            String physicalName = prefix + desired.name();
            knownPhysicalNames.add(normalize(physicalName));

            if (desired.schemaMode() == SchemaMode.MANUAL) {
                // The user owns this table's DDL entirely: never diffed, never touched, and its
                // physical name is already recorded above so it is never mistaken for an orphan.
                continue;
            }

            ActualTable actual = actualByPhysicalName.get(normalize(physicalName));
            if (actual == null) {
                planNewTable(prefix, physicalName, desired, createOps, indexAndForeignKeyOps);
                continue;
            }

            requireHealthyIdColumn(physicalName, actual.idState());

            Set<String> droppedColumns = new HashSet<>();
            diffColumns(
                    physicalName,
                    desired,
                    actual,
                    config.schemaDropOrphans(),
                    columnSeedValues,
                    columnOps,
                    droppedColumns);
            // An actual index/foreign key touching a column that is itself being dropped (drop +
            // recreate or a plain orphan drop) is destroyed by the database as a side effect of
            // that
            // column drop. Exclude it from the diff below so it is (re)created if still desired and
            // never targeted by a doomed-to-fail DropIndex/DropForeignKey
            // (DATABASE-CORE-RECONCILE-20).
            diffIndexes(
                    physicalName,
                    desired.indexes(),
                    excludeTouchingDroppedColumns(actual.indexes(), droppedColumns),
                    indexAndForeignKeyOps);
            diffForeignKeys(
                    prefix,
                    physicalName,
                    desired.attributes(),
                    excludeTouchingDroppedForeignKeys(actual.foreignKeys(), droppedColumns),
                    indexAndForeignKeyOps);
        }

        // A caller-supplied always-known name (the change-log history table's physical name) is
        // folded
        // in here unconditionally: never looked up in actualByPhysicalName (so never diffed or
        // planned
        // as a CreateTable) and never mistaken for an orphan below, whatever the prefix or
        // schemaDropOrphans().
        for (String alwaysKnown : alwaysKnownPhysicalNames) {
            knownPhysicalNames.add(normalize(alwaysKnown));
        }
        // The idempotency-key table of kekrop-web-idempotency is no entity, so nothing registers
        // it:
        // it is a known framework table by name, whether or not that module is on the classpath
        // (DATABASE-CORE-ORPHAN-11), and with an empty prefix the plain name stands.
        knownPhysicalNames.add(normalize(prefix + IDEMPOTENCY_TABLE_LOGICAL_NAME));

        // An explicitly empty prefix leaves no ownership marker to tell a foreign table apart from
        // a
        // framework-owned one, so orphan-table dropping is disabled outright, independent of
        // schemaDropOrphans(), while orphan columns inside an already-registered (hence owned)
        // table
        // stay governed by that flag either way (see diffColumns above).
        boolean emptyPrefix = prefix.isEmpty();
        boolean dropOrphanTables = config.schemaDropOrphans() && !emptyPrefix;
        List<SchemaOperation> dropTableOps =
                planOrphanTables(actualTables, knownPhysicalNames, dropOrphanTables, emptyPrefix);

        List<SchemaOperation> plan =
                new ArrayList<>(
                        createOps.size()
                                + columnOps.size()
                                + indexAndForeignKeyOps.size()
                                + dropTableOps.size());
        plan.addAll(createOps);
        plan.addAll(columnOps);
        plan.addAll(indexAndForeignKeyOps);
        plan.addAll(dropTableOps);

        logPlan(plan);
        if (config.schemaChanges() == SchemaChangesMode.STRICT) {
            enforceStrictMode(plan, prefix);
        } else {
            // A caller running in AUTO, whether by explicit choice or by inheritance through
            // KekropDatabaseConfig's deprecated 8-arg constructor, is told so at every open(), not
            // left
            // to discover it only once destructive data loss has happened.
            LOG.warn(autoModeWarning());
        }
        // DATABASE-CORE-RECONCILE-25: the prerequisite step of a TRGM_OPS index runs ahead of every
        // other
        // operation, after the strict gate (a refused plan executes nothing, this step included),
        // so a
        // failure of it leaves every table, column and index of this reconciliation untouched.
        // SchemaOperation is a closed set of exactly fourteen records (DATABASE-CORE-OPERATION-1),
        // so the
        // step is rendered by the dialect directly instead of being a fifteenth member.
        if (declaresTrigramIndex(desiredTables)) {
            executeStatements(connection, dialect.trigramSupportDdl());
        }
        execute(dialect, connection, plan);
    }

    /**
     * Whether the model of at least one {@code MANAGED} table declares a {@code GIN} index with the
     * {@code TRGM_OPS} operator class; a {@code MANUAL} table never counts, since reconciliation creates
     * nothing for it ({@code DATABASE-CORE-RECONCILE-25}).
     *
     * @param desiredTables the model's tables
     * @return {@code true} if the trigram prerequisite statements must run
     */
    private static boolean declaresTrigramIndex(@NotNull List<@NotNull TableMeta> desiredTables) {
        for (TableMeta table : desiredTables) {
            if (table.schemaMode() != SchemaMode.MANAGED) {
                continue;
            }
            for (IndexMeta index : table.indexes()) {
                if (index.method() == IndexMethod.GIN
                        && index.operatorClass() == GinOperatorClass.TRGM_OPS) {
                    return true;
                }
            }
        }
        return false;
    }

    private static @NotNull List<@NotNull ActualTable> introspect(
            @NotNull Dialect dialect, @NotNull Connection connection, @NotNull String prefix) {
        List<ActualTable> actualTables;
        try {
            actualTables = dialect.introspect(connection, prefix);
        } catch (SQLException e) {
            throw new KekropDatabaseException(
                    "Schema introspection failed for table-name prefix '" + prefix + "'.", e);
        }
        return Objects.requireNonNull(actualTables, "Dialect.introspect(...) must not return null");
    }

    private static @NotNull Map<String, ActualTable> indexByPhysicalName(
            @NotNull List<ActualTable> actualTables) {
        Map<String, ActualTable> byName = new LinkedHashMap<>();
        for (ActualTable actual : actualTables) {
            byName.put(normalize(actual.physicalName()), actual);
        }
        return byName;
    }

    /**
     * Plans a brand-new table: {@link SchemaOperation.CreateTable} with every attribute already in
     * place (diffs never apply — the table is created already matching the model), then a
     * {@link SchemaOperation.CreateIndex}/{@link SchemaOperation.AddForeignKey} for every desired
     * index/reference (always separate operations, even here). The embedded {@link
     * TableMeta} carries no indexes of its own — index truth for a {@code
     * CreateTable} lives exclusively in the paired {@link SchemaOperation.CreateIndex} operations below.
     *
     * <p>Every {@link SchemaOperation.AddForeignKey} built here carries a <b>physical</b> {@link
     * AttributeMeta#referenceTable()}: the dialect only ever sees
     * already-prefixed physical names, as for the operation's owning table. {@link
     * #withPhysicalReferenceTable} applies {@code prefix} to the attribute's logical {@link
     * AttributeMeta#referenceTable()}.
     */
    private static void planNewTable(
            @NotNull String prefix,
            @NotNull String physicalName,
            @NotNull TableMeta desired,
            @NotNull List<SchemaOperation> createOps,
            @NotNull List<SchemaOperation> indexAndForeignKeyOps) {
        TableMeta physicalMeta =
                new TableMeta(physicalName, desired.schemaMode(), desired.attributes(), List.of());
        createOps.add(new SchemaOperation.CreateTable(physicalMeta));

        for (IndexMeta index : desired.indexes()) {
            indexAndForeignKeyOps.add(new SchemaOperation.CreateIndex(physicalName, index));
        }
        for (AttributeMeta attribute : desired.attributes()) {
            if (attribute.referenceTable() != null) {
                indexAndForeignKeyOps.add(
                        new SchemaOperation.AddForeignKey(
                                physicalName, withPhysicalReferenceTable(attribute, prefix)));
            }
        }
    }

    /**
     * Rebuilds {@code attribute} with its {@link AttributeMeta#referenceTable()} rewritten from the
     * logical (prefix-free) name it carries to the physical name the dialect sees — the same rewrite
     * {@link #reconcile} applies to the operation's owning table.
     * {@code referenceTable} is read into a local and null-checked explicitly for the same reason as {@link
     * #foreignKeyMatches}: every caller here pre-filters on {@code referenceTable != null}, but that
     * invariant is not visible to static analysis across the filter/call boundary.
     */
    private static @NotNull AttributeMeta withPhysicalReferenceTable(
            @NotNull AttributeMeta attribute, @NotNull String prefix) {
        String logicalReferenceTable = attribute.referenceTable();
        if (logicalReferenceTable == null) {
            throw new KekropDatabaseException(
                    "AttributeMeta '"
                            + attribute.name()
                            + "' has no referenceTable() — this violates the "
                            + "caller's own pre-filtered invariant.");
        }
        return new AttributeMeta(
                attribute.name(),
                attribute.type(),
                attribute.length(),
                attribute.precision(),
                attribute.scale(),
                attribute.notNull(),
                prefix + logicalReferenceTable);
    }

    /**
     * The explicit key type for the {@code columnSeedValues} seam ({@link #reconcile(Dialect,
     * Connection, KekropDatabaseConfig, List, Map)}): pairs the physical table name a seed applies to
     * with the desired column's full shape ({@code DATABASE-CORE-SEED-2}).
     *
     * @param physicalTableName the physical (already-prefixed) table name the seed applies to — the
     *                          same value every {@link SchemaOperation}'s {@code table} field carries
     * @param column            the desired column's full shape the seed applies to
     */
    record ColumnSeedKey(@NotNull String physicalTableName, @NotNull AttributeMeta column) {
        ColumnSeedKey {
            Objects.requireNonNull(physicalTableName, "physicalTableName");
            Objects.requireNonNull(column, "column");
        }
    }

    private static void requireHealthyIdColumn(
            @NotNull String physicalName, @NotNull IdColumnState idState) {
        if (idState == IdColumnState.OK) {
            return;
        }
        throw new KekropDatabaseException(
                "Table '"
                        + physicalName
                        + "' is corrupted: its surrogate id column is "
                        + idState
                        + " — fix or drop it manually. Re-attaching an identity primary key to live rows "
                        + "is never attempted automatically, since that could mask real data corruption.");
    }

    /**
     * Whether {@code actual} and {@code desired} are DIFFERENT physical column shapes, even accounting
     * for {@link ColumnType} constants that are not equal but still render byte-for-byte identical DDL
     * — the load-bearing exception to an otherwise-exact type match. {@link
     * ColumnType#ENUM} and {@link ColumnType#STRING} both render {@code varchar(length)},
     * and dialect schema introspection can only ever report {@code STRING} for a {@code
     * varchar} column — nothing in the database records that a column was originally declared {@code
     * ENUM}. Without this exception, a desired {@code ENUM} column matched against an actual {@code
     * STRING} one (or vice versa) would compare as a mismatch on every {@code open(...)}, forever:
     * {@link #diffColumns} would plan a {@link SchemaOperation.DropColumn} + {@link
     * SchemaOperation.AddColumn} pair whose rendered DDL is identical on both sides, dropping and
     * recreating the column — and every row in it — on every startup, never converging.
     */
    private static boolean differentPhysicalType(
            @NotNull ColumnType actual, @NotNull ColumnType desired) {
        if (actual == desired) {
            return false;
        }
        return !((actual == ColumnType.STRING && desired == ColumnType.ENUM)
                || (actual == ColumnType.ENUM && desired == ColumnType.STRING));
    }

    /**
     * Whether the {@code desired} column declares a collation that is not the one the {@code actual}
     * column has. An actual column reporting no collation carries the database default, which {@code
     * pg_collation} names {@value #DEFAULT_COLLATION}; a desired column declaring no collation is never
     * different ({@code DATABASE-CORE-COLLATION-2}).
     */
    private static boolean differentCollation(
            @NotNull AttributeMeta actual, @NotNull AttributeMeta desired) {
        String declared = desired.collation();
        if (declared == null) {
            return false;
        }
        String effective = actual.collation() == null ? DEFAULT_COLLATION : actual.collation();
        return !declared.equals(effective);
    }

    /**
     * Diffs one matched table's user columns: a desired attribute absent from the actual table is
     * added; a type mismatch — including a physical column with no logical type mapping ({@link
     * ActualTable#unmappableColumns()}, checked <b>before</b> the by-name lookup, since such a column
     * cannot appear in {@link ActualTable#meta()}'s attributes) — is a drop immediately followed by an
     * add; {@link ColumnType#ENUM} and {@link ColumnType#STRING} are treated as the SAME physical type,
     * never a mismatch (see {@link #differentPhysicalType}); a same-type difference in length,
     * precision, scale and/or declared collation is one {@link SchemaOperation.AlterColumnLength} (a
     * column with no declared collation is never compared on it); a {@code notNull} difference is one
     * separate {@link SchemaOperation.AlterColumnNotNull} (both may fire for the same column). An actual
     * column absent from the model — whether reported as an ordinary attribute or as an unmappable
     * column name — is an orphan column, handled per {@code dropOrphans}. Every name comparison here is
     * case-insensitive.
     *
     * <p><b>Seeded {@code NOT NULL} additions.</b> A desired column absent from the actual table (not
     * the unmappable-column or type-mismatch cases, whose columns already physically exist) is added via
     * the seeding triple instead of a single {@link SchemaOperation.AddColumn} exactly when it is itself
     * {@code notNull} AND {@code columnSeedValues} carries an entry for it — see {@link
     * SchemaOperation.BackfillColumn}. A desired {@code NOT NULL} column with no seed entry takes the
     * plain single-operation path; this method never invents a seed value.
     *
     * @param columnSeedValues the seed source for the addition above, keyed by {@link ColumnSeedKey} —
     *                         physical table name paired with the desired column's full shape — so a
     *                         lookup for this table's {@code physicalName} never matches an entry
     *                         registered for a different table's structurally identical column
     * @param droppedColumns   filled in with the (normalized) name of every column this call plans a
     *                         drop for, whether a drop + recreate or a plain orphan drop; the caller uses
     *                         it to exclude those columns' dependent indexes/foreign keys from the diff
     *                         that follows ({@code DATABASE-CORE-RECONCILE-20})
     */
    private static void diffColumns(
            @NotNull String physicalName,
            @NotNull TableMeta desired,
            @NotNull ActualTable actual,
            boolean dropOrphans,
            @NotNull Map<@NotNull ColumnSeedKey, @NotNull Object> columnSeedValues,
            @NotNull List<SchemaOperation> columnOps,
            @NotNull Set<String> droppedColumns) {
        List<AttributeMeta> actualAttributes = actual.meta().attributes();
        List<String> unmappableColumns = actual.unmappableColumns();
        Set<String> desiredNames = new HashSet<>();

        for (AttributeMeta desiredAttribute : desired.attributes()) {
            String desiredName = desiredAttribute.name();
            desiredNames.add(normalize(desiredName));

            if (containsIdentifier(unmappableColumns, desiredName)) {
                columnOps.add(new SchemaOperation.DropColumn(physicalName, desiredName));
                columnOps.add(new SchemaOperation.AddColumn(physicalName, desiredAttribute));
                droppedColumns.add(normalize(desiredName));
                continue;
            }

            AttributeMeta actualAttribute = findByName(actualAttributes, desiredName);
            if (actualAttribute == null) {
                if (desiredAttribute.externalIdColumn()) {
                    // The framework-owned external_id column can never take the seeded-literal path
                    // below: its whole point is a DIFFERENT value per row, which a single
                    // columnSeedValues entry cannot express (see BackfillColumn). Absent from an
                    // already-populated table (never a brand-new one, planNewTable does not reach
                    // diffColumns) it always takes the generated-backfill triple, with no seed map.
                    planGeneratedExternalIdColumnAdd(physicalName, desiredAttribute, columnOps);
                } else if (desiredAttribute.createdAtColumn()
                        || desiredAttribute.updatedAtColumn()) {
                    // DATABASE-CORE-STRICT-2: the framework-owned created_at/updated_at columns are
                    // exempt exactly like external_id above: the seed comes from the DATABASE's own
                    // clock (never Instant.now()), which a columnSeedValues Java literal cannot
                    // express
                    // either. Absent from an already-populated table they always take the
                    // generated-backfill triple, with no seed map.
                    planGeneratedTimestampColumnAdd(physicalName, desiredAttribute, columnOps);
                } else {
                    Object seed =
                            columnSeedValues.get(new ColumnSeedKey(physicalName, desiredAttribute));
                    if (desiredAttribute.notNull() && seed != null) {
                        planSeededColumnAdd(physicalName, desiredAttribute, seed, columnOps);
                    } else {
                        columnOps.add(
                                new SchemaOperation.AddColumn(physicalName, desiredAttribute));
                    }
                }
                continue;
            }
            if (differentPhysicalType(actualAttribute.type(), desiredAttribute.type())) {
                columnOps.add(new SchemaOperation.DropColumn(physicalName, desiredName));
                columnOps.add(new SchemaOperation.AddColumn(physicalName, desiredAttribute));
                droppedColumns.add(normalize(desiredName));
                continue;
            }
            // A BYTES size limit renders no DDL and introspection cannot report it, so it is never
            // a difference (DATABASE-CORE-RECONCILE-30).
            boolean lengthDiffers =
                    desiredAttribute.type() != ColumnType.BYTES
                            && actualAttribute.length() != desiredAttribute.length();
            // A declared collation is part of the column's own diff (DATABASE-CORE-COLLATION-1) and
            // the same ALTER COLUMN ... TYPE applies it and rebuilds the column's indexes. No
            // declared collation: never compared (DATABASE-CORE-COLLATION-2).
            if (lengthDiffers
                    || actualAttribute.precision() != desiredAttribute.precision()
                    || actualAttribute.scale() != desiredAttribute.scale()
                    || differentCollation(actualAttribute, desiredAttribute)) {
                columnOps.add(
                        new SchemaOperation.AlterColumnLength(physicalName, desiredAttribute));
            }
            if (actualAttribute.notNull() != desiredAttribute.notNull()) {
                columnOps.add(
                        new SchemaOperation.AlterColumnNotNull(
                                physicalName, desiredName, desiredAttribute.notNull()));
            }
        }

        List<String> orphanColumns = new ArrayList<>();
        List<String> orphanNotNullColumns = new ArrayList<>();
        for (AttributeMeta actualAttribute : actualAttributes) {
            if (desiredNames.contains(normalize(actualAttribute.name()))) {
                continue;
            }
            orphanColumns.add(actualAttribute.name());
            if (actualAttribute.notNull()) {
                orphanNotNullColumns.add(actualAttribute.name());
            }
            if (dropOrphans) {
                columnOps.add(new SchemaOperation.DropColumn(physicalName, actualAttribute.name()));
                // An orphan-column drop cascades to its dependent indexes/FKs at the DB level
                // exactly
                // like a drop + recreate does: record it here too so the caller excludes them from
                // the
                // index/FK diff.
                droppedColumns.add(normalize(actualAttribute.name()));
            }
        }
        for (String unmappableColumn : unmappableColumns) {
            if (desiredNames.contains(normalize(unmappableColumn))) {
                // Already handled above as a drop + recreate: an unmappable column present in the
                // model
                // is a type mismatch, never an orphan.
                continue;
            }
            orphanColumns.add(unmappableColumn);
            if (dropOrphans) {
                columnOps.add(new SchemaOperation.DropColumn(physicalName, unmappableColumn));
                // As above, for an orphan reported only via unmappableColumns().
                droppedColumns.add(normalize(unmappableColumn));
            }
        }
        if (!dropOrphans && !orphanColumns.isEmpty()) {
            LOG.warn(orphanColumnsWarning(physicalName, orphanColumns, orphanNotNullColumns));
        }
    }

    /**
     * Plans the {@link SchemaOperation.AddColumn} (nullable) -&gt; {@link SchemaOperation.BackfillColumn}
     * -&gt; {@link SchemaOperation.SetNotNull} triple for a desired {@code NOT NULL} column genuinely
     * absent from an already-populated table, with {@code seed} supplied for it — see {@link
     * SchemaOperation.BackfillColumn} for why a single {@link SchemaOperation.AddColumn}
     * cannot do this alone. The nullable variant added first is {@code desiredAttribute} itself with
     * {@link AttributeMeta#notNull()} forced to {@code false}; every other field (name, type, length,
     * precision, scale, referenceTable) is carried through unchanged, and the closing {@link
     * SchemaOperation.SetNotNull} tightens the same column back to the caller's actually-desired {@code
     * NOT NULL} state.
     */
    private static void planSeededColumnAdd(
            @NotNull String physicalName,
            @NotNull AttributeMeta desiredAttribute,
            @NotNull Object seed,
            @NotNull List<SchemaOperation> columnOps) {
        AttributeMeta nullableAttribute =
                new AttributeMeta(
                        desiredAttribute.name(),
                        desiredAttribute.type(),
                        desiredAttribute.length(),
                        desiredAttribute.precision(),
                        desiredAttribute.scale(),
                        false,
                        desiredAttribute.referenceTable(),
                        null,
                        desiredAttribute.collation());
        columnOps.add(new SchemaOperation.AddColumn(physicalName, nullableAttribute));
        columnOps.add(new SchemaOperation.BackfillColumn(physicalName, desiredAttribute, seed));
        columnOps.add(new SchemaOperation.SetNotNull(physicalName, desiredAttribute.name()));
    }

    /**
     * Plans the {@link SchemaOperation.AddColumn} (nullable) -&gt; {@link
     * SchemaOperation.BackfillGeneratedExternalId} -&gt; {@link SchemaOperation.SetNotNull} triple for the
     * framework-owned {@code external_id} column, genuinely absent from an already-populated table
     * — the generated-value sibling of {@link #planSeededColumnAdd}, taken whenever {@link
     * AttributeMeta#externalIdColumn()} is set rather than consulting {@code columnSeedValues} at all: a
     * single seed value cannot express "a different value per row", which is exactly why {@link
     * SchemaOperation.BackfillGeneratedExternalId} exists as its own operation kind. The nullable variant
     * added first is {@code desiredAttribute} itself with {@link AttributeMeta#notNull()} forced to {@code
     * false} (every other field carried through unchanged — name, type, length, precision, scale — since
     * {@code external_id} is never a reference and never enum-typed); the closing {@link
     * SchemaOperation.SetNotNull} tightens the same column back to the caller's actually-desired {@code
     * NOT NULL} state.
     */
    private static void planGeneratedExternalIdColumnAdd(
            @NotNull String physicalName,
            @NotNull AttributeMeta desiredAttribute,
            @NotNull List<SchemaOperation> columnOps) {
        AttributeMeta nullableAttribute =
                new AttributeMeta(
                        desiredAttribute.name(),
                        desiredAttribute.type(),
                        desiredAttribute.length(),
                        desiredAttribute.precision(),
                        desiredAttribute.scale(),
                        false,
                        desiredAttribute.referenceTable());
        columnOps.add(new SchemaOperation.AddColumn(physicalName, nullableAttribute));
        columnOps.add(
                new SchemaOperation.BackfillGeneratedExternalId(physicalName, desiredAttribute));
        columnOps.add(new SchemaOperation.SetNotNull(physicalName, desiredAttribute.name()));
    }

    /**
     * Plans the {@link SchemaOperation.AddColumn} (nullable) -&gt; {@link
     * SchemaOperation.BackfillGeneratedTimestamp} -&gt; {@link SchemaOperation.SetNotNull} triple for the
     * framework-owned {@code created_at}/{@code updated_at} column, genuinely absent from an
     * already-populated table — the timestamp sibling of {@link
     * #planGeneratedExternalIdColumnAdd}, taken whenever {@link AttributeMeta#createdAtColumn()} or
     * {@link AttributeMeta#updatedAtColumn()} is set rather than consulting {@code columnSeedValues} at
     * all: the seed must come from the database's own clock, which no Java-side literal can express. The
     * nullable variant added first is {@code desiredAttribute} itself with {@link
     * AttributeMeta#notNull()} forced to {@code false} (every other field carried through unchanged —
     * name, type, length, precision, scale — since a framework-owned timestamp column is never a
     * reference and never enum-typed, the identical precedent {@link #planGeneratedExternalIdColumnAdd}
     * already follows); the closing {@link SchemaOperation.SetNotNull} tightens the same column back to
     * the caller's actually-desired {@code NOT NULL} state.
     */
    private static void planGeneratedTimestampColumnAdd(
            @NotNull String physicalName,
            @NotNull AttributeMeta desiredAttribute,
            @NotNull List<SchemaOperation> columnOps) {
        AttributeMeta nullableAttribute =
                new AttributeMeta(
                        desiredAttribute.name(),
                        desiredAttribute.type(),
                        desiredAttribute.length(),
                        desiredAttribute.precision(),
                        desiredAttribute.scale(),
                        false,
                        desiredAttribute.referenceTable());
        columnOps.add(new SchemaOperation.AddColumn(physicalName, nullableAttribute));
        columnOps.add(
                new SchemaOperation.BackfillGeneratedTimestamp(physicalName, desiredAttribute));
        columnOps.add(new SchemaOperation.SetNotNull(physicalName, desiredAttribute.name()));
    }

    /**
     * Builds the loud per-open warning for kept orphan columns ({@code schema-drop-orphans = false}).
     * Package-private and returning the text rather than only logging it, so a test can assert the exact
     * content (in particular the {@code NOT NULL} callout) without intercepting the log.
     */
    static @NotNull String orphanColumnsWarning(
            @NotNull String physicalName,
            @NotNull List<String> orphanColumns,
            @NotNull List<String> orphanNotNullColumns) {
        String message =
                "Table '"
                        + physicalName
                        + "': orphan column(s) kept "
                        + "(schema-drop-orphans=false): "
                        + orphanColumns
                        + ".";
        if (!orphanNotNullColumns.isEmpty()) {
            message +=
                    " NOT NULL among them: "
                            + orphanNotNullColumns
                            + " — a generated INSERT never "
                            + "populates these, and will fail against them unless the database supplies its "
                            + "own default.";
        }
        return message;
    }

    /**
     * Excludes every actual index touching a dropped column (every planned column drop, not only drop +
     * recreate) from the list {@link #diffIndexes} works against — such an index is already gone at the
     * database level, a side effect of that column's drop, so it must never be matched against a
     * still-desired definition nor targeted by an explicit {@link SchemaOperation.DropIndex}.
     */
    private static @NotNull List<@NotNull NamedIndex> excludeTouchingDroppedColumns(
            @NotNull List<@NotNull NamedIndex> actualIndexes, @NotNull Set<String> droppedColumns) {
        if (droppedColumns.isEmpty()) {
            return actualIndexes;
        }
        List<NamedIndex> filtered = new ArrayList<>();
        for (NamedIndex index : actualIndexes) {
            if (!touchesAnyDroppedColumn(index.definition().columns(), droppedColumns)) {
                filtered.add(index);
            }
        }
        return filtered;
    }

    /**
     * {@link #excludeTouchingDroppedColumns(List, Set)}'s foreign-key counterpart: excludes every actual
     * foreign key whose own column is itself being dropped (drop + recreate or orphan drop).
     */
    private static @NotNull List<@NotNull NamedForeignKey> excludeTouchingDroppedForeignKeys(
            @NotNull List<@NotNull NamedForeignKey> actualForeignKeys,
            @NotNull Set<String> droppedColumns) {
        if (droppedColumns.isEmpty()) {
            return actualForeignKeys;
        }
        List<NamedForeignKey> filtered = new ArrayList<>();
        for (NamedForeignKey foreignKey : actualForeignKeys) {
            if (!droppedColumns.contains(normalize(foreignKey.column()))) {
                filtered.add(foreignKey);
            }
        }
        return filtered;
    }

    private static boolean touchesAnyDroppedColumn(
            @NotNull List<String> indexColumns, @NotNull Set<String> droppedColumns) {
        for (String column : indexColumns) {
            if (droppedColumns.contains(normalize(column))) {
                return true;
            }
        }
        return false;
    }

    /**
     * Diffs one matched table's indexes by definition, never by name
     * ({@code DATABASE-CORE-RECONCILE-6}): a desired {@link IndexMeta} is matched one-to-one against an
     * actual {@link NamedIndex} with an equal definition ({@link #indexDefinitionsMatch}) — each actual
     * definition can satisfy at most one desired one, so a duplicate actual definition beyond what is
     * still desired is genuinely extra. An unmatched actual index is dropped (by its actual name); an
     * unmatched desired index is created. A changed index, including a changed method, operator class or
     * {@code nullsNotDistinct} flag, surfaces as both: an index is never altered in place.
     *
     * @param physicalName   the matched table's physical name
     * @param desiredIndexes the model's indexes for the table
     * @param actualIndexes  the table's introspected indexes, already without those a dropped column takes
     *                       with it ({@link #excludeTouchingDroppedColumns})
     * @param ops            receives one {@link SchemaOperation.DropIndex} per extra actual index, then one
     *                       {@link SchemaOperation.CreateIndex} per missing desired one
     */
    private static void diffIndexes(
            @NotNull String physicalName,
            @NotNull List<IndexMeta> desiredIndexes,
            @NotNull List<NamedIndex> actualIndexes,
            @NotNull List<SchemaOperation> ops) {
        List<IndexMeta> unmatchedDesired = new ArrayList<>(desiredIndexes);
        List<NamedIndex> unmatchedActual = new ArrayList<>();

        for (NamedIndex actualIndex : actualIndexes) {
            int matchIndex = indexOfMatchingDefinition(unmatchedDesired, actualIndex.definition());
            if (matchIndex >= 0) {
                unmatchedDesired.remove(matchIndex);
            } else {
                unmatchedActual.add(actualIndex);
            }
        }

        for (NamedIndex staleActual : unmatchedActual) {
            ops.add(new SchemaOperation.DropIndex(physicalName, staleActual.name()));
        }
        for (IndexMeta missingDesired : unmatchedDesired) {
            ops.add(new SchemaOperation.CreateIndex(physicalName, missingDesired));
        }
    }

    private static int indexOfMatchingDefinition(
            @NotNull List<IndexMeta> candidates, @NotNull IndexMeta target) {
        for (int i = 0; i < candidates.size(); i++) {
            if (indexDefinitionsMatch(candidates.get(i), target)) {
                return i;
            }
        }
        return -1;
    }

    /**
     * Whether two index definitions are the same index: equal uniqueness, predicate text, method,
     * operator class and {@code nullsNotDistinct} flag, and the same columns in the same order, compared as
     * identifiers ({@link #identifierEquals}). The predicate text is compared exactly, never normalized
     * ({@code DATABASE-ANNOTATION-13}); the index name takes no part ({@code DATABASE-CORE-RECONCILE-6}).
     *
     * @param a one definition
     * @param b the other definition
     * @return {@code true} if the two definitions describe the same index
     */
    private static boolean indexDefinitionsMatch(@NotNull IndexMeta a, @NotNull IndexMeta b) {
        if (a.unique() != b.unique()
                || !a.where().equals(b.where())
                || a.method() != b.method()
                || a.operatorClass() != b.operatorClass()
                || a.nullsNotDistinct() != b.nullsNotDistinct()) {
            return false;
        }
        List<String> aColumns = a.columns();
        List<String> bColumns = b.columns();
        if (aColumns.size() != bColumns.size()) {
            return false;
        }
        for (int i = 0; i < aColumns.size(); i++) {
            if (!identifierEquals(aColumns.get(i), bColumns.get(i))) {
                return false;
            }
        }
        return true;
    }

    /**
     * Diffs one matched table's foreign keys by (column, referencedTable), matched
     * one-to-one exactly like {@link #diffIndexes} (a duplicate actual constraint beyond what is still
     * desired is genuinely extra): a desired reference (an attribute with a non-{@code null} {@link
     * AttributeMeta#referenceTable()}) with no matching actual constraint is added; an unmatched actual
     * {@link NamedForeignKey} is dropped (by its actual name). A changed reference surfaces as both.
     * Column/table-name comparison is case-insensitive. Matching compares logical names on both sides
     * ({@link #foreignKeyMatches} — {@code actualForeignKey.referencedTable} is already stripped of its
     * prefix by the dialect's introspection); only the resulting {@link SchemaOperation.AddForeignKey} is
     * rewritten to the physical name, the prefix being applied once
     * at the operation boundary, as for the owning table.
     */
    private static void diffForeignKeys(
            @NotNull String prefix,
            @NotNull String physicalName,
            @NotNull List<AttributeMeta> desiredAttributes,
            @NotNull List<NamedForeignKey> actualForeignKeys,
            @NotNull List<SchemaOperation> ops) {
        List<AttributeMeta> desiredReferences = new ArrayList<>();
        for (AttributeMeta attribute : desiredAttributes) {
            if (attribute.referenceTable() != null) {
                desiredReferences.add(attribute);
            }
        }

        List<AttributeMeta> unmatchedDesired = new ArrayList<>(desiredReferences);
        List<NamedForeignKey> unmatchedActual = new ArrayList<>();

        for (NamedForeignKey actualForeignKey : actualForeignKeys) {
            int matchIndex = indexOfMatchingReference(unmatchedDesired, actualForeignKey);
            if (matchIndex >= 0) {
                unmatchedDesired.remove(matchIndex);
            } else {
                unmatchedActual.add(actualForeignKey);
            }
        }

        for (NamedForeignKey staleActual : unmatchedActual) {
            ops.add(new SchemaOperation.DropForeignKey(physicalName, staleActual.name()));
        }
        for (AttributeMeta missingDesired : unmatchedDesired) {
            ops.add(
                    new SchemaOperation.AddForeignKey(
                            physicalName, withPhysicalReferenceTable(missingDesired, prefix)));
        }
    }

    private static int indexOfMatchingReference(
            @NotNull List<AttributeMeta> candidates, @NotNull NamedForeignKey actualForeignKey) {
        for (int i = 0; i < candidates.size(); i++) {
            if (foreignKeyMatches(candidates.get(i), actualForeignKey)) {
                return i;
            }
        }
        return -1;
    }

    /**
     * {@code desired.referenceTable()} is read into a local and null-checked explicitly, rather than
     * dereferenced straight off the {@code @Nullable}-annotated accessor — {@code desired} is always
     * drawn from a list this class pre-filtered to {@code referenceTable() != null}, but that invariant
     * is not visible to static analysis across the filter/re-iterate boundary, so the check is explicit.
     */
    private static boolean foreignKeyMatches(
            @NotNull AttributeMeta desired, @NotNull NamedForeignKey actual) {
        String desiredReferenceTable = desired.referenceTable();
        return identifierEquals(desired.name(), actual.column())
                && desiredReferenceTable != null
                && identifierEquals(desiredReferenceTable, actual.referencedTable());
    }

    /**
     * Plans orphan-table handling: an actual table whose physical name was never recorded as "known"
     * (registered, in either {@code SchemaMode}) is either dropped ({@code dropOrphanTables = true}) or
     * kept and logged as a loud warning.
     *
     * <p><b>Every orphan table's own foreign keys are dropped before ANY orphan {@code DropTable}
     * ({@code DATABASE-CORE-ORPHAN-5}).</b> {@link #introspect} returns {@code actualTables} in
     * undefined (catalog-scan) order, so two orphan tables where one references the other (e.g. two
     * entities removed from the model together) cannot rely on drop order — the referenced side might be
     * dropped first, and this dialect's plain {@code DROP TABLE} (no {@code CASCADE}) would then fail
     * against the still-live referencing constraint. Every orphan table's {@link
     * ActualTable#foreignKeys()} is therefore planned as a {@link SchemaOperation.DropForeignKey} FIRST,
     * as one batch, strictly before any {@link SchemaOperation.DropTable}, which makes the step
     * independent of catalog order without a topological sort or a dialect-side {@code CASCADE}. A
     * foreign key from a still-desired (non-orphan) table INTO an orphan table is a different case: it
     * surfaces as an unmatched actual foreign key on that table's own diff and is dropped there ({@link
     * #diffForeignKeys}), which is executed before this step in the plan order.
     *
     * @param dropOrphanTables         the already-combined effective policy ({@code
     *                                 schemaDropOrphans && } a non-empty prefix) — never {@code
     *                                 schemaDropOrphans} alone, since table drops additionally require
     *                                 a non-empty prefix
     * @param emptyPrefixDisabledDrop  whether the reason {@code dropOrphanTables} is {@code false} is
     *                                 specifically the empty-prefix case (for the warning's wording)
     */
    private static @NotNull List<SchemaOperation> planOrphanTables(
            @NotNull List<ActualTable> actualTables,
            @NotNull Set<String> knownPhysicalNames,
            boolean dropOrphanTables,
            boolean emptyPrefixDisabledDrop) {
        List<ActualTable> orphans = new ArrayList<>();
        List<String> orphanTableNames = new ArrayList<>();
        for (ActualTable actual : actualTables) {
            if (knownPhysicalNames.contains(normalize(actual.physicalName()))) {
                continue;
            }
            orphans.add(actual);
            orphanTableNames.add(actual.physicalName());
        }

        if (!dropOrphanTables) {
            if (!orphanTableNames.isEmpty()) {
                LOG.warn(orphanTablesWarning(orphanTableNames, emptyPrefixDisabledDrop));
            }
            return List.of();
        }

        List<SchemaOperation> dropOps = new ArrayList<>();
        // Every orphan table's own foreign keys are dropped first, as one batch, so no DropTable
        // below
        // can be blocked by a still-live constraint from ANOTHER orphan table in this batch,
        // whatever
        // order the catalog scan returned them in.
        for (ActualTable orphan : orphans) {
            for (NamedForeignKey foreignKey : orphan.foreignKeys()) {
                dropOps.add(
                        new SchemaOperation.DropForeignKey(
                                orphan.physicalName(), foreignKey.name()));
            }
        }
        for (ActualTable orphan : orphans) {
            dropOps.add(new SchemaOperation.DropTable(orphan.physicalName()));
        }
        return dropOps;
    }

    /**
     * Builds the loud per-open warning for kept orphan tables. Package-private and returning the text
     * rather than only logging it, for the same reason as {@link #orphanColumnsWarning}.
     */
    static @NotNull String orphanTablesWarning(
            @NotNull List<String> orphanTables, boolean emptyPrefixDisabledDrop) {
        String reason =
                emptyPrefixDisabledDrop
                        ? "the table-name prefix is explicitly empty — ownership of an unregistered table is "
                                + "undecidable without a prefix marker"
                        : "schema-drop-orphans=false";
        return "Orphan table(s) kept (" + reason + "): " + orphanTables + ".";
    }

    private static void logPlan(@NotNull List<SchemaOperation> plan) {
        if (plan.isEmpty()) {
            LOG.debug("Schema reconciliation: already matches the model, nothing to do.");
            return;
        }
        LOG.info("Schema reconciliation plan (" + plan.size() + " operation(s)): " + plan);
    }

    /**
     * Runs the whole plan as one transaction ({@code DATABASE-CORE-RECONCILE-10}): every rendered
     * statement is queued on one {@link Statement} in plan order and sent as a JDBC batch, then committed
     * once. Why one transaction: a failed open leaves none of the plan's changes behind. The trigram
     * prerequisite step is not part of it ({@link #executeStatements}).
     *
     * <p>On any failure, checked or not, the transaction is rolled back and the connection's original
     * auto-commit state is restored; the original exception propagates and a failing cleanup step is
     * attached to it as suppressed. A failed batch is named by the exact plan statement that failed,
     * when it can be located ({@link #nameFailedStatement}). An empty plan touches neither the
     * transaction nor the auto-commit state.
     *
     * @param dialect    renders each operation to its statements, in plan order
     * @param connection the connection to run on; its auto-commit state is the same on return as on entry
     * @param plan       the ordered plan
     * @throws KekropDatabaseException if opening the transaction, the commit or restoring auto-commit
     *                                 fails, or the batch fails (the cause is the driver's exception)
     * @throws NullPointerException    if {@code dialect} renders an operation to {@code null}
     * @throws RuntimeException        any unchecked exception of the batch, after the rollback, unchanged
     * @throws Error                   any error of the batch, after the rollback, unchanged
     */
    private static void execute(
            @NotNull Dialect dialect,
            @NotNull Connection connection,
            @NotNull List<SchemaOperation> plan) {
        List<String> statements = new ArrayList<>();
        for (SchemaOperation operation : plan) {
            statements.addAll(
                    Objects.requireNonNull(
                            dialect.ddl(operation),
                            "Dialect.ddl(" + operation + ") must not return null"));
        }
        if (statements.isEmpty()) {
            return;
        }
        boolean originalAutoCommit;
        try {
            originalAutoCommit = connection.getAutoCommit();
            connection.setAutoCommit(false);
        } catch (SQLException e) {
            throw new KekropDatabaseException(
                    "Schema reconciliation could not open a transaction for the plan", e);
        }
        Throwable thrown = null;
        try (Statement statement = connection.createStatement()) {
            for (String sql : statements) {
                statement.addBatch(sql);
            }
            statement.executeBatch();
            connection.commit();
        } catch (BatchUpdateException | RuntimeException | Error e) {
            // A batch failure is kept as is: its failed statement is named after the rollback.
            thrown = e;
        } catch (SQLException e) {
            thrown =
                    new KekropDatabaseException(
                            "Schema reconciliation plan transaction failed ("
                                    + statements.size()
                                    + " statement(s), none committed)",
                            e);
        }
        if (thrown != null) {
            rollbackQuietly(connection, thrown);
            if (thrown instanceof BatchUpdateException batchFailure) {
                thrown = nameFailedStatement(connection, statements, batchFailure);
            }
        }
        try {
            connection.setAutoCommit(originalAutoCommit);
        } catch (SQLException e) {
            if (thrown == null) {
                throw new KekropDatabaseException(
                        "Schema reconciliation could not restore the connection's auto-commit state",
                        e);
            }
            thrown.addSuppressed(e);
        }
        if (thrown instanceof RuntimeException unchecked) {
            throw unchecked;
        }
        if (thrown instanceof Error error) {
            throw error;
        }
    }

    /**
     * Rolls back, attaching a failing rollback to {@code failure} as suppressed: the cause the caller
     * needs is the original failure, and a rollback error must not displace it.
     *
     * @param connection the connection whose transaction is rolled back
     * @param failure    the failure that made the rollback necessary
     */
    private static void rollbackQuietly(
            @NotNull Connection connection, @NotNull Throwable failure) {
        try {
            connection.rollback();
        } catch (SQLException | RuntimeException e) {
            failure.addSuppressed(e);
        }
    }

    /**
     * Builds the failure of a rolled-back batch, naming the plan statement that failed. The driver's
     * update counts decide when they locate it. Otherwise (pgjdbc inside a transaction reports every
     * entry as failed) the position is never guessed and the driver's message is never parsed (it is
     * locale-translated): the plan is replayed statement by statement in a fresh transaction on the same
     * connection, which is rolled back again, so the plan still leaves nothing behind.
     *
     * <p>When every statement passes on replay the failure cannot be reproduced and no statement is
     * named: the message then says so instead of naming one that did not fail. When the replay itself
     * cannot run, that failure is returned with the original batch failure attached as suppressed.
     *
     * @param connection   the connection the batch ran on, already rolled back
     * @param statements   the plan's statements, in execution order
     * @param batchFailure the batch's failure
     * @return the exception for the caller to throw: a {@link KekropDatabaseException} (cause: the
     *         driver's exception) or an unchecked exception of the replay; the connection is rolled back
     */
    private static @NotNull Throwable nameFailedStatement(
            @NotNull Connection connection,
            @NotNull List<String> statements,
            @NotNull BatchUpdateException batchFailure) {
        int index = failedIndex(statements.size(), batchFailure.getUpdateCounts());
        if (index >= 0) {
            return new KekropDatabaseException(
                    "Schema reconciliation DDL statement failed: " + statements.get(index),
                    batchFailure);
        }
        Throwable result = null;
        try (Statement statement = connection.createStatement()) {
            for (String sql : statements) {
                try {
                    statement.execute(sql);
                } catch (SQLException replayFailure) {
                    result =
                            new KekropDatabaseException(
                                    "Schema reconciliation DDL statement failed: " + sql,
                                    replayFailure);
                    result.addSuppressed(batchFailure);
                    break;
                }
            }
        } catch (SQLException | RuntimeException e) {
            result =
                    e instanceof RuntimeException unchecked
                            ? unchecked
                            : new KekropDatabaseException(
                                    "Schema reconciliation could not replay the failed plan to find its failing statement",
                                    e);
            result.addSuppressed(batchFailure);
        }
        if (result == null) {
            // Every statement passed on replay: the failure was not reproducible, so no statement
            // can be
            // named; say so rather than name one that did not fail.
            result =
                    new KekropDatabaseException(
                            "Schema reconciliation plan batch failed ("
                                    + statements.size()
                                    + " statement(s), none committed) and every statement passed on replay",
                            batchFailure);
        }
        rollbackQuietly(connection, result);
        return result;
    }

    /**
     * The plan index the driver's update counts locate, or {@code -1} when they do not: a count array
     * shorter than the plan ends at the failed statement; in a full-length array the first
     * {@link Statement#EXECUTE_FAILED} locates it only when some entry is not failed (an all-failed array
     * carries no position, unless the plan is a single statement).
     *
     * @param size   the number of statements in the plan
     * @param counts the driver's update counts, or {@code null} when it reported none
     * @return the zero-based index of the failed statement, or {@code -1} when the counts do not locate it
     */
    private static int failedIndex(int size, int @Nullable [] counts) {
        if (size == 1) {
            return 0;
        }
        if (counts == null) {
            return -1;
        }
        if (counts.length < size) {
            return counts.length;
        }
        int first = -1;
        boolean anySucceeded = false;
        for (int i = 0; i < counts.length; i++) {
            if (counts[i] == Statement.EXECUTE_FAILED) {
                if (first < 0) {
                    first = i;
                }
            } else {
                anySucceeded = true;
            }
        }
        return anySucceeded ? first : -1;
    }

    /**
     * Runs each statement in order, each on its own auto-committed {@link Statement}. Shared by the plan
     * and by the trigram prerequisite step, so a failure of either reports the same way: the failing
     * statement's text (and so the extension it names) is in the message
     * ({@code DATABASE-CORE-RECONCILE-27}).
     *
     * @param connection the connection to run on
     * @param statements the statements, in execution order
     * @throws KekropDatabaseException if a statement fails, carrying the {@link SQLException} as the cause;
     *                                 the statements after it do not run
     */
    private static void executeStatements(
            @NotNull Connection connection, @NotNull List<String> statements) {
        for (String sql : statements) {
            try (Statement statement = connection.createStatement()) {
                statement.execute(sql);
            } catch (SQLException e) {
                throw new KekropDatabaseException(
                        "Schema reconciliation DDL statement failed: " + sql, e);
            }
        }
    }

    // --- strict reconciliation mode -----------------------------

    /**
     * The loud per-open warning logged whenever {@link SchemaChangesMode#AUTO} is in effect: a caller
     * relying on unconditional reconcile-and-drop — by explicit choice or by inheritance through {@link
     * KekropDatabaseConfig}'s deprecated 8-arg constructor — is told so at every {@code open(...)},
     * never left to discover it once destructive data loss has happened. Same "return the text, don't
     * only log it" idiom as {@link #orphanColumnsWarning}/{@link #orphanTablesWarning}.
     */
    static @NotNull String autoModeWarning() {
        return "Schema reconciliation is running in AUTO mode (database.schema-changes=auto): every "
                + "planned operation executes unconditionally, destructive ones included (a type "
                + "mismatch drops and recreates a column; an orphan is dropped when schema-drop-orphans "
                + "is on). STRICT is the production default for a database "
                + "holding data nobody can afford to lose.";
    }

    /**
     * The strict-mode gate itself: refuses the WHOLE {@code plan} — nothing in it is ever passed to
     * {@link #execute}, not only the offending operation(s) — when it holds at least one {@link
     * org.kekrop.database.StrictSchemaClassifier#isDestructive destructive} operation (the
     * classification lives in {@code kekrop-database}'s {@link
     * org.kekrop.database.StrictSchemaClassifier}, shared with {@code kekrop-database-handler}'s
     * build-time check — see {@link #toStrictOperation} for the conversion). Called only under
     * {@link SchemaChangesMode#STRICT} (see {@link #reconcile}); {@link SchemaChangesMode#AUTO} never calls
     * this method at all.
     *
     * @param plan   the whole reconciliation plan, never {@code null}
     * @param prefix the configured {@code database.table-name-prefix}, named in the refusal when the plan
     *               drops a table, never {@code null}
     * @throws KekropDatabaseException naming every offending operation and printing a ready-to-paste
     *                                 change-log entry suggestion per plausible intent (see {@link
     *                                 #strictRefusalMessage})
     */
    private static void enforceStrictMode(
            @NotNull List<SchemaOperation> plan, @NotNull String prefix) {
        List<StrictSchemaOperation> strictPlan = toStrictOperations(plan);
        List<StrictSchemaOperation> destructive = new ArrayList<>();
        for (StrictSchemaOperation operation : strictPlan) {
            if (StrictSchemaClassifier.isDestructive(operation, strictPlan)) {
                destructive.add(operation);
            }
        }
        if (destructive.isEmpty()) {
            return;
        }
        throw new KekropDatabaseException(strictRefusalMessage(strictPlan, destructive, prefix));
    }

    /**
     * Converts this engine's own {@link SchemaOperation} plan into the build-time-safe {@link
     * StrictSchemaOperation} mirror ({@code kekrop-database}'s shared classification/formatter, which
     * lets {@code kekrop-database-handler}'s build-time forgotten-entry check share it without a compile
     * dependency on this module). Exhaustive switch, no {@code default}: a new {@link SchemaOperation}
     * kind is a compile error HERE, so the strict classification cannot silently miss a kind nobody
     * taught this conversion about.
     */
    @NotNull
    private static List<StrictSchemaOperation> toStrictOperations(
            @NotNull List<SchemaOperation> plan) {
        List<StrictSchemaOperation> strict = new ArrayList<>(plan.size());
        for (SchemaOperation operation : plan) {
            strict.add(toStrictOperation(operation));
        }
        return strict;
    }

    @NotNull
    private static StrictSchemaOperation toStrictOperation(@NotNull SchemaOperation operation) {
        return switch (operation) {
            case SchemaOperation.CreateTable createTable ->
                    new StrictSchemaOperation.CreateTable(createTable.table().name());
            case SchemaOperation.AddColumn addColumn ->
                    new StrictSchemaOperation.AddColumn(
                            addColumn.table(),
                            addColumn.column().name(),
                            addColumn.column().notNull());
            case SchemaOperation.DropColumn dropColumn ->
                    new StrictSchemaOperation.DropColumn(dropColumn.table(), dropColumn.column());
            case SchemaOperation.AlterColumnLength alterColumnLength ->
                    new StrictSchemaOperation.AlterColumnLength(alterColumnLength.table());
            case SchemaOperation.AlterColumnNotNull alterColumnNotNull ->
                    new StrictSchemaOperation.AlterColumnNotNull(alterColumnNotNull.table());
            case SchemaOperation.BackfillColumn backfillColumn ->
                    new StrictSchemaOperation.BackfillColumn(backfillColumn.table());
            case SchemaOperation.BackfillGeneratedExternalId backfillGeneratedExternalId ->
                    new StrictSchemaOperation.BackfillGeneratedExternalId(
                            backfillGeneratedExternalId.table());
            // Deliberately reuses the BackfillGeneratedExternalId marker rather than adding a
            // StrictSchemaOperation member: both are framework-owned, dialect-rendered,
            // never-destructive backfills never emitted outside their seeding triple, the only
            // property
            // StrictSchemaClassifier#isDestructive reads off either one. See
            // SchemaOperation.BackfillGeneratedTimestamp.
            case SchemaOperation.BackfillGeneratedTimestamp backfillGeneratedTimestamp ->
                    new StrictSchemaOperation.BackfillGeneratedExternalId(
                            backfillGeneratedTimestamp.table());
            case SchemaOperation.SetNotNull setNotNull ->
                    new StrictSchemaOperation.SetNotNull(setNotNull.table());
            case SchemaOperation.CreateIndex createIndex ->
                    new StrictSchemaOperation.CreateIndex(createIndex.table());
            case SchemaOperation.DropIndex dropIndex ->
                    new StrictSchemaOperation.DropIndex(dropIndex.table());
            case SchemaOperation.AddForeignKey addForeignKey ->
                    new StrictSchemaOperation.AddForeignKey(addForeignKey.table());
            case SchemaOperation.DropForeignKey dropForeignKey ->
                    new StrictSchemaOperation.DropForeignKey(dropForeignKey.table());
            case SchemaOperation.DropTable dropTable ->
                    new StrictSchemaOperation.DropTable(dropTable.table());
        };
    }

    /**
     * Builds the {@link KekropDatabaseException} message {@link #enforceStrictMode} throws: the offending
     * operations named first ({@link StrictSchemaClassifier#describeDestructiveOperation}), then one
     * ready-to-paste change-log entry suggestion per plausible intent ({@link
     * StrictSchemaClassifier#suggestEntries}), in the entry YAML syntax ({@code
     * DATABASE-CORE-STRICT-1}). When a table drop is among the offenders, a warning comes between the
     * two: the table may belong to another program sharing the database, so the way out is a separate
     * {@code database.table-name-prefix}, not the dropping entry. The classification and both
     * formatters live in {@code kekrop-database}, shared with {@code kekrop-database-handler}'s
     * build-time check rather than forked.
     *
     * @param plan        the whole plan in strict form, never {@code null}
     * @param destructive the destructive operations of {@code plan}, never {@code null}, not empty
     * @param prefix      the configured {@code database.table-name-prefix}, never {@code null}
     * @return the multi-line refusal message, never {@code null}
     */
    @NotNull
    private static String strictRefusalMessage(
            @NotNull List<StrictSchemaOperation> plan,
            @NotNull List<StrictSchemaOperation> destructive,
            @NotNull String prefix) {
        StringBuilder message =
                new StringBuilder(
                        "Schema reconciliation refused (database.schema-changes=strict): the plan holds "
                                + destructive.size()
                                + " destructive operation(s) not covered by a change-log "
                                + "entry — nothing was executed. Offending operation(s):\n");
        for (StrictSchemaOperation operation : destructive) {
            message.append("  - ")
                    .append(StrictSchemaClassifier.describeDestructiveOperation(operation))
                    .append('\n');
        }
        if (holdsOrphanTableDrop(destructive)) {
            // Two programs sharing one database and the default prefix see each other's tables as
            // orphans; the suggested entries alone would lead to deleting the neighbour's data
            // (DATABASE-CORE-STRICT-4), so the way out comes first.
            message.append(
                            "If a table above belongs to another program, do not drop or rename it: ")
                    .append("give each program its own database.table-name-prefix (it is '")
                    .append(prefix)
                    .append("' now); the table is under this prefix but no class declares it.\n");
        }
        message.append(
                "Suggested change-log entry text (one suggestion per plausible intent — paste the "
                        + "one(s) matching your actual intent into current.yaml once the change log exists):\n");
        for (String suggestion : StrictSchemaClassifier.suggestEntries(plan, destructive)) {
            message.append(suggestion).append('\n');
        }
        return message.toString();
    }

    private static boolean holdsOrphanTableDrop(@NotNull List<StrictSchemaOperation> destructive) {
        for (StrictSchemaOperation operation : destructive) {
            if (operation instanceof StrictSchemaOperation.DropTable) {
                return true;
            }
        }
        return false;
    }

    // --- shared helpers
    // -------------------------------------------------------------------------------

    private static @Nullable AttributeMeta findByName(
            @NotNull List<AttributeMeta> attributes, @NotNull String name) {
        for (AttributeMeta attribute : attributes) {
            if (identifierEquals(attribute.name(), name)) {
                return attribute;
            }
        }
        return null;
    }

    /** Case-insensitive ({@code Locale.ROOT}) membership check. */
    private static boolean containsIdentifier(
            @NotNull List<String> identifiers, @NotNull String name) {
        for (String identifier : identifiers) {
            if (identifierEquals(identifier, name)) {
                return true;
            }
        }
        return false;
    }

    /** Case-insensitive ({@code Locale.ROOT}) identifier equality. */
    private static boolean identifierEquals(@NotNull String a, @NotNull String b) {
        return normalize(a).equals(normalize(b));
    }

    private static @NotNull String normalize(@NotNull String identifier) {
        return identifier.toLowerCase(Locale.ROOT);
    }
}
