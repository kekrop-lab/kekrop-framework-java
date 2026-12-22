package org.kekrop.database.core.schema;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.database.ColumnType;
import org.kekrop.database.GinOperatorClass;
import org.kekrop.database.IndexMethod;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.SchemaMode;
import org.kekrop.database.core.config.KekropDatabaseConfig;
import org.kekrop.database.core.config.SchemaChangesMode;
import org.kekrop.database.core.metadata.AttributeMeta;
import org.kekrop.database.core.metadata.IndexMeta;
import org.kekrop.database.core.metadata.TableMeta;
import org.kekrop.database.core.schema.SchemaReconciler.ColumnSeedKey;

// Pins DATABASE-CORE-RECONCILE-3, DATABASE-CORE-RECONCILE-4, DATABASE-CORE-RECONCILE-5,
// DATABASE-CORE-RECONCILE-6, DATABASE-CORE-RECONCILE-7, DATABASE-CORE-RECONCILE-8,
// DATABASE-CORE-RECONCILE-9,
// DATABASE-CORE-RECONCILE-10, DATABASE-CORE-RECONCILE-11, DATABASE-CORE-RECONCILE-12,
// DATABASE-CORE-ORPHAN-1,
// DATABASE-CORE-ORPHAN-2, DATABASE-CORE-ORPHAN-3, DATABASE-CORE-ORPHAN-4, DATABASE-CORE-ORPHAN-5,
// DATABASE-CORE-ORPHAN-7, DATABASE-CORE-SEED-2, DATABASE-CORE-SEED-5, DATABASE-CORE-SEED-7.
/**
 * Bucket-A contract oracle for {@link SchemaReconciler}, pinning the contract: the
 * diff matrix, both {@code schema-drop-orphans} flag modes, index/foreign-key
 * exact-match diffing, plan ordering, the id fail-fast matrix,
 * {@code MANUAL} skip, DDL rendering/execution, and the amendments: A1 (empty-prefix
 * disables orphan-table dropping), A2 (case-insensitive identifier comparison), A3 (any planned column
 * drop — drop + recreate or a plain orphan drop, per the A3 scope clarification — invalidates
 * its dependent index/foreign key). Runs through the package-private {@link
 * SchemaReconciler#reconcile(org.kekrop.database.core.dialect.Dialect, java.sql.Connection,
 * KekropDatabaseConfig, List)} test seam — an explicit desired-table list, bypassing {@link
 * org.kekrop.database.core.metadata.EntityRegistry} (precedent: {@code DialectResolver}'s
 * package-private candidate-list overload). {@link RecordingDialect} supplies canned {@link
 * ActualTable} sets and records every {@link SchemaOperation} it is asked to render — the recorded plan
 * IS what these tests assert against.
 */
@DisplayName("SchemaReconciler contract")
class SchemaReconcilerTest {

    private static @NotNull KekropDatabaseConfig config(boolean dropOrphans) {
        return config("", dropOrphans);
    }

    private static @NotNull KekropDatabaseConfig config(
            @NotNull String prefix, boolean dropOrphans) {
        return new KekropDatabaseConfig(
                "jdbc:x",
                null,
                null,
                null,
                "test",
                prefix,
                10,
                dropOrphans,
                SchemaChangesMode.AUTO);
    }

    private static @NotNull TableMeta table(
            @NotNull String name, @NotNull List<@NotNull AttributeMeta> attributes) {
        return new TableMeta(name, SchemaMode.MANAGED, attributes, List.of());
    }

    private static @NotNull TableMeta table(
            @NotNull String name,
            @NotNull List<@NotNull AttributeMeta> attributes,
            @NotNull List<@NotNull IndexMeta> indexes) {
        return new TableMeta(name, SchemaMode.MANAGED, attributes, indexes);
    }

    private static @NotNull TableMeta manualTable(@NotNull String name) {
        return new TableMeta(name, SchemaMode.MANUAL, List.of(), List.of());
    }

    private static @NotNull AttributeMeta stringAttr(@NotNull String name, boolean notNull) {
        return new AttributeMeta(name, ColumnType.STRING, 255, -1, -1, notNull, null);
    }

    private static @NotNull AttributeMeta stringAttr(
            @NotNull String name, int length, boolean notNull) {
        return new AttributeMeta(name, ColumnType.STRING, length, -1, -1, notNull, null);
    }

    private static @NotNull AttributeMeta referenceAttr(
            @NotNull String name, @NotNull String referenceTable) {
        return new AttributeMeta(name, ColumnType.LONG, -1, -1, -1, true, referenceTable);
    }

    private static @NotNull ActualTable actualTable(
            @NotNull String physicalName, @NotNull List<@NotNull AttributeMeta> attributes) {
        return actualTable(
                physicalName, attributes, IdColumnState.OK, List.of(), List.of(), List.of());
    }

    private static @NotNull ActualTable actualTable(
            @NotNull String physicalName,
            @NotNull List<@NotNull AttributeMeta> attributes,
            @NotNull IdColumnState idState,
            @NotNull List<@NotNull String> unmappableColumns,
            @NotNull List<@NotNull NamedIndex> indexes,
            @NotNull List<@NotNull NamedForeignKey> foreignKeys) {
        TableMeta meta = new TableMeta(physicalName, SchemaMode.MANAGED, attributes, List.of());
        return new ActualTable(
                physicalName, meta, idState, unmappableColumns, indexes, foreignKeys);
    }

    // --- new-table creation ----------------------------------------------------------------------

    @Test
    @DisplayName(
            "a MANAGED table absent from the actual schema is created, with its indexes and "
                    + "foreign keys as separate operations, in that order")
    void createsMissingManagedTableWithIndexesAndForeignKeys() {
        IndexMeta statusIndex = new IndexMeta(List.of("status"), false, "");
        TableMeta orders =
                table(
                        "orders",
                        List.of(
                                stringAttr("status", true),
                                referenceAttr("customer_id", "customers")),
                        List.of(statusIndex));

        RecordingDialect dialect = new RecordingDialect(List.of());
        FakeConnection connection = new FakeConnection();

        SchemaReconciler.reconcile(
                dialect, connection.asConnection(), config(true), List.of(orders));

        List<SchemaOperation> ops = dialect.recordedOperations();
        assertThat(ops).hasSize(3);
        assertThat(ops.getFirst()).isInstanceOf(SchemaOperation.CreateTable.class);
        TableMeta created = ((SchemaOperation.CreateTable) ops.getFirst()).table();
        assertThat(created.name()).isEqualTo("orders");
        assertThat(created.attributes()).isEqualTo(orders.attributes());
        assertThat(created.indexes()).isEmpty();
        assertThat(ops.get(1)).isEqualTo(new SchemaOperation.CreateIndex("orders", statusIndex));
        assertThat(ops.get(2))
                .isEqualTo(new SchemaOperation.AddForeignKey("orders", orders.attributes().get(1)));
    }

    @Test
    @DisplayName(
            "a new table's physical name is prefixed, and the embedded TableMeta carries the "
                    + "physical name too")
    void createsMissingTableUnderConfiguredPrefix() {
        TableMeta users = table("users", List.of());

        RecordingDialect dialect = new RecordingDialect(List.of());
        FakeConnection connection = new FakeConnection();

        SchemaReconciler.reconcile(
                dialect, connection.asConnection(), config("app_", true), List.of(users));

        SchemaOperation.CreateTable created =
                (SchemaOperation.CreateTable) dialect.recordedOperations().getFirst();
        assertThat(created.table().name()).isEqualTo("app_users");
    }

    @Test
    @DisplayName("a table already matching the model produces an empty plan")
    void matchedTableWithNoDivergenceProducesEmptyPlan() {
        AttributeMeta a = stringAttr("a", true);
        TableMeta desired = table("t", List.of(a));
        ActualTable actual = actualTable("t", List.of(a));

        RecordingDialect dialect = new RecordingDialect(List.of(actual));
        FakeConnection connection = new FakeConnection();

        SchemaReconciler.reconcile(
                dialect, connection.asConnection(), config(true), List.of(desired));

        assertThat(dialect.recordedOperations()).isEmpty();
        assertThat(connection.executedSql()).isEmpty();
    }

    // --- column diff matrix ----------------------------------------------------------

    @Test
    @DisplayName("a desired column absent from the actual table is added")
    void columnDiffAddsMissingColumn() {
        AttributeMeta a = stringAttr("a", false);
        TableMeta desired = table("t", List.of(a));
        ActualTable actual = actualTable("t", List.of());

        List<SchemaOperation> ops = reconcileAndRecord(desired, actual, true);

        assertThat(ops).containsExactly(new SchemaOperation.AddColumn("t", a));
    }

    @Test
    @DisplayName(
            "a NOT NULL column absent from an existing table, with no seed value supplied, still "
                    + "takes the plain single-AddColumn path — unchanged from before the seeding triple")
    void columnDiffAddsMissingNotNullColumnWithoutSeed() {
        AttributeMeta version =
                new AttributeMeta("version", ColumnType.LONG, -1, -1, -1, true, null);
        TableMeta desired = table("t", List.of(version));
        ActualTable actual = actualTable("t", List.of());

        List<SchemaOperation> ops = reconcileAndRecord(desired, actual, true, Map.of());

        assertThat(ops).containsExactly(new SchemaOperation.AddColumn("t", version));
    }

    @Test
    @DisplayName(
            "a NOT NULL column absent from an existing table, with a seed value supplied, is added "
                    + "as AddColumn (nullable) -> BackfillColumn -> SetNotNull, in that order")
    void columnDiffAddsMissingNotNullColumnWithSeedAsTriple() {
        AttributeMeta version =
                new AttributeMeta("version", ColumnType.LONG, -1, -1, -1, true, null);
        AttributeMeta nullableVersion =
                new AttributeMeta("version", ColumnType.LONG, -1, -1, -1, false, null);
        TableMeta desired = table("t", List.of(version));
        ActualTable actual = actualTable("t", List.of());

        List<SchemaOperation> ops =
                reconcileAndRecord(
                        desired, actual, true, Map.of(new ColumnSeedKey("t", version), 1L));

        assertThat(ops)
                .containsExactly(
                        new SchemaOperation.AddColumn("t", nullableVersion),
                        new SchemaOperation.BackfillColumn("t", version, 1L),
                        new SchemaOperation.SetNotNull("t", "version"));
    }

    @Test
    @DisplayName(
            "a brand-new table's NOT NULL column still takes the single CreateTable path even with "
                    + "a seed value supplied — the seeding triple never applies to a table that does not yet "
                    + "exist")
    void newTableIgnoresSeedValuesAndTakesSingleCreateTablePath() {
        AttributeMeta version =
                new AttributeMeta("version", ColumnType.LONG, -1, -1, -1, true, null);
        TableMeta desired = table("t", List.of(version));

        List<SchemaOperation> ops =
                reconcileAndRecord(
                        desired, null, true, Map.of(new ColumnSeedKey("t", version), 1L));

        assertThat(ops).hasSize(1);
        assertThat(ops.getFirst()).isInstanceOf(SchemaOperation.CreateTable.class);
        assertThat(((SchemaOperation.CreateTable) ops.getFirst()).table().attributes())
                .containsExactly(version);
    }

    // --- external_id generated backfill ---------------------------------------

    @Test
    @DisplayName(
            "the framework-owned external_id column absent from an existing table is added as "
                    + "AddColumn (nullable) -> BackfillGeneratedExternalId -> SetNotNull, in that order (the generated-value sibling of the literal-seed triple, taken with no "
                    + "seed map involved at all")
    void externalIdColumnAbsentFromExistingTableTakesGeneratedBackfillTriple() {
        AttributeMeta externalId =
                new AttributeMeta(
                        "external_id",
                        ColumnType.STRING,
                        36,
                        -1,
                        -1,
                        true,
                        null,
                        false,
                        false,
                        true,
                        null);
        AttributeMeta nullableExternalId =
                new AttributeMeta("external_id", ColumnType.STRING, 36, -1, -1, false, null);
        TableMeta desired = table("t", List.of(externalId));
        ActualTable actual = actualTable("t", List.of());

        List<SchemaOperation> ops = reconcileAndRecord(desired, actual, true);

        assertThat(ops)
                .containsExactly(
                        new SchemaOperation.AddColumn("t", nullableExternalId),
                        new SchemaOperation.BackfillGeneratedExternalId("t", externalId),
                        new SchemaOperation.SetNotNull("t", "external_id"));
    }

    @Test
    @DisplayName(
            "the external_id column takes the generated-backfill triple even when a columnSeedValues "
                    + "entry happens to also be supplied for it — a literal seed can never express a different "
                    + "value per row, so the marker always takes priority over the seed map")
    void externalIdColumnTakesGeneratedBackfillTripleEvenWithASeedValueSupplied() {
        AttributeMeta externalId =
                new AttributeMeta(
                        "external_id",
                        ColumnType.STRING,
                        36,
                        -1,
                        -1,
                        true,
                        null,
                        false,
                        false,
                        true,
                        null);
        TableMeta desired = table("t", List.of(externalId));
        ActualTable actual = actualTable("t", List.of());

        List<SchemaOperation> ops =
                reconcileAndRecord(
                        desired,
                        actual,
                        true,
                        Map.of(new ColumnSeedKey("t", externalId), "ignored-literal"));

        assertThat(ops)
                .extracting(Object::getClass)
                .containsExactly(
                        SchemaOperation.AddColumn.class,
                        SchemaOperation.BackfillGeneratedExternalId.class,
                        SchemaOperation.SetNotNull.class);
    }

    @Test
    @DisplayName(
            "a brand-new table's external_id column still takes the single CreateTable path — the "
                    + "generated-backfill triple never applies to a table that does not yet exist, exactly like "
                    + "the literal-seed triple")
    void newTableWithExternalIdColumnTakesSingleCreateTablePath() {
        AttributeMeta externalId =
                new AttributeMeta(
                        "external_id",
                        ColumnType.STRING,
                        36,
                        -1,
                        -1,
                        true,
                        null,
                        false,
                        false,
                        true,
                        null);
        TableMeta desired = table("t", List.of(externalId));

        List<SchemaOperation> ops = reconcileAndRecord(desired, null, true);

        assertThat(ops).hasSize(1);
        assertThat(ops.getFirst()).isInstanceOf(SchemaOperation.CreateTable.class);
        assertThat(((SchemaOperation.CreateTable) ops.getFirst()).table().attributes())
                .containsExactly(externalId);
    }

    // --- created_at/updated_at generated backfill ------------------------------------

    @Test
    @DisplayName(
            "the framework-owned created_at column absent from an existing table is added as "
                    + "AddColumn (nullable) -> BackfillGeneratedTimestamp -> SetNotNull, in that order — the timestamp sibling of the external_id generated-backfill triple, taken with no "
                    + "seed map involved at all")
    void createdAtColumnAbsentFromExistingTableTakesGeneratedBackfillTriple() {
        AttributeMeta createdAt =
                new AttributeMeta(
                        "created_at",
                        ColumnType.TIMESTAMP,
                        -1,
                        -1,
                        -1,
                        true,
                        null,
                        true,
                        false,
                        null);
        AttributeMeta nullableCreatedAt =
                new AttributeMeta("created_at", ColumnType.TIMESTAMP, -1, -1, -1, false, null);
        TableMeta desired = table("t", List.of(createdAt));
        ActualTable actual = actualTable("t", List.of());

        List<SchemaOperation> ops = reconcileAndRecord(desired, actual, true);

        assertThat(ops)
                .containsExactly(
                        new SchemaOperation.AddColumn("t", nullableCreatedAt),
                        new SchemaOperation.BackfillGeneratedTimestamp("t", createdAt),
                        new SchemaOperation.SetNotNull("t", "created_at"));
    }

    @Test
    @DisplayName(
            "the framework-owned updated_at column absent from an existing table takes the "
                    + "identical generated-backfill triple as created_at")
    void updatedAtColumnAbsentFromExistingTableTakesGeneratedBackfillTriple() {
        AttributeMeta updatedAt =
                new AttributeMeta(
                        "updated_at",
                        ColumnType.TIMESTAMP,
                        -1,
                        -1,
                        -1,
                        true,
                        null,
                        false,
                        true,
                        null);
        AttributeMeta nullableUpdatedAt =
                new AttributeMeta("updated_at", ColumnType.TIMESTAMP, -1, -1, -1, false, null);
        TableMeta desired = table("t", List.of(updatedAt));
        ActualTable actual = actualTable("t", List.of());

        List<SchemaOperation> ops = reconcileAndRecord(desired, actual, true);

        assertThat(ops)
                .containsExactly(
                        new SchemaOperation.AddColumn("t", nullableUpdatedAt),
                        new SchemaOperation.BackfillGeneratedTimestamp("t", updatedAt),
                        new SchemaOperation.SetNotNull("t", "updated_at"));
    }

    @Test
    @DisplayName(
            "the created_at column takes the generated-backfill triple even when a columnSeedValues "
                    + "entry happens to also be supplied for it — the database's own clock always takes priority "
                    + "over the seed map, exactly like external_id")
    void createdAtColumnTakesGeneratedBackfillTripleEvenWithASeedValueSupplied() {
        AttributeMeta createdAt =
                new AttributeMeta(
                        "created_at",
                        ColumnType.TIMESTAMP,
                        -1,
                        -1,
                        -1,
                        true,
                        null,
                        true,
                        false,
                        null);
        TableMeta desired = table("t", List.of(createdAt));
        ActualTable actual = actualTable("t", List.of());

        List<SchemaOperation> ops =
                reconcileAndRecord(
                        desired,
                        actual,
                        true,
                        Map.of(new ColumnSeedKey("t", createdAt), "ignored-literal"));

        assertThat(ops)
                .extracting(Object::getClass)
                .containsExactly(
                        SchemaOperation.AddColumn.class,
                        SchemaOperation.BackfillGeneratedTimestamp.class,
                        SchemaOperation.SetNotNull.class);
    }

    @Test
    @DisplayName(
            "a brand-new table's created_at column still takes the single CreateTable path — the "
                    + "generated-backfill triple never applies to a table that does not yet exist, exactly like "
                    + "external_id")
    void newTableWithCreatedAtColumnTakesSingleCreateTablePath() {
        AttributeMeta createdAt =
                new AttributeMeta(
                        "created_at",
                        ColumnType.TIMESTAMP,
                        -1,
                        -1,
                        -1,
                        true,
                        null,
                        true,
                        false,
                        null);
        TableMeta desired = table("t", List.of(createdAt));

        List<SchemaOperation> ops = reconcileAndRecord(desired, null, true);

        assertThat(ops).hasSize(1);
        assertThat(ops.getFirst()).isInstanceOf(SchemaOperation.CreateTable.class);
        assertThat(((SchemaOperation.CreateTable) ops.getFirst()).table().attributes())
                .containsExactly(createdAt);
    }

    @Test
    @DisplayName(
            "a NULLABLE column absent from an existing table still takes the plain single-AddColumn "
                    + "path even when a seed value happens to be supplied for it — the seed is consulted "
                    + "only for a desired NOT NULL column, since a nullable addition already has something valid "
                    + "to put in the existing rows (NULL)")
    void columnDiffIgnoresSeedForANullableColumn() {
        AttributeMeta nullableExtra =
                new AttributeMeta("extra", ColumnType.LONG, -1, -1, -1, false, null);
        TableMeta desired = table("t", List.of(nullableExtra));
        ActualTable actual = actualTable("t", List.of());

        List<SchemaOperation> ops =
                reconcileAndRecord(
                        desired, actual, true, Map.of(new ColumnSeedKey("t", nullableExtra), 1L));

        assertThat(ops).containsExactly(new SchemaOperation.AddColumn("t", nullableExtra));
    }

    @Test
    @DisplayName(
            "a NOT NULL column already PRESENT in the actual table never consults the seed map at "
                    + "all — the seeding triple only ever applies to a column genuinely absent from the "
                    + "actual table; an existing column's notNull divergence is still a plain AlterColumnNotNull")
    void columnDiffNeverConsultsSeedForAnAlreadyPresentColumn() {
        AttributeMeta desiredAttr =
                new AttributeMeta("version", ColumnType.LONG, -1, -1, -1, true, null);
        AttributeMeta actualAttr =
                new AttributeMeta("version", ColumnType.LONG, -1, -1, -1, false, null);
        TableMeta desired = table("t", List.of(desiredAttr));
        ActualTable actual = actualTable("t", List.of(actualAttr));

        List<SchemaOperation> ops =
                reconcileAndRecord(
                        desired, actual, true, Map.of(new ColumnSeedKey("t", desiredAttr), 1L));

        assertThat(ops)
                .containsExactly(new SchemaOperation.AlterColumnNotNull("t", "version", true));
    }

    @Test
    @DisplayName(
            "a seed map entry keyed to a structurally different AttributeMeta (same column name, "
                    + "different notNull) simply misses the lookup, degrading to the plain single-AddColumn path "
                    + "on the SAME table — verifies the reconcile()/BackfillColumn javadoc's own claim that "
                    + "a shape mismatch 'misses the map instead of silently seeding an unrelated column', for a "
                    + "genuine within-table near-miss key")
    void seedMapNearMissKeyDegradesToPlainAddColumnOnTheSameTable() {
        AttributeMeta version =
                new AttributeMeta("version", ColumnType.LONG, -1, -1, -1, true, null);
        // Same name/type as `version`, but notNull=false — a plausible stale/mismatched key a
        // caller
        // could accidentally supply (e.g. reusing an earlier draft of the desired shape).
        AttributeMeta staleKey =
                new AttributeMeta("version", ColumnType.LONG, -1, -1, -1, false, null);
        TableMeta desired = table("t", List.of(version));
        ActualTable actual = actualTable("t", List.of());

        List<SchemaOperation> ops =
                reconcileAndRecord(
                        desired, actual, true, Map.of(new ColumnSeedKey("t", staleKey), 1L));

        assertThat(ops).containsExactly(new SchemaOperation.AddColumn("t", version));
    }

    @Test
    @DisplayName(
            "the seed map is qualified by table, not keyed by column SHAPE alone — two DIFFERENT "
                    + "tables each adding a structurally-identical NOT NULL column never consume the SAME map "
                    + "entry, so a table the caller never associated a seed with is not silently seeded. This "
                    + "upholds SchemaReconciler.reconcile(...)'s own javadoc promise that 'a caller supplies the "
                    + "seed alongside the exact column shape it applies to' and that a mismatch 'misses the map "
                    + "instead of silently seeding an unrelated column'; AttributeMeta carries no table "
                    + "identity, so two tables sharing a column shape (a realistic case: the optimistic-"
                    + "locking 'version BIGINT NOT NULL' convention is likely to repeat verbatim across many "
                    + "entity tables) must not collide on the same map entry. Expected: a seed the caller "
                    + "associated only with 'users.version' never backfills 'orders.version' too.")
    void seedMapAppliesAcrossUnrelatedTablesSharingAnIdenticalColumnShape() {
        AttributeMeta versionOnUsers =
                new AttributeMeta("version", ColumnType.LONG, -1, -1, -1, true, null);
        AttributeMeta versionOnOrders =
                new AttributeMeta("version", ColumnType.LONG, -1, -1, -1, true, null);
        TableMeta users = table("users", List.of(versionOnUsers));
        TableMeta orders = table("orders", List.of(versionOnOrders));
        ActualTable actualUsers = actualTable("users", List.of());
        ActualTable actualOrders = actualTable("orders", List.of());

        RecordingDialect dialect = new RecordingDialect(List.of(actualUsers, actualOrders));
        FakeConnection connection = new FakeConnection();

        // The caller intends to seed ONLY users.version — orders.version was never mentioned.
        // Adapted for
        // The seed map is now keyed by ColumnSeedKey
        // (physical table name, column shape) instead of AttributeMeta alone — the map construction
        // changes, the assertion below (never seeding orders.version) stays exactly as written.
        SchemaReconciler.reconcile(
                dialect,
                connection.asConnection(),
                config(true),
                List.of(users, orders),
                Map.of(new ColumnSeedKey("users", versionOnUsers), 1L));

        List<SchemaOperation> ops = dialect.recordedOperations();
        assertThat(ops)
                .as(
                        "a seed keyed for users.version must never backfill the unrelated orders.version, "
                                + "even though the two columns happen to share an identical shape")
                .doesNotContain(new SchemaOperation.BackfillColumn("orders", versionOnOrders, 1L));
    }

    @Test
    @DisplayName(
            "a seed keyed to an EQUAL-but-NOT-"
                    + "IDENTICAL AttributeMeta (a freshly constructed record with the same components, not the "
                    + "exact instance the reconciler sees in the table's own attributes() list) now HITS the "
                    + "lookup and takes the full seeding triple — ColumnSeedKey correlates by ordinary structural "
                    + "equality (physical table name + AttributeMeta's own equals), so a caller no longer needs "
                    + "to preserve object identity with the exact instance in TableMeta#attributes(); an "
                    + "identity-only contract (qualifySeedValuesByTable with an IdentityHashMap) no longer "
                    + "applies.")
    void seedMapMatchesAnEqualButNotIdenticalAttributeMetaKeyOnTheSameTable() {
        AttributeMeta versionInTable =
                new AttributeMeta("version", ColumnType.LONG, -1, -1, -1, true, null);
        AttributeMeta nullableVersion =
                new AttributeMeta("version", ColumnType.LONG, -1, -1, -1, false, null);
        // Structurally EQUAL to versionInTable (same name/type/length/precision/scale/notNull/
        // referenceTable) but a DIFFERENT object — exactly what a caller gets from calling `new
        // AttributeMeta(...)` a second time with the same arguments, instead of reusing the
        // reference
        // already sitting in the TableMeta's own attributes() list.
        AttributeMeta equalButNotIdenticalKey =
                new AttributeMeta("version", ColumnType.LONG, -1, -1, -1, true, null);
        TableMeta desired = table("t", List.of(versionInTable));
        ActualTable actual = actualTable("t", List.of());

        List<SchemaOperation> ops =
                reconcileAndRecord(
                        desired,
                        actual,
                        true,
                        Map.of(new ColumnSeedKey("t", equalButNotIdenticalKey), 1L));

        assertThat(ops)
                .as(
                        "an equal-but-not-identical seed key must still be found and applied as the full "
                                + "seeding triple")
                .containsExactly(
                        new SchemaOperation.AddColumn("t", nullableVersion),
                        new SchemaOperation.BackfillColumn("t", versionInTable, 1L),
                        new SchemaOperation.SetNotNull("t", "version"));
    }

    @Test
    @DisplayName(
            "two DIFFERENT tables that reuse the SAME "
                    + "AttributeMeta object reference for a structurally-identical column (a realistic pattern: "
                    + "a shared/cached 'the version column shape' constant reused across several entities' "
                    + "TableMeta, to avoid rebuilding an identical AttributeMeta per entity) collide on the SAME "
                    + "seed entry again — the identity-correlation fix narrows the collision surface from 'any "
                    + "structurally-equal column, anywhere' to 'any table that happens to hold the exact same "
                    + "AttributeMeta object', but does not close it: a seed the caller associated only with "
                    + "'users.version' still silently backfills 'orders.version' too when both tables share the "
                    + "object reference.")
    void seedMapStillCollidesWhenTwoTablesShareTheSameAttributeMetaInstance() {
        AttributeMeta sharedVersionInstance =
                new AttributeMeta("version", ColumnType.LONG, -1, -1, -1, true, null);
        TableMeta users = table("users", List.of(sharedVersionInstance));
        // orders reuses the EXACT SAME AttributeMeta object — not merely an equal one — as a caller
        // might if a shared "version column" constant/factory is used when building multiple
        // entities'
        // desired TableMeta.
        TableMeta orders = table("orders", List.of(sharedVersionInstance));
        ActualTable actualUsers = actualTable("users", List.of());
        ActualTable actualOrders = actualTable("orders", List.of());

        RecordingDialect dialect = new RecordingDialect(List.of(actualUsers, actualOrders));
        FakeConnection connection = new FakeConnection();

        // The caller intends to seed ONLY users.version. The seed map is now keyed by ColumnSeedKey
        // (physical table name, column
        // shape) instead of AttributeMeta alone — the map construction changes, the assertion below
        // (never seeding orders.version) stays exactly as written.
        SchemaReconciler.reconcile(
                dialect,
                connection.asConnection(),
                config(true),
                List.of(users, orders),
                Map.of(new ColumnSeedKey("users", sharedVersionInstance), 1L));

        List<SchemaOperation> ops = dialect.recordedOperations();
        assertThat(ops)
                .as(
                        "a seed the caller registered for users.version must never backfill orders.version "
                                + "too, even when both tables reference the identical AttributeMeta instance")
                .doesNotContain(
                        new SchemaOperation.BackfillColumn("orders", sharedVersionInstance, 1L));
    }

    @Test
    @DisplayName(
            "registering two DIFFERENT seed values "
                    + "for two DIFFERENT tables' structurally-identical columns is now expressible with an "
                    + "ordinary java.util.Map.of(...) — the same construction style every other test in this "
                    + "class uses — because the key pairs the physical table name with the column shape "
                    + "(ColumnSeedKey), so 'users.version' and 'orders.version' are distinct keys even though "
                    + "their embedded AttributeMeta is .equals(). Map.of(...) never rejects the key as a "
                    + "'duplicate key', and an IdentityHashMap is not needed as a workaround.")
    void seedMapExpressesTwoDifferentValuesForStructurallyIdenticalColumnsWithAnOrdinaryMapOf() {
        AttributeMeta versionOnUsers =
                new AttributeMeta("version", ColumnType.LONG, -1, -1, -1, true, null);
        AttributeMeta versionOnOrders =
                new AttributeMeta("version", ColumnType.LONG, -1, -1, -1, true, null);
        AttributeMeta nullableVersion =
                new AttributeMeta("version", ColumnType.LONG, -1, -1, -1, false, null);
        TableMeta users = table("users", List.of(versionOnUsers));
        TableMeta orders = table("orders", List.of(versionOnOrders));
        ActualTable actualUsers = actualTable("users", List.of());
        ActualTable actualOrders = actualTable("orders", List.of());

        RecordingDialect dialect = new RecordingDialect(List.of(actualUsers, actualOrders));
        FakeConnection connection = new FakeConnection();

        Map<ColumnSeedKey, Object> seeds =
                Map.of(
                        new ColumnSeedKey("users", versionOnUsers), 1L,
                        new ColumnSeedKey("orders", versionOnOrders), 2L);

        SchemaReconciler.reconcile(
                dialect, connection.asConnection(), config(true), List.of(users, orders), seeds);

        List<SchemaOperation> ops = dialect.recordedOperations();
        assertThat(ops)
                .containsExactly(
                        new SchemaOperation.AddColumn("users", nullableVersion),
                        new SchemaOperation.BackfillColumn("users", versionOnUsers, 1L),
                        new SchemaOperation.SetNotNull("users", "version"),
                        new SchemaOperation.AddColumn("orders", nullableVersion),
                        new SchemaOperation.BackfillColumn("orders", versionOnOrders, 2L),
                        new SchemaOperation.SetNotNull("orders", "version"));
    }

    @Test
    @DisplayName(
            "the decisive re-confirmation: two "
                    + "tables with an identical column shape, each registered with its OWN seed value via "
                    + "ordinary Map.of(...), get their OWN independent value regardless of whether they share "
                    + "the exact same AttributeMeta object instance or not — ColumnSeedKey's table-qualification "
                    + "makes the collision impossible by construction, not merely unlikely, for both "
                    + "distinct-but-equal instances and a shared instance")
    void seedMapAppliesIndependentValuesPerTableEvenWhenTheyShareTheSameAttributeMetaInstance() {
        AttributeMeta sharedVersionInstance =
                new AttributeMeta("version", ColumnType.LONG, -1, -1, -1, true, null);
        AttributeMeta nullableVersion =
                new AttributeMeta("version", ColumnType.LONG, -1, -1, -1, false, null);
        // Both tables reference the EXACT SAME AttributeMeta object — the round-2 collision trigger
        // —
        // yet each must still get its own, independently registered seed value.
        TableMeta users = table("users", List.of(sharedVersionInstance));
        TableMeta orders = table("orders", List.of(sharedVersionInstance));
        ActualTable actualUsers = actualTable("users", List.of());
        ActualTable actualOrders = actualTable("orders", List.of());

        RecordingDialect dialect = new RecordingDialect(List.of(actualUsers, actualOrders));
        FakeConnection connection = new FakeConnection();

        Map<ColumnSeedKey, Object> seeds =
                Map.of(
                        new ColumnSeedKey("users", sharedVersionInstance), 1L,
                        new ColumnSeedKey("orders", sharedVersionInstance), 2L);

        SchemaReconciler.reconcile(
                dialect, connection.asConnection(), config(true), List.of(users, orders), seeds);

        List<SchemaOperation> ops = dialect.recordedOperations();
        assertThat(ops)
                .containsExactly(
                        new SchemaOperation.AddColumn("users", nullableVersion),
                        new SchemaOperation.BackfillColumn("users", sharedVersionInstance, 1L),
                        new SchemaOperation.SetNotNull("users", "version"),
                        new SchemaOperation.AddColumn("orders", nullableVersion),
                        new SchemaOperation.BackfillColumn("orders", sharedVersionInstance, 2L),
                        new SchemaOperation.SetNotNull("orders", "version"));
    }

    @Test
    @DisplayName(
            "two NOT NULL columns on the same table, both absent and both seeded, each get their "
                    + "own complete AddColumn->BackfillColumn->SetNotNull triple, and the triples are never "
                    + "interleaved across columns — a SetNotNull for one column must never precede the "
                    + "BackfillColumn of the other, or the rendered plan would be invalid to execute")
    void twoSeededColumnsOnTheSameTableEachGetTheirOwnCompleteTripleInOrder() {
        AttributeMeta version =
                new AttributeMeta("version", ColumnType.LONG, -1, -1, -1, true, null);
        AttributeMeta nullableVersion =
                new AttributeMeta("version", ColumnType.LONG, -1, -1, -1, false, null);
        AttributeMeta revision =
                new AttributeMeta("revision", ColumnType.LONG, -1, -1, -1, true, null);
        AttributeMeta nullableRevision =
                new AttributeMeta("revision", ColumnType.LONG, -1, -1, -1, false, null);
        TableMeta desired = table("t", List.of(version, revision));
        ActualTable actual = actualTable("t", List.of());

        List<SchemaOperation> ops =
                reconcileAndRecord(
                        desired,
                        actual,
                        true,
                        Map.of(
                                new ColumnSeedKey("t", version), 1L,
                                new ColumnSeedKey("t", revision), 2L));

        assertThat(ops)
                .containsExactly(
                        new SchemaOperation.AddColumn("t", nullableVersion),
                        new SchemaOperation.BackfillColumn("t", version, 1L),
                        new SchemaOperation.SetNotNull("t", "version"),
                        new SchemaOperation.AddColumn("t", nullableRevision),
                        new SchemaOperation.BackfillColumn("t", revision, 2L),
                        new SchemaOperation.SetNotNull("t", "revision"));
    }

    @Test
    @DisplayName(
            "a type mismatch is a drop immediately followed by an add — never an in-place alter")
    void columnDiffDropsAndRecreatesOnTypeMismatch() {
        AttributeMeta desiredAttr = stringAttr("a", false);
        AttributeMeta actualAttr = new AttributeMeta("a", ColumnType.INT, -1, -1, -1, false, null);
        TableMeta desired = table("t", List.of(desiredAttr));
        ActualTable actual = actualTable("t", List.of(actualAttr));

        List<SchemaOperation> ops = reconcileAndRecord(desired, actual, true);

        assertThat(ops)
                .containsExactly(
                        new SchemaOperation.DropColumn("t", "a"),
                        new SchemaOperation.AddColumn("t", desiredAttr));
    }

    @Test
    @DisplayName(
            "an actual column with no logical type mapping is a drop + recreate — realistic fixture: "
                    + "such a column is reported ONLY via unmappableColumns(), never also as an actual attribute")
    void columnDiffDropsAndRecreatesOnUnmappableColumn() {
        AttributeMeta attr = stringAttr("a", false);
        TableMeta desired = table("t", List.of(attr));
        ActualTable actual =
                actualTable("t", List.of(), IdColumnState.OK, List.of("a"), List.of(), List.of());

        List<SchemaOperation> ops = reconcileAndRecord(desired, actual, true);

        assertThat(ops)
                .containsExactly(
                        new SchemaOperation.DropColumn("t", "a"),
                        new SchemaOperation.AddColumn("t", attr));
    }

    @Test
    @DisplayName(
            "an unmappable column absent from the model is an orphan too, dropped under "
                    + "schema-drop-orphans = true")
    void unmappableColumnAbsentFromModelIsAnOrphan() {
        AttributeMeta a = stringAttr("a", true);
        TableMeta desired = table("t", List.of(a));
        ActualTable actual =
                actualTable(
                        "t", List.of(a), IdColumnState.OK, List.of("legacy"), List.of(), List.of());

        List<SchemaOperation> ops = reconcileAndRecord(desired, actual, true);

        assertThat(ops).containsExactly(new SchemaOperation.DropColumn("t", "legacy"));
    }

    @Test
    @DisplayName(
            "an unmappable column absent from the model is kept and warned about, never dropped, "
                    + "under schema-drop-orphans = false")
    void unmappableColumnAbsentFromModelIsKeptWhenFlagFalse() {
        AttributeMeta a = stringAttr("a", true);
        TableMeta desired = table("t", List.of(a));
        ActualTable actual =
                actualTable(
                        "t", List.of(a), IdColumnState.OK, List.of("legacy"), List.of(), List.of());

        List<SchemaOperation> ops = reconcileAndRecord(desired, actual, false);

        assertThat(ops).isEmpty();
    }

    @Test
    @DisplayName("a same-type length-only difference is a single AlterColumnLength")
    void columnDiffAltersLengthOnly() {
        AttributeMeta desiredAttr = stringAttr("a", 255, true);
        AttributeMeta actualAttr = stringAttr("a", 100, true);
        TableMeta desired = table("t", List.of(desiredAttr));
        ActualTable actual = actualTable("t", List.of(actualAttr));

        List<SchemaOperation> ops = reconcileAndRecord(desired, actual, true);

        assertThat(ops).containsExactly(new SchemaOperation.AlterColumnLength("t", desiredAttr));
    }

    @Test
    @DisplayName("a notNull-only difference is a single AlterColumnNotNull")
    void columnDiffAltersNotNullOnly() {
        AttributeMeta desiredAttr = stringAttr("a", true);
        AttributeMeta actualAttr = stringAttr("a", false);
        TableMeta desired = table("t", List.of(desiredAttr));
        ActualTable actual = actualTable("t", List.of(actualAttr));

        List<SchemaOperation> ops = reconcileAndRecord(desired, actual, true);

        assertThat(ops).containsExactly(new SchemaOperation.AlterColumnNotNull("t", "a", true));
    }

    @Test
    @DisplayName("both a length and a notNull difference on the same column fire both alters")
    void columnDiffAltersLengthAndNotNullTogether() {
        AttributeMeta desiredAttr = stringAttr("a", 255, true);
        AttributeMeta actualAttr = stringAttr("a", 100, false);
        TableMeta desired = table("t", List.of(desiredAttr));
        ActualTable actual = actualTable("t", List.of(actualAttr));

        List<SchemaOperation> ops = reconcileAndRecord(desired, actual, true);

        assertThat(ops)
                .containsExactly(
                        new SchemaOperation.AlterColumnLength("t", desiredAttr),
                        new SchemaOperation.AlterColumnNotNull("t", "a", true));
    }

    // --- ENUM/STRING physical-type equivalence -----------------------------------

    @Test
    @DisplayName(
            "a desired ENUM(n) column against an actual STRING(n) (varchar) column plans NO "
                    + "operation at all — introspection can "
                    + "only ever report STRING for a varchar, so treating ENUM and STRING as different physical "
                    + "types would drop and recreate the column on every startup, forever, with byte-identical "
                    + "DDL on both sides")
    void columnDiffTreatsEnumAndStringAsTheSamePhysicalColumn() {
        AttributeMeta desiredAttr =
                new AttributeMeta("status", ColumnType.ENUM, 255, -1, -1, true, null);
        AttributeMeta actualAttr = stringAttr("status", 255, true);
        TableMeta desired = table("t", List.of(desiredAttr));
        ActualTable actual = actualTable("t", List.of(actualAttr));

        List<SchemaOperation> ops = reconcileAndRecord(desired, actual, true);

        assertThat(ops).isEmpty();
    }

    @Test
    @DisplayName(
            "the reverse direction — a desired STRING column against an actual ENUM-typed one — is "
                    + "equally a no-op (the decision covers a one-time STRING -> ENUM migration as a "
                    + "consequence, symmetrically)")
    void columnDiffTreatsStringDesiredAgainstEnumActualAsTheSamePhysicalColumn() {
        AttributeMeta desiredAttr = stringAttr("status", 255, true);
        AttributeMeta actualAttr =
                new AttributeMeta("status", ColumnType.ENUM, 255, -1, -1, true, null);
        TableMeta desired = table("t", List.of(desiredAttr));
        ActualTable actual = actualTable("t", List.of(actualAttr));

        List<SchemaOperation> ops = reconcileAndRecord(desired, actual, true);

        assertThat(ops).isEmpty();
    }

    @Test
    @DisplayName(
            "an ENUM/STRING column pair with a genuine length difference still gets its "
                    + "AlterColumnLength — the physical-type exception does not also suppress an ordinary length "
                    + "diff")
    void columnDiffStillAltersLengthForEnumAgainstStringWithDifferentLength() {
        AttributeMeta desiredAttr =
                new AttributeMeta("status", ColumnType.ENUM, 255, -1, -1, true, null);
        AttributeMeta actualAttr = stringAttr("status", 100, true);
        TableMeta desired = table("t", List.of(desiredAttr));
        ActualTable actual = actualTable("t", List.of(actualAttr));

        List<SchemaOperation> ops = reconcileAndRecord(desired, actual, true);

        assertThat(ops).containsExactly(new SchemaOperation.AlterColumnLength("t", desiredAttr));
    }

    @Test
    @DisplayName(
            "a desired ENUM column against an actual column of a genuinely different type (never "
                    + "STRING) is still a drop + recreate, exactly like any other type mismatch")
    void columnDiffStillDropsAndRecreatesEnumAgainstAGenuineTypeMismatch() {
        AttributeMeta desiredAttr =
                new AttributeMeta("status", ColumnType.ENUM, 255, -1, -1, false, null);
        AttributeMeta actualAttr =
                new AttributeMeta("status", ColumnType.INT, -1, -1, -1, false, null);
        TableMeta desired = table("t", List.of(desiredAttr));
        ActualTable actual = actualTable("t", List.of(actualAttr));

        List<SchemaOperation> ops = reconcileAndRecord(desired, actual, true);

        assertThat(ops)
                .containsExactly(
                        new SchemaOperation.DropColumn("t", "status"),
                        new SchemaOperation.AddColumn("t", desiredAttr));
    }

    // --- orphans --------------------------------------------------------------------

    @Test
    @DisplayName("an orphan column is dropped when schema-drop-orphans = true")
    void orphanColumnDroppedWhenFlagTrue() {
        AttributeMeta a = stringAttr("a", true);
        TableMeta desired = table("t", List.of(a));
        ActualTable actual = actualTable("t", List.of(a, stringAttr("legacy", false)));

        List<SchemaOperation> ops = reconcileAndRecord(desired, actual, true);

        assertThat(ops).containsExactly(new SchemaOperation.DropColumn("t", "legacy"));
    }

    @Test
    @DisplayName(
            "an orphan column is kept, producing no operation, when schema-drop-orphans = false")
    void orphanColumnKeptWhenFlagFalse() {
        AttributeMeta a = stringAttr("a", true);
        TableMeta desired = table("t", List.of(a));
        ActualTable actual = actualTable("t", List.of(a, stringAttr("legacy", false)));

        List<SchemaOperation> ops = reconcileAndRecord(desired, actual, false);

        assertThat(ops).isEmpty();
    }

    @Test
    @DisplayName(
            "an orphan table is dropped when schema-drop-orphans = true and the prefix is non-empty")
    void orphanTableDroppedWhenFlagTrue() {
        AttributeMeta a = stringAttr("a", true);
        TableMeta desired = table("known", List.of(a));
        ActualTable knownActual = actualTable("app_known", List.of(a));
        ActualTable orphanActual = actualTable("app_orphan_table", List.of());

        RecordingDialect dialect = new RecordingDialect(List.of(knownActual, orphanActual));
        FakeConnection connection = new FakeConnection();

        SchemaReconciler.reconcile(
                dialect, connection.asConnection(), config("app_", true), List.of(desired));

        assertThat(dialect.recordedOperations())
                .containsExactly(new SchemaOperation.DropTable("app_orphan_table"));
    }

    @Test
    @DisplayName(
            "an orphan table is kept, producing no operation, when schema-drop-orphans = false")
    void orphanTableKeptWhenFlagFalse() {
        AttributeMeta a = stringAttr("a", true);
        TableMeta desired = table("known", List.of(a));
        ActualTable knownActual = actualTable("app_known", List.of(a));
        ActualTable orphanActual = actualTable("app_orphan_table", List.of());

        RecordingDialect dialect = new RecordingDialect(List.of(knownActual, orphanActual));
        FakeConnection connection = new FakeConnection();

        SchemaReconciler.reconcile(
                dialect, connection.asConnection(), config("app_", false), List.of(desired));

        assertThat(dialect.recordedOperations()).isEmpty();
    }

    @Test
    @DisplayName(
            "two orphan tables where one's actual foreign key still points at the other are both "
                    + "droppable regardless of catalog order: every orphan table's own foreign keys are dropped "
                    + "FIRST, as one batch, strictly before any orphan DropTable ("
                    + "drops stay plain/no CASCADE, so relying on drop order alone can fail)")
    void orphanTablesWithAnInterFkAreBothDroppedRegardlessOfCatalogOrder() {
        // "app_orphan_child.owner_id" references "app_orphan_parent" — both removed from the model
        // at
        // once, so BOTH are orphans in this reconcile pass. actualTables below lists the referenced
        // side
        // (parent) FIRST — the worst catalog order for a naive "just drop in catalog order" plan,
        // since a
        // plain (no CASCADE) DROP TABLE on the still-referenced parent would fail while the child's
        // FK is
        // still live.
        NamedForeignKey childToParentFk =
                new NamedForeignKey("app_orphan_child_fk_owner_id", "owner_id", "orphan_parent");
        ActualTable orphanParent = actualTable("app_orphan_parent", List.of());
        ActualTable orphanChild =
                actualTable(
                        "app_orphan_child",
                        List.of(),
                        IdColumnState.OK,
                        List.of(),
                        List.of(),
                        List.of(childToParentFk));

        RecordingDialect dialect = new RecordingDialect(List.of(orphanParent, orphanChild));
        FakeConnection connection = new FakeConnection();

        SchemaReconciler.reconcile(
                dialect, connection.asConnection(), config("app_", true), List.of());

        List<SchemaOperation> ops = dialect.recordedOperations();
        assertThat(ops)
                .containsExactlyInAnyOrder(
                        new SchemaOperation.DropForeignKey(
                                "app_orphan_child", "app_orphan_child_fk_owner_id"),
                        new SchemaOperation.DropTable("app_orphan_parent"),
                        new SchemaOperation.DropTable("app_orphan_child"));

        int dropForeignKeyIndex =
                ops.indexOf(
                        new SchemaOperation.DropForeignKey(
                                "app_orphan_child", "app_orphan_child_fk_owner_id"));
        int dropParentIndex = ops.indexOf(new SchemaOperation.DropTable("app_orphan_parent"));
        int dropChildIndex = ops.indexOf(new SchemaOperation.DropTable("app_orphan_child"));
        assertThat(dropForeignKeyIndex)
                .as("the foreign key must be dropped before EITHER orphan table's own DropTable")
                .isLessThan(dropParentIndex)
                .isLessThan(dropChildIndex);
    }

    // --- empty prefix disables orphan-TABLE dropping -------------------------------

    @Test
    @DisplayName(
            "an orphan table is kept, never dropped, when the configured prefix is explicitly "
                    + "empty — even with schema-drop-orphans = true")
    void orphanTableNeverDroppedWhenPrefixIsExplicitlyEmpty() {
        AttributeMeta a = stringAttr("a", true);
        TableMeta desired = table("known", List.of(a));
        ActualTable knownActual = actualTable("known", List.of(a));
        ActualTable orphanActual = actualTable("some_foreign_table", List.of());

        RecordingDialect dialect = new RecordingDialect(List.of(knownActual, orphanActual));
        FakeConnection connection = new FakeConnection();

        SchemaReconciler.reconcile(
                dialect, connection.asConnection(), config("", true), List.of(desired));

        assertThat(dialect.recordedOperations()).isEmpty();
    }

    @Test
    @DisplayName(
            "orphan column dropping inside a registered MANAGED table is unaffected by an empty "
                    + "prefix (A1 governs orphan TABLES only)")
    void orphanColumnStillDroppedWithEmptyPrefix() {
        AttributeMeta a = stringAttr("a", true);
        TableMeta desired = table("t", List.of(a));
        ActualTable actual = actualTable("t", List.of(a, stringAttr("legacy", false)));

        List<SchemaOperation> ops = reconcileAndRecord(desired, actual, true);

        assertThat(ops).containsExactly(new SchemaOperation.DropColumn("t", "legacy"));
    }

    // --- case-insensitive identifier comparison -------------------------------------

    @Test
    @DisplayName(
            "a physical table name differing only in case from the desired logical name still "
                    + "matches — no CreateTable/DropTable (amendment A2)")
    void tableNameMatchIsCaseInsensitive() {
        AttributeMeta a = stringAttr("a", true);
        TableMeta desired = table("Users", List.of(a));
        ActualTable actual = actualTable("USERS", List.of(a));

        RecordingDialect dialect = new RecordingDialect(List.of(actual));
        FakeConnection connection = new FakeConnection();

        SchemaReconciler.reconcile(
                dialect, connection.asConnection(), config(true), List.of(desired));

        assertThat(dialect.recordedOperations()).isEmpty();
    }

    @Test
    @DisplayName(
            "a physical column name differing only in case from the desired attribute name still "
                    + "matches — no drop + recreate/orphan (amendment A2)")
    void columnNameMatchIsCaseInsensitive() {
        AttributeMeta desiredAttr = stringAttr("createdAt", true);
        AttributeMeta actualAttr = stringAttr("createdat", true);
        TableMeta desired = table("t", List.of(desiredAttr));
        ActualTable actual = actualTable("t", List.of(actualAttr));

        List<SchemaOperation> ops = reconcileAndRecord(desired, actual, true);

        assertThat(ops).isEmpty();
    }

    @Test
    @DisplayName("index/foreign-key column-name comparison is case-insensitive too (amendment A2)")
    void indexAndForeignKeyColumnMatchIsCaseInsensitive() {
        AttributeMeta statusAttr = stringAttr("status", true);
        AttributeMeta fk = referenceAttr("customer_id", "customers");
        IndexMeta desiredIndex = new IndexMeta(List.of("status"), false, "");
        TableMeta desired = table("t", List.of(statusAttr, fk), List.of(desiredIndex));

        // The actual side never carries a referenceTable on its own attributes (ActualTable's own
        // contract — FK truth lives only in foreignKeys()), so this uses a plain matching attribute
        // rather than reusing the desired fk instance.
        AttributeMeta actualFkAttr =
                new AttributeMeta("customer_id", ColumnType.LONG, -1, -1, -1, true, null);
        NamedIndex actualIndex =
                new NamedIndex("ix_status", new IndexMeta(List.of("STATUS"), false, ""));
        NamedForeignKey actualForeignKey =
                new NamedForeignKey("fk_customer", "CUSTOMER_ID", "CUSTOMERS");
        ActualTable actual =
                actualTable(
                        "t",
                        List.of(statusAttr, actualFkAttr),
                        IdColumnState.OK,
                        List.of(),
                        List.of(actualIndex),
                        List.of(actualForeignKey));

        List<SchemaOperation> ops = reconcileAndRecord(desired, actual, true);

        assertThat(ops).isEmpty();
    }

    // Pins DATABASE-INHERITANCE-14, DATABASE-CORE-RECONCILE-4, DATABASE-CORE-RECONCILE-6.
    @Test
    @DisplayName(
            "re-binding a reference column to another target (the same column, a different "
                    + "referenced table) plans exactly one DropForeignKey and one AddForeignKey and never touches "
                    + "the column")
    void reBindingAReferenceColumnReplacesOnlyItsForeignKey() {
        AttributeMeta reboundAttr = referenceAttr("entry_id", "shelf");
        TableMeta desired = table("name", List.of(reboundAttr));
        AttributeMeta actualColumn =
                new AttributeMeta("entry_id", ColumnType.LONG, -1, -1, -1, true, null);
        NamedForeignKey actualForeignKey =
                new NamedForeignKey("fk_name_entry_id", "entry_id", "entry");
        ActualTable actual =
                actualTable(
                        "name",
                        List.of(actualColumn),
                        IdColumnState.OK,
                        List.of(),
                        List.of(),
                        List.of(actualForeignKey));

        List<SchemaOperation> ops = reconcileAndRecord(desired, actual, true);

        assertThat(ops)
                .containsExactlyInAnyOrder(
                        new SchemaOperation.DropForeignKey("name", "fk_name_entry_id"),
                        new SchemaOperation.AddForeignKey("name", reboundAttr));
        assertThat(ops)
                .noneMatch(operation ->
                        operation instanceof SchemaOperation.DropColumn
                                || operation instanceof SchemaOperation.AddColumn);
    }

    // --- every planned column drop invalidates its dependents, plain orphan drops too, not only
    // drop + recreate -----

    @Test
    @DisplayName(
            "a type-mismatch drop + recreate on a column excludes its actual index from the diff: "
                    + "the desired index is (re)created, and no DropIndex is planned for the already-vanished "
                    + "actual one")
    void recreatedColumnExcludesItsIndexFromTheDiff() {
        AttributeMeta desiredAttr = stringAttr("a", false);
        AttributeMeta actualAttr = new AttributeMeta("a", ColumnType.INT, -1, -1, -1, false, null);
        IndexMeta indexOnA = new IndexMeta(List.of("a"), false, "");
        TableMeta desired = table("t", List.of(desiredAttr), List.of(indexOnA));

        NamedIndex actualIndexOnA = new NamedIndex("ix_a", indexOnA);
        ActualTable actual =
                actualTable(
                        "t",
                        List.of(actualAttr),
                        IdColumnState.OK,
                        List.of(),
                        List.of(actualIndexOnA),
                        List.of());

        List<SchemaOperation> ops = reconcileAndRecord(desired, actual, true);

        assertThat(ops)
                .containsExactly(
                        new SchemaOperation.DropColumn("t", "a"),
                        new SchemaOperation.AddColumn("t", desiredAttr),
                        new SchemaOperation.CreateIndex("t", indexOnA));
    }

    @Test
    @DisplayName(
            "a type-mismatch drop + recreate on a column excludes its actual foreign key from the "
                    + "diff: the desired reference is (re)added, and no DropForeignKey is planned for the "
                    + "already-vanished actual one")
    void recreatedColumnExcludesItsForeignKeyFromTheDiff() {
        AttributeMeta desiredFk = referenceAttr("customer_id", "customers");
        AttributeMeta actualMismatched =
                new AttributeMeta("customer_id", ColumnType.STRING, 255, -1, -1, true, null);
        TableMeta desired = table("t", List.of(desiredFk));

        NamedForeignKey actualForeignKey =
                new NamedForeignKey("fk_customer", "customer_id", "customers");
        ActualTable actual =
                actualTable(
                        "t",
                        List.of(actualMismatched),
                        IdColumnState.OK,
                        List.of(),
                        List.of(),
                        List.of(actualForeignKey));

        List<SchemaOperation> ops = reconcileAndRecord(desired, actual, true);

        assertThat(ops)
                .containsExactly(
                        new SchemaOperation.DropColumn("t", "customer_id"),
                        new SchemaOperation.AddColumn("t", desiredFk),
                        new SchemaOperation.AddForeignKey("t", desiredFk));
    }

    @Test
    @DisplayName(
            "a model-field rename (old field carried @Index) drops the orphan column and excludes "
                    + "its actual index from the diff: the new desired index is created, and no DropIndex is "
                    + "planned for the index the orphan-column drop already cascaded away")
    void orphanColumnDropExcludesItsIndexFromTheDiff() {
        AttributeMeta desiredAttr = stringAttr("b", true);
        IndexMeta indexOnB = new IndexMeta(List.of("b"), false, "");
        TableMeta desired = table("t", List.of(desiredAttr), List.of(indexOnB));

        AttributeMeta actualAttr = stringAttr("a", true);
        IndexMeta indexOnA = new IndexMeta(List.of("a"), false, "");
        NamedIndex actualIndexOnA = new NamedIndex("ix_a", indexOnA);
        ActualTable actual =
                actualTable(
                        "t",
                        List.of(actualAttr),
                        IdColumnState.OK,
                        List.of(),
                        List.of(actualIndexOnA),
                        List.of());

        List<SchemaOperation> ops = reconcileAndRecord(desired, actual, true);

        assertThat(ops)
                .containsExactly(
                        new SchemaOperation.AddColumn("t", desiredAttr),
                        new SchemaOperation.DropColumn("t", "a"),
                        new SchemaOperation.CreateIndex("t", indexOnB));
    }

    @Test
    @DisplayName(
            "a model-field rename (old field carried an FK) drops the orphan column and excludes "
                    + "its actual foreign key from the diff: the new desired reference is added, and no "
                    + "DropForeignKey is planned for the constraint the orphan-column drop already cascaded away")
    void orphanColumnDropExcludesItsForeignKeyFromTheDiff() {
        AttributeMeta desiredFk = referenceAttr("b", "customers");
        TableMeta desired = table("t", List.of(desiredFk));

        AttributeMeta actualAttr = new AttributeMeta("a", ColumnType.LONG, -1, -1, -1, true, null);
        NamedForeignKey actualForeignKey = new NamedForeignKey("fk_a", "a", "customers");
        ActualTable actual =
                actualTable(
                        "t",
                        List.of(actualAttr),
                        IdColumnState.OK,
                        List.of(),
                        List.of(),
                        List.of(actualForeignKey));

        List<SchemaOperation> ops = reconcileAndRecord(desired, actual, true);

        assertThat(ops)
                .containsExactly(
                        new SchemaOperation.AddColumn("t", desiredFk),
                        new SchemaOperation.DropColumn("t", "a"),
                        new SchemaOperation.AddForeignKey("t", desiredFk));
    }

    // --- index diff -------------------------------------------------------------------

    @Test
    @DisplayName(
            "indexes are compared by definition, never by name: missing -> create, extra -> drop, "
                    + "changed -> drop + create")
    void indexDiffByDefinition() {
        IndexMeta unchanged = new IndexMeta(List.of("x"), false, "");
        IndexMeta missing = new IndexMeta(List.of("y"), true, "");
        IndexMeta stale = new IndexMeta(List.of("z"), false, "");
        AttributeMeta a = stringAttr("a", true);

        TableMeta desired = table("t", List.of(a), List.of(unchanged, missing));
        ActualTable actual =
                actualTable(
                        "t",
                        List.of(a),
                        IdColumnState.OK,
                        List.of(),
                        List.of(
                                new NamedIndex("ix_stale", stale),
                                new NamedIndex("ix_unchanged", unchanged)),
                        List.of());

        List<SchemaOperation> ops = reconcileAndRecord(desired, actual, true);

        assertThat(ops)
                .containsExactly(
                        new SchemaOperation.DropIndex("t", "ix_stale"),
                        new SchemaOperation.CreateIndex("t", missing));
    }

    // Pins DATABASE-CORE-RECONCILE-6, DATABASE-ANNOTATION-14.
    @Test
    @DisplayName("an unchanged GIN index of either operator class plans nothing")
    void unchangedGinIndexPlansNothing() {
        IndexMeta gin =
                new IndexMeta(
                        List.of("doc"), false, "", IndexMethod.GIN, GinOperatorClass.JSONB_OPS);
        IndexMeta ginPathOps =
                new IndexMeta(
                        List.of("doc"),
                        false,
                        "",
                        IndexMethod.GIN,
                        GinOperatorClass.JSONB_PATH_OPS);
        AttributeMeta doc = new AttributeMeta("doc", ColumnType.JSONB, -1, -1, -1, false, null);

        TableMeta desired = table("t", List.of(doc), List.of(gin));
        ActualTable actual =
                actualTable(
                        "t",
                        List.of(doc),
                        IdColumnState.OK,
                        List.of(),
                        List.of(new NamedIndex("ix_doc", gin)),
                        List.of());
        TableMeta desiredPathOps = table("t2", List.of(doc), List.of(ginPathOps));
        ActualTable actualPathOps =
                actualTable(
                        "t2",
                        List.of(doc),
                        IdColumnState.OK,
                        List.of(),
                        List.of(new NamedIndex("ix_doc2", ginPathOps)),
                        List.of());

        assertThat(reconcileAndRecord(desired, actual, true)).isEmpty();
        assertThat(reconcileAndRecord(desiredPathOps, actualPathOps, true)).isEmpty();
    }

    // Pins DATABASE-CORE-RECONCILE-6, DATABASE-ANNOTATION-14.
    @Test
    @DisplayName(
            "a switch of the operator class, or of the method, plans exactly one DropIndex and one "
                    + "CreateIndex")
    void methodOrOperatorClassChangePlansExactlyOneDropAndOneCreate() {
        IndexMeta ginOps =
                new IndexMeta(
                        List.of("doc"), false, "", IndexMethod.GIN, GinOperatorClass.JSONB_OPS);
        IndexMeta ginPathOps =
                new IndexMeta(
                        List.of("doc"),
                        false,
                        "",
                        IndexMethod.GIN,
                        GinOperatorClass.JSONB_PATH_OPS);
        IndexMeta btree = new IndexMeta(List.of("doc"), false, "");
        AttributeMeta doc = new AttributeMeta("doc", ColumnType.JSONB, -1, -1, -1, false, null);

        ActualTable actualWithOps =
                actualTable(
                        "t",
                        List.of(doc),
                        IdColumnState.OK,
                        List.of(),
                        List.of(new NamedIndex("ix_doc", ginOps)),
                        List.of());
        ActualTable actualWithBtree =
                actualTable(
                        "t",
                        List.of(doc),
                        IdColumnState.OK,
                        List.of(),
                        List.of(new NamedIndex("ix_doc", btree)),
                        List.of());

        assertThat(
                        reconcileAndRecord(
                                table("t", List.of(doc), List.of(ginPathOps)), actualWithOps, true))
                .containsExactly(
                        new SchemaOperation.DropIndex("t", "ix_doc"),
                        new SchemaOperation.CreateIndex("t", ginPathOps));
        assertThat(
                        reconcileAndRecord(
                                table("t", List.of(doc), List.of(ginOps)), actualWithBtree, true))
                .containsExactly(
                        new SchemaOperation.DropIndex("t", "ix_doc"),
                        new SchemaOperation.CreateIndex("t", ginOps));
    }

    @Test
    @DisplayName(
            "two actual indexes with an identical definition are matched one-to-one against desired: "
                    + "only the definition beyond what is still desired is genuinely extra and dropped")
    void duplicateActualIndexesAreMatchedOneToOne() {
        IndexMeta definition = new IndexMeta(List.of("x"), false, "");
        AttributeMeta a = stringAttr("a", true);

        TableMeta desired = table("t", List.of(a), List.of(definition));
        ActualTable actual =
                actualTable(
                        "t",
                        List.of(a),
                        IdColumnState.OK,
                        List.of(),
                        List.of(
                                new NamedIndex("ix_dup1", definition),
                                new NamedIndex("ix_dup2", definition)),
                        List.of());

        List<SchemaOperation> ops = reconcileAndRecord(desired, actual, true);

        assertThat(ops).containsExactly(new SchemaOperation.DropIndex("t", "ix_dup2"));
    }

    // --- foreign-key diff --------------------------------------------------------------

    @Test
    @DisplayName(
            "foreign keys are compared by (column, referencedTable), never by name: missing -> add, "
                    + "extra -> drop, changed -> drop + add")
    void foreignKeyDiffByDefinition() {
        AttributeMeta fk = referenceAttr("customer_id", "customers");
        TableMeta desired = table("t", List.of(fk));
        ActualTable actual =
                actualTable(
                        "t",
                        List.of(fk),
                        IdColumnState.OK,
                        List.of(),
                        List.of(),
                        List.of(new NamedForeignKey("fk_old", "customer_id", "legacy_customers")));

        List<SchemaOperation> ops = reconcileAndRecord(desired, actual, true);

        assertThat(ops)
                .containsExactly(
                        new SchemaOperation.DropForeignKey("t", "fk_old"),
                        new SchemaOperation.AddForeignKey("t", fk));
    }

    // --- foreign-key referenceTable prefix rewrite -----
    // The IT suite (SchemaReconciliationConvergenceIT) covers the planNewTable path
    // live against PostgreSQL under a non-empty prefix, but nothing at the unit level pins
    // diffForeignKeys'
    // OWN prefix rewrite (every existing unit/adversarial test uses an empty prefix, config(true)
    // ==
    // config("", true)) nor a self-referencing foreign key. Both are exercised below.

    @Test
    @DisplayName(
            "a self-referencing foreign key on a brand-new table under a non-empty prefix is added "
                    + "against the table's OWN physical (prefixed) name, not the logical one (planNewTable path)")
    void selfReferencingForeignKeyOnANewTableIsPrefixed() {
        AttributeMeta parentIdFk = referenceAttr("parent_id", "employees");
        TableMeta employees = table("employees", List.of(parentIdFk));

        RecordingDialect dialect = new RecordingDialect(List.of());
        FakeConnection connection = new FakeConnection();

        SchemaReconciler.reconcile(
                dialect, connection.asConnection(), config("app_", true), List.of(employees));

        AttributeMeta expectedFk =
                new AttributeMeta("parent_id", ColumnType.LONG, -1, -1, -1, true, "app_employees");
        assertThat(dialect.recordedOperations())
                .contains(new SchemaOperation.AddForeignKey("app_employees", expectedFk));
    }

    @Test
    @DisplayName(
            "diffForeignKeys() rewrites a newly-desired reference's referenceTable() to the physical "
                    + "(prefixed) name too — not only planNewTable's own AddForeignKey ("
                    + "a table gaining a reference to another table LATER, on an already-existing "
                    + "MANAGED table, under a non-empty prefix)")
    void diffForeignKeysRewritesANewlyDesiredReferenceToThePhysicalNameUnderAPrefix() {
        AttributeMeta actualCustomerIdAttr =
                new AttributeMeta("customer_id", ColumnType.LONG, -1, -1, -1, true, null);
        AttributeMeta desiredFk = referenceAttr("customer_id", "customers");
        TableMeta desired = table("orders", List.of(desiredFk));
        ActualTable actual =
                actualTable(
                        "app_orders",
                        List.of(actualCustomerIdAttr),
                        IdColumnState.OK,
                        List.of(),
                        List.of(),
                        List.of());

        RecordingDialect dialect = new RecordingDialect(List.of(actual));
        FakeConnection connection = new FakeConnection();

        SchemaReconciler.reconcile(
                dialect, connection.asConnection(), config("app_", true), List.of(desired));

        AttributeMeta expectedFk =
                new AttributeMeta(
                        "customer_id", ColumnType.LONG, -1, -1, -1, true, "app_customers");
        assertThat(dialect.recordedOperations())
                .containsExactly(new SchemaOperation.AddForeignKey("app_orders", expectedFk));
    }

    @Test
    @DisplayName(
            "diffForeignKeys() still matches a desired reference against an already-satisfying actual "
                    + "foreign key under a non-empty prefix — matching stays logical-vs-logical (the actual side is "
                    + "already stripped of its prefix by introspection), so no spurious Add/Drop is planned even "
                    + "though the eventual AddForeignKey operation boundary is prefix-aware")
    void diffForeignKeysMatchingStaysLogicalUnderAPrefixSoNoSpuriousOperationIsPlanned() {
        AttributeMeta actualCustomerIdAttr =
                new AttributeMeta("customer_id", ColumnType.LONG, -1, -1, -1, true, null);
        AttributeMeta desiredFk = referenceAttr("customer_id", "customers");
        TableMeta desired = table("orders", List.of(desiredFk));
        NamedForeignKey actualForeignKey =
                new NamedForeignKey("app_orders_fk_customer_id", "customer_id", "customers");
        ActualTable actual =
                actualTable(
                        "app_orders",
                        List.of(actualCustomerIdAttr),
                        IdColumnState.OK,
                        List.of(),
                        List.of(),
                        List.of(actualForeignKey));

        RecordingDialect dialect = new RecordingDialect(List.of(actual));
        FakeConnection connection = new FakeConnection();

        SchemaReconciler.reconcile(
                dialect, connection.asConnection(), config("app_", true), List.of(desired));

        assertThat(dialect.recordedOperations()).isEmpty();
    }

    // --- plan ordering -----------------------------------------------------------------

    @Test
    @DisplayName(
            "the plan orders table creates, then column operations, then index/FK operations, "
                    + "then orphan-table drops last")
    void planOrdersCreatesThenColumnsThenIndexesThenOrphanTableDrops() {
        // A non-empty prefix: an empty one would disable orphan-TABLE dropping outright,
        // and this test specifically pins DropTable's position in the plan.
        AttributeMeta newAttr = stringAttr("a", true);
        TableMeta newTable = table("new_table", List.of(newAttr));

        IndexMeta missingIndex = new IndexMeta(List.of("b"), false, "");
        AttributeMeta existingDesiredAttr = stringAttr("b", false);
        AttributeMeta existingActualAttr =
                stringAttr("b", true); // notNull differs -> AlterColumnNotNull
        TableMeta existingTable =
                table("existing", List.of(existingDesiredAttr), List.of(missingIndex));
        ActualTable existingActual =
                actualTable(
                        "app_existing",
                        List.of(existingActualAttr),
                        IdColumnState.OK,
                        List.of(),
                        List.of(),
                        List.of());

        ActualTable strayActual = actualTable("app_stray", List.of());

        RecordingDialect dialect = new RecordingDialect(List.of(existingActual, strayActual));
        FakeConnection connection = new FakeConnection();

        SchemaReconciler.reconcile(
                dialect,
                connection.asConnection(),
                config("app_", true),
                List.of(newTable, existingTable));

        assertThat(dialect.recordedOperations())
                .extracting(op -> op.getClass().getSimpleName())
                .containsExactly("CreateTable", "AlterColumnNotNull", "CreateIndex", "DropTable");
    }

    // --- rendering and execution
    // ---------------------------------------------------------------------

    @Test
    @DisplayName(
            "every SQL statement Dialect.ddl(...) renders for an operation is executed, in order")
    void executesEveryRenderedStatementInOrder() {
        TableMeta desired = table("t", List.of());
        RecordingDialect dialect =
                new RecordingDialect(
                        List.of(),
                        operation -> List.of("CREATE TABLE t (...)", "COMMENT ON TABLE t"));
        FakeConnection connection = new FakeConnection();

        SchemaReconciler.reconcile(
                dialect, connection.asConnection(), config(true), List.of(desired));

        assertThat(connection.executedSql())
                .containsExactly("CREATE TABLE t (...)", "COMMENT ON TABLE t");
    }

    @Test
    @DisplayName(
            "Dialect.introspect(...) throwing SQLException is wrapped in an addressed "
                    + "KekropDatabaseException")
    void introspectionFailureIsWrapped() {
        RecordingDialect dialect = new RecordingDialect(List.of());
        dialect.failIntrospectionWith(new SQLException("introspection boom"));
        FakeConnection connection = new FakeConnection();

        assertThatThrownBy(() ->
                        SchemaReconciler.reconcile(
                                dialect, connection.asConnection(), config(true), List.of()))
                .isInstanceOf(KekropDatabaseException.class)
                .hasCauseInstanceOf(SQLException.class)
                .hasMessageContaining("introspection");
    }

    @Test
    @DisplayName(
            "a failed DDL statement is wrapped in an addressed KekropDatabaseException carrying the "
                    + "SQL text — open() fails as a consequence")
    void ddlExecutionFailureIsWrapped() {
        TableMeta desired = table("t", List.of());
        RecordingDialect dialect =
                new RecordingDialect(List.of(), operation -> List.of("CREATE TABLE t (...)"));
        FakeConnection connection = new FakeConnection();
        connection.failStatementsWith(new SQLException("ddl boom"));

        assertThatThrownBy(() ->
                        SchemaReconciler.reconcile(
                                dialect, connection.asConnection(), config(true), List.of(desired)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasCauseInstanceOf(SQLException.class)
                .hasMessageContaining("CREATE TABLE t (...)");
    }

    // Pins DATABASE-CORE-RECONCILE-10.
    @Test
    @DisplayName(
            "an unchecked exception from addBatch rolls the plan transaction back, restores the "
                    + "original auto-commit state and propagates")
    void uncheckedFailureFromAddBatchRollsBackAndRestoresAutoCommit() throws SQLException {
        TableMeta desired = table("t", List.of());
        RecordingDialect dialect =
                new RecordingDialect(List.of(), operation -> List.of("CREATE TABLE t (...)"));
        FakeConnection connection = new FakeConnection();
        try (Connection open = connection.asConnection()) {
            open.setAutoCommit(false);
        }
        IllegalStateException failure = new IllegalStateException("addBatch boom");
        connection.failAddBatchWith(failure);

        assertThatThrownBy(() ->
                        SchemaReconciler.reconcile(
                                dialect, connection.asConnection(), config(true), List.of(desired)))
                .isSameAs(failure);

        assertThat(connection.rollbacks()).as("the plan transaction is rolled back").isEqualTo(1);
        assertThat(connection.commits()).as("a failed plan is never committed").isZero();
        assertThat(connection.autoCommit()).as("the original auto-commit state is back").isFalse();
    }

    // Pins DATABASE-CORE-RECONCILE-10.
    @Test
    @DisplayName(
            "an unchecked exception from executeBatch rolls the plan transaction back, restores the "
                    + "original auto-commit state and propagates")
    void uncheckedFailureFromExecuteBatchRollsBackAndRestoresAutoCommit() {
        TableMeta desired = table("t", List.of());
        RecordingDialect dialect =
                new RecordingDialect(List.of(), operation -> List.of("CREATE TABLE t (...)"));
        FakeConnection connection = new FakeConnection();
        IllegalStateException failure = new IllegalStateException("executeBatch boom");
        connection.failExecuteBatchWith(failure);

        assertThatThrownBy(() ->
                        SchemaReconciler.reconcile(
                                dialect, connection.asConnection(), config(true), List.of(desired)))
                .isSameAs(failure);

        assertThat(connection.rollbacks()).as("the plan transaction is rolled back").isEqualTo(1);
        assertThat(connection.commits()).as("a failed plan is never committed").isZero();
        assertThat(connection.autoCommit()).as("the original auto-commit state is back").isTrue();
    }

    // --- orphan warning content -----------------------------------------------

    @Test
    @DisplayName(
            "orphanColumnsWarning(...) names every kept orphan column, and separately calls out "
                    + "the NOT NULL ones")
    void orphanColumnsWarningNamesEveryColumnAndCallsOutNotNullOnes() {
        String withNotNull =
                SchemaReconciler.orphanColumnsWarning(
                        "t", List.of("legacy", "extra"), List.of("extra"));

        assertThat(withNotNull)
                .contains("t")
                .contains("legacy")
                .contains("extra")
                .contains("NOT NULL")
                .contains("schema-drop-orphans=false");

        String withoutNotNull =
                SchemaReconciler.orphanColumnsWarning("t", List.of("legacy"), List.of());

        assertThat(withoutNotNull).contains("legacy").doesNotContain("NOT NULL");
    }

    @Test
    @DisplayName(
            "orphanTablesWarning(...) names every kept orphan table, wording the reason by "
                    + "whichever of A1 (empty prefix) or schema-drop-orphans=false actually applies")
    void orphanTablesWarningNamesEveryTableAndStatesTheReason() {
        String emptyPrefixReason =
                SchemaReconciler.orphanTablesWarning(List.of("foreign_table"), true);
        assertThat(emptyPrefixReason)
                .contains("foreign_table")
                .contains("prefix")
                .contains("empty");

        String flagFalseReason =
                SchemaReconciler.orphanTablesWarning(List.of("orphan_table"), false);
        assertThat(flagFalseReason).contains("orphan_table").contains("schema-drop-orphans=false");
    }

    // --- id fail-fast matrix --------------------------------------------------------

    @Test
    @DisplayName("a matched table with a MISSING id column fails reconciliation fast")
    void idStateMissingFailsFast() {
        AttributeMeta a = stringAttr("a", true);
        TableMeta desired = table("t", List.of(a));
        ActualTable actual =
                actualTable(
                        "t", List.of(a), IdColumnState.MISSING, List.of(), List.of(), List.of());

        RecordingDialect dialect = new RecordingDialect(List.of(actual));
        FakeConnection connection = new FakeConnection();

        assertThatThrownBy(() ->
                        SchemaReconciler.reconcile(
                                dialect, connection.asConnection(), config(true), List.of(desired)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("t")
                .hasMessageContaining("MISSING");
        assertThat(dialect.recordedOperations()).isEmpty();
    }

    @Test
    @DisplayName("a matched table with a MALFORMED id column fails reconciliation fast")
    void idStateMalformedFailsFast() {
        AttributeMeta a = stringAttr("a", true);
        TableMeta desired = table("t", List.of(a));
        ActualTable actual =
                actualTable(
                        "t", List.of(a), IdColumnState.MALFORMED, List.of(), List.of(), List.of());

        RecordingDialect dialect = new RecordingDialect(List.of(actual));
        FakeConnection connection = new FakeConnection();

        assertThatThrownBy(() ->
                        SchemaReconciler.reconcile(
                                dialect, connection.asConnection(), config(true), List.of(desired)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("t")
                .hasMessageContaining("MALFORMED");
    }

    @Test
    @DisplayName("a brand-new table (no actual counterpart) is exempt from the id check")
    void idCheckExemptForNewTable() {
        TableMeta desired = table("t", List.of());

        List<SchemaOperation> ops = reconcileAndRecord(desired, null, true);

        assertThat(ops).hasSize(1);
        assertThat(ops.getFirst()).isInstanceOf(SchemaOperation.CreateTable.class);
    }

    // --- MANUAL skip -------------------------------------------------------------------------

    @Test
    @DisplayName(
            "a MANUAL table is never diffed, never id-checked, and never reported as an orphan, "
                    + "even when its actual counterpart is corrupted")
    void manualTableNeverTouchedAndNeverOrphan() {
        AttributeMeta a = stringAttr("a", true);
        TableMeta managedKnown = table("known", List.of(a));
        TableMeta manualReports = manualTable("reports");
        ActualTable knownActual = actualTable("known", List.of(a));
        ActualTable reportsActual =
                actualTable(
                        "reports",
                        List.of(stringAttr("whatever", true)),
                        IdColumnState.MALFORMED,
                        List.of(),
                        List.of(),
                        List.of());

        RecordingDialect dialect = new RecordingDialect(List.of(knownActual, reportsActual));
        FakeConnection connection = new FakeConnection();

        SchemaReconciler.reconcile(
                dialect,
                connection.asConnection(),
                config(true),
                List.of(managedKnown, manualReports));

        assertThat(dialect.recordedOperations()).isEmpty();
    }

    // --- helper
    // --------------------------------------------------------------------------------------

    private static @NotNull List<@NotNull SchemaOperation> reconcileAndRecord(
            @NotNull TableMeta desired, @Nullable ActualTable actual, boolean dropOrphans) {
        RecordingDialect dialect =
                new RecordingDialect(actual == null ? List.of() : List.of(actual));
        FakeConnection connection = new FakeConnection();

        SchemaReconciler.reconcile(
                dialect, connection.asConnection(), config(dropOrphans), List.of(desired));

        return dialect.recordedOperations();
    }

    /** {@link #reconcileAndRecord(TableMeta, ActualTable, boolean)}, widened with a column-seed source,
     * through the seed-value-aware {@code reconcile} overload — keyed by {@link
     * ColumnSeedKey}. */
    private static @NotNull List<@NotNull SchemaOperation> reconcileAndRecord(
            @NotNull TableMeta desired,
            @Nullable ActualTable actual,
            boolean dropOrphans,
            @NotNull Map<@NotNull ColumnSeedKey, @NotNull Object> columnSeedValues) {
        RecordingDialect dialect =
                new RecordingDialect(actual == null ? List.of() : List.of(actual));
        FakeConnection connection = new FakeConnection();

        SchemaReconciler.reconcile(
                dialect,
                connection.asConnection(),
                config(dropOrphans),
                List.of(desired),
                columnSeedValues);

        return dialect.recordedOperations();
    }

    // --- DATABASE-CORE-ORPHAN-6: always-known physical names are never orphans and never diffed
    // -------------

    @Test
    @DisplayName(
            "an always-known physical name is never planned as an orphan drop, whatever the prefix and "
                    + "the drop-orphans flag, and is neither created nor diffed")
    void alwaysKnownPhysicalNamesAreNeverOrphansAndNeverDiffed() {
        ActualTable history = actualTable("app_schema_history", List.of());
        ActualTable realOrphan = actualTable("app_stray", List.of());

        RecordingDialect dropping = new RecordingDialect(List.of(history, realOrphan));
        SchemaReconciler.reconcile(
                dropping,
                new FakeConnection().asConnection(),
                config("app_", true),
                List.of(),
                Map.of(),
                java.util.Set.of("app_schema_history"));

        assertThat(dropping.recordedOperations())
                .containsExactly(new SchemaOperation.DropTable("app_stray"));

        RecordingDialect noPrefix = new RecordingDialect(List.of(history));
        SchemaReconciler.reconcile(
                noPrefix,
                new FakeConnection().asConnection(),
                config("", true),
                List.of(),
                Map.of(),
                java.util.Set.of("app_schema_history"));

        assertThat(noPrefix.recordedOperations()).isEmpty();
    }
}
