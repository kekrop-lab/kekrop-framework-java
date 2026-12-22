package org.kekrop.database.core.schema;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.SchemaMode;
import org.kekrop.database.core.config.KekropDatabaseConfig;
import org.kekrop.database.core.config.SchemaChangesMode;
import org.kekrop.database.core.dialect.Dialect;
import org.kekrop.database.core.metadata.AttributeMeta;
import org.kekrop.database.core.metadata.EntityRegistry;
import org.kekrop.database.core.metadata.IndexMeta;
import org.kekrop.database.core.metadata.TableMeta;

// Pins DATABASE-CORE-RECONCILE-8, DATABASE-CORE-RECONCILE-9, DATABASE-CORE-RECONCILE-11,
// DATABASE-CORE-RECONCILE-12, DATABASE-CORE-ORPHAN-3, DATABASE-CORE-ORPHAN-4.
/**
 * Adversarial edge-case coverage for {@link SchemaReconciler}, companion to the Bucket-A
 * oracle {@link SchemaReconcilerTest}: orphan x flag interaction corners not yet pinned (multiple kept
 * orphans, the A1/A3 interaction), case-folding robustness across a full 3-way differently-cased
 * pipeline (A2, "must not double-plan"), the A3 exclusion on the distinct {@code unmappableColumns}
 * orphan branch and on a column carrying BOTH an index and a foreign key, a composite index spanning a
 * recreated column plus an unchanged one, a table mixing a type-mismatch recreate with a plain orphan
 * drop, the diff matrix across every {@link ColumnType} parameter kind (NONE/LENGTH/PRECISION_SCALE),
 * plan ordering under FK cycles between two brand-new tables, a registry mixing {@code MANUAL} and
 * {@code MANAGED} tables against a genuine orphan, the id fail-fast matrix across multiple tables (no
 * partial DDL slips through), the trust-boundary null guards on {@link SchemaReconciler#reconcile} and
 * on a hostile {@link Dialect} returning {@code null}, the public {@link EntityRegistry}-backed overload,
 * an empty registry against a non-empty actual schema and vice versa, and a case-only duplicate actual
 * table name pair from introspection.
 */
@DisplayName("SchemaReconciler adversarial edge cases")
class SchemaReconcilerAdversarialTest {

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

    private static @NotNull AttributeMeta attr(
            @NotNull String name,
            @NotNull ColumnType type,
            int length,
            int precision,
            int scale,
            boolean notNull) {
        return new AttributeMeta(name, type, length, precision, scale, notNull, null);
    }

    private static @NotNull AttributeMeta stringAttr(@NotNull String name, boolean notNull) {
        return new AttributeMeta(name, ColumnType.STRING, 255, -1, -1, notNull, null);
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

    private static @NotNull List<@NotNull SchemaOperation> reconcileAndRecord(
            @NotNull TableMeta desired, @Nullable ActualTable actual, boolean dropOrphans) {
        RecordingDialect dialect =
                new RecordingDialect(actual == null ? List.of() : List.of(actual));
        FakeConnection connection = new FakeConnection();

        SchemaReconciler.reconcile(
                dialect, connection.asConnection(), config(dropOrphans), List.of(desired));

        return dialect.recordedOperations();
    }

    // --- id fail-fast matrix across multiple tables: no partial DDL slips through
    // ------------------

    @Test
    @DisplayName(
            "a MISSING id column on the SECOND of two tables fails reconciliation before any DDL "
                    + "is rendered or executed, even though the first table would have produced operations")
    void idFailFastOnSecondTableAmongMultipleExecutesNoDdlAtAll() {
        AttributeMeta a = stringAttr("a", false);
        TableMeta fineTable = table("fine", List.of(a));
        ActualTable fineActual = actualTable("fine", List.of());

        AttributeMeta b = stringAttr("b", true);
        TableMeta corruptedTable = table("corrupted", List.of(b));
        ActualTable corruptedActual =
                actualTable(
                        "corrupted",
                        List.of(b),
                        IdColumnState.MISSING,
                        List.of(),
                        List.of(),
                        List.of());

        RecordingDialect dialect = new RecordingDialect(List.of(fineActual, corruptedActual));
        FakeConnection connection = new FakeConnection();

        assertThatThrownBy(() ->
                        SchemaReconciler.reconcile(
                                dialect,
                                connection.asConnection(),
                                config(true),
                                List.of(fineTable, corruptedTable)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("corrupted")
                .hasMessageContaining("MISSING");

        assertThat(dialect.recordedOperations()).isEmpty();
        assertThat(connection.executedSql()).isEmpty();
    }

    @Test
    @DisplayName(
            "a MALFORMED id column on the FIRST of two tables fails before the second table is "
                    + "ever diffed or any DDL executed")
    void idFailFastOnFirstTableAmongMultipleNeverReachesTheSecond() {
        AttributeMeta a = stringAttr("a", true);
        TableMeta corruptedTable = table("corrupted", List.of(a));
        ActualTable corruptedActual =
                actualTable(
                        "corrupted",
                        List.of(a),
                        IdColumnState.MALFORMED,
                        List.of(),
                        List.of(),
                        List.of());

        AttributeMeta b = stringAttr("b", false);
        TableMeta fineTable = table("fine", List.of(b));
        ActualTable fineActual = actualTable("fine", List.of());

        RecordingDialect dialect = new RecordingDialect(List.of(corruptedActual, fineActual));
        FakeConnection connection = new FakeConnection();

        assertThatThrownBy(() ->
                        SchemaReconciler.reconcile(
                                dialect,
                                connection.asConnection(),
                                config(true),
                                List.of(corruptedTable, fineTable)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("corrupted")
                .hasMessageContaining("MALFORMED");

        assertThat(dialect.recordedOperations()).isEmpty();
        assertThat(connection.executedSql()).isEmpty();
    }

    // --- orphan x flag interaction corners -----------------------------------------------------

    @Test
    @DisplayName(
            "every kept orphan table is listed when schema-drop-orphans = false, not only the "
                    + "first one encountered")
    void allOrphanTablesAreKeptWhenFlagFalseNotOnlyTheFirst() {
        AttributeMeta a = stringAttr("a", true);
        TableMeta desired = table("known", List.of(a));
        ActualTable knownActual = actualTable("app_known", List.of(a));
        ActualTable orphanOne = actualTable("app_orphan_one", List.of());
        ActualTable orphanTwo = actualTable("app_orphan_two", List.of());

        RecordingDialect dialect = new RecordingDialect(List.of(knownActual, orphanOne, orphanTwo));
        FakeConnection connection = new FakeConnection();

        SchemaReconciler.reconcile(
                dialect, connection.asConnection(), config("app_", false), List.of(desired));

        assertThat(dialect.recordedOperations()).isEmpty();
    }

    @Test
    @DisplayName(
            "an explicitly empty prefix disables orphan-TABLE dropping even when "
                    + "schema-drop-orphans = true, while an orphan COLUMN inside a matched table is still "
                    + "dropped in the very same reconciliation run (A1 governs tables only)")
    void emptyPrefixDisablesOrphanTableDropWhileOrphanColumnStillDropsInTheSameRun() {
        AttributeMeta a = stringAttr("a", true);
        TableMeta desired = table("known", List.of(a));
        ActualTable knownActualWithOrphanColumn =
                actualTable("known", List.of(a, stringAttr("legacy_column", false)));
        ActualTable orphanTable = actualTable("some_foreign_table", List.of());

        RecordingDialect dialect =
                new RecordingDialect(List.of(knownActualWithOrphanColumn, orphanTable));
        FakeConnection connection = new FakeConnection();

        SchemaReconciler.reconcile(
                dialect, connection.asConnection(), config("", true), List.of(desired));

        assertThat(dialect.recordedOperations())
                .containsExactly(new SchemaOperation.DropColumn("known", "legacy_column"));
    }

    // --- case-folding robustness: must not double-plan across a full 3-way-cased pipeline ----

    @Test
    @DisplayName(
            "a prefixed table name matches case-insensitively even when the prefix itself "
                    + "differs in case from how the dialect reports it back")
    void tableNameMatchIsCaseInsensitiveAcrossAPrefixedPhysicalName() {
        AttributeMeta a = stringAttr("a", true);
        TableMeta desired = table("Users", List.of(a));
        ActualTable actual = actualTable("APP_users", List.of(a));

        RecordingDialect dialect = new RecordingDialect(List.of(actual));
        FakeConnection connection = new FakeConnection();

        SchemaReconciler.reconcile(
                dialect, connection.asConnection(), config("app_", true), List.of(desired));

        assertThat(dialect.recordedOperations()).isEmpty();
    }

    @Test
    @DisplayName(
            "a type-mismatch drop + recreate on a column whose desired, actual, index-column and "
                    + "foreign-key-column spellings ALL differ only in case still excludes the stale index/FK "
                    + "and creates exactly one fresh pair — no double DropIndex/DropForeignKey and no missed "
                    + "exclusion from the 3-way case mismatch")
    void recreatedColumnAcrossThreeDifferentCasingsStillExcludesItsIndexAndForeignKey() {
        AttributeMeta desiredAttr = referenceAttr("UserId", "customers");
        IndexMeta desiredIndex = new IndexMeta(List.of("UserId"), false, "");
        TableMeta desired = table("t", List.of(desiredAttr), List.of(desiredIndex));

        // Actual reports the column, the index column, and the FK column each in yet another casing
        // —
        // a type mismatch (STRING instead of LONG) drives the drop + recreate.
        AttributeMeta actualMismatched =
                new AttributeMeta("userid", ColumnType.STRING, 255, -1, -1, true, null);
        NamedIndex actualIndex =
                new NamedIndex("ix_userid", new IndexMeta(List.of("USERID"), false, ""));
        NamedForeignKey actualForeignKey = new NamedForeignKey("fk_userid", "UserID", "CUSTOMERS");
        ActualTable actual =
                actualTable(
                        "t",
                        List.of(actualMismatched),
                        IdColumnState.OK,
                        List.of(),
                        List.of(actualIndex),
                        List.of(actualForeignKey));

        List<SchemaOperation> ops = reconcileAndRecord(desired, actual, true);

        assertThat(ops)
                .containsExactly(
                        new SchemaOperation.DropColumn("t", "UserId"),
                        new SchemaOperation.AddColumn("t", desiredAttr),
                        new SchemaOperation.CreateIndex("t", desiredIndex),
                        new SchemaOperation.AddForeignKey("t", desiredAttr));
    }

    // --- A3 widening on the distinct unmappableColumns() orphan branch
    // -----------------------------

    @Test
    @DisplayName(
            "an unmappable orphan column's own index is excluded from the diff too (A3 widening "
                    + "applies to the unmappableColumns() orphan branch, not only the ordinary attribute orphan "
                    + "branch already covered by the Bucket-A oracle)")
    void unmappableOrphanColumnDropExcludesItsIndexFromTheDiff() {
        AttributeMeta keep = stringAttr("keep", true);
        TableMeta desired = table("t", List.of(keep));

        IndexMeta indexOnLegacy = new IndexMeta(List.of("legacy"), false, "");
        NamedIndex actualIndexOnLegacy = new NamedIndex("ix_legacy", indexOnLegacy);
        ActualTable actual =
                actualTable(
                        "t",
                        List.of(keep),
                        IdColumnState.OK,
                        List.of("legacy"),
                        List.of(actualIndexOnLegacy),
                        List.of());

        List<SchemaOperation> ops = reconcileAndRecord(desired, actual, true);

        assertThat(ops).containsExactly(new SchemaOperation.DropColumn("t", "legacy"));
    }

    @Test
    @DisplayName(
            "an unmappable orphan column's own foreign key is excluded from the diff too (A3 "
                    + "widening on the unmappableColumns() orphan branch)")
    void unmappableOrphanColumnDropExcludesItsForeignKeyFromTheDiff() {
        AttributeMeta keep = stringAttr("keep", true);
        TableMeta desired = table("t", List.of(keep));

        NamedForeignKey actualForeignKeyOnLegacy =
                new NamedForeignKey("fk_legacy", "legacy", "customers");
        ActualTable actual =
                actualTable(
                        "t",
                        List.of(keep),
                        IdColumnState.OK,
                        List.of("legacy"),
                        List.of(),
                        List.of(actualForeignKeyOnLegacy));

        List<SchemaOperation> ops = reconcileAndRecord(desired, actual, true);

        assertThat(ops).containsExactly(new SchemaOperation.DropColumn("t", "legacy"));
    }

    // --- A3: an index AND a foreign key both sitting on the very same dropped column
    // ---------------

    @Test
    @DisplayName(
            "a single dropped column carrying BOTH an actual index and an actual foreign key has "
                    + "both excluded from the diff; both are recreated fresh, with no DropIndex/DropForeignKey "
                    + "planned for either")
    void droppingOneColumnExcludesBothItsIndexAndItsForeignKeyFromTheDiff() {
        AttributeMeta desiredFk = referenceAttr("customer_id", "customers");
        IndexMeta desiredIndex = new IndexMeta(List.of("customer_id"), false, "");
        TableMeta desired = table("t", List.of(desiredFk), List.of(desiredIndex));

        AttributeMeta actualMismatched =
                new AttributeMeta("customer_id", ColumnType.STRING, 255, -1, -1, true, null);
        NamedIndex actualIndex =
                new NamedIndex("ix_customer", new IndexMeta(List.of("customer_id"), false, ""));
        NamedForeignKey actualForeignKey =
                new NamedForeignKey("fk_customer", "customer_id", "customers");
        ActualTable actual =
                actualTable(
                        "t",
                        List.of(actualMismatched),
                        IdColumnState.OK,
                        List.of(),
                        List.of(actualIndex),
                        List.of(actualForeignKey));

        List<SchemaOperation> ops = reconcileAndRecord(desired, actual, true);

        assertThat(ops)
                .containsExactly(
                        new SchemaOperation.DropColumn("t", "customer_id"),
                        new SchemaOperation.AddColumn("t", desiredFk),
                        new SchemaOperation.CreateIndex("t", desiredIndex),
                        new SchemaOperation.AddForeignKey("t", desiredFk));
    }

    // --- A3: a composite index spanning a recreated column plus an unchanged column
    // -----------------

    @Test
    @DisplayName(
            "a composite index spanning a recreated column plus an otherwise-unchanged column is "
                    + "excluded wholesale and recreated fresh — the unchanged column alone does not save it "
                    + "from the cascade")
    void compositeIndexSpanningRecreatedAndUnchangedColumnIsRecreatedWhole() {
        AttributeMeta desiredA = stringAttr("a", false); // recreated: type mismatch below
        AttributeMeta desiredB = stringAttr("b", true); // unchanged
        IndexMeta compositeIndex = new IndexMeta(List.of("a", "b"), false, "");
        TableMeta desired = table("t", List.of(desiredA, desiredB), List.of(compositeIndex));

        AttributeMeta actualAMismatched =
                new AttributeMeta("a", ColumnType.INT, -1, -1, -1, false, null);
        AttributeMeta actualBUnchanged = stringAttr("b", true);
        NamedIndex actualComposite = new NamedIndex("ix_ab", compositeIndex);
        ActualTable actual =
                actualTable(
                        "t",
                        List.of(actualAMismatched, actualBUnchanged),
                        IdColumnState.OK,
                        List.of(),
                        List.of(actualComposite),
                        List.of());

        List<SchemaOperation> ops = reconcileAndRecord(desired, actual, true);

        assertThat(ops)
                .containsExactly(
                        new SchemaOperation.DropColumn("t", "a"),
                        new SchemaOperation.AddColumn("t", desiredA),
                        new SchemaOperation.CreateIndex("t", compositeIndex));
    }

    // --- A3: recreate + plain orphan drop mixed in ONE table, each with its own index
    // ---------------

    @Test
    @DisplayName(
            "a table mixing a type-mismatch recreate on one column with a plain orphan drop on "
                    + "another excludes EACH column's own index independently — neither cascade leaks into the "
                    + "other column's diff")
    void recreateAndOrphanDropInSameTableEachExcludesItsOwnIndex() {
        AttributeMeta recreated = stringAttr("recreated_col", false); // type mismatch below
        AttributeMeta keep = stringAttr("keep", true);
        IndexMeta indexOnRecreated = new IndexMeta(List.of("recreated_col"), false, "");
        TableMeta desired = table("t", List.of(recreated, keep), List.of(indexOnRecreated));

        AttributeMeta actualRecreatedMismatched =
                new AttributeMeta("recreated_col", ColumnType.INT, -1, -1, -1, false, null);
        AttributeMeta actualKeep = stringAttr("keep", true);
        AttributeMeta actualOrphan = stringAttr("orphan_col", false);
        NamedIndex actualIndexOnRecreated = new NamedIndex("ix_recreated", indexOnRecreated);
        NamedIndex actualIndexOnOrphan =
                new NamedIndex("ix_orphan", new IndexMeta(List.of("orphan_col"), false, ""));
        ActualTable actual =
                actualTable(
                        "t",
                        List.of(actualRecreatedMismatched, actualKeep, actualOrphan),
                        IdColumnState.OK,
                        List.of(),
                        List.of(actualIndexOnRecreated, actualIndexOnOrphan),
                        List.of());

        List<SchemaOperation> ops = reconcileAndRecord(desired, actual, true);

        assertThat(ops)
                .containsExactly(
                        new SchemaOperation.DropColumn("t", "recreated_col"),
                        new SchemaOperation.AddColumn("t", recreated),
                        new SchemaOperation.DropColumn("t", "orphan_col"),
                        new SchemaOperation.CreateIndex("t", indexOnRecreated));
        // Neither ix_recreated nor ix_orphan is ever the target of a DropIndex — both are excluded
        // by
        // the A3 cascade, each on the strength of its OWN column's drop, not the other's.
        assertThat(ops).noneMatch(SchemaOperation.DropIndex.class::isInstance);
    }

    // --- diff matrix across every ColumnType parameter kind
    // ----------------------------------------

    @Test
    @DisplayName(
            "every NONE-parameter-kind ColumnType with matching -1/-1/-1 length/precision/scale "
                    + "on both sides produces an empty plan — no spurious AlterColumnLength")
    void noneKindTypesWithInapplicableParamsOnBothSidesProduceNoAlter() {
        for (ColumnType type : ColumnType.values()) {
            if (type.parameterKind() != ColumnType.ParameterKind.NONE) {
                continue;
            }
            AttributeMeta desired = attr("a", type, -1, -1, -1, true);
            TableMeta desiredTable = table("t", List.of(desired));
            ActualTable actual = actualTable("t", List.of(desired));

            List<SchemaOperation> ops = reconcileAndRecord(desiredTable, actual, true);

            assertThat(ops).as("type %s should produce no operation", type).isEmpty();
        }
    }

    @Test
    @DisplayName(
            "a DECIMAL precision-only difference (scale unchanged) is a single AlterColumnLength")
    void decimalPrecisionOnlyDifferenceIsSingleAlterColumnLength() {
        AttributeMeta desiredAttr = attr("amount", ColumnType.DECIMAL, -1, 19, 4, true);
        AttributeMeta actualAttr = attr("amount", ColumnType.DECIMAL, -1, 10, 4, true);
        TableMeta desired = table("t", List.of(desiredAttr));
        ActualTable actual = actualTable("t", List.of(actualAttr));

        List<SchemaOperation> ops = reconcileAndRecord(desired, actual, true);

        assertThat(ops).containsExactly(new SchemaOperation.AlterColumnLength("t", desiredAttr));
    }

    @Test
    @DisplayName(
            "a DECIMAL scale-only difference (precision unchanged) is a single AlterColumnLength")
    void decimalScaleOnlyDifferenceIsSingleAlterColumnLength() {
        AttributeMeta desiredAttr = attr("amount", ColumnType.DECIMAL, -1, 19, 4, true);
        AttributeMeta actualAttr = attr("amount", ColumnType.DECIMAL, -1, 19, 2, true);
        TableMeta desired = table("t", List.of(desiredAttr));
        ActualTable actual = actualTable("t", List.of(actualAttr));

        List<SchemaOperation> ops = reconcileAndRecord(desired, actual, true);

        assertThat(ops).containsExactly(new SchemaOperation.AlterColumnLength("t", desiredAttr));
    }

    @Test
    @DisplayName(
            "a DECIMAL with BOTH precision and scale differing is still a SINGLE AlterColumnLength, "
                    + "never two")
    void decimalPrecisionAndScaleBothDifferingIsStillOneAlterColumnLength() {
        AttributeMeta desiredAttr = attr("amount", ColumnType.DECIMAL, -1, 19, 4, true);
        AttributeMeta actualAttr = attr("amount", ColumnType.DECIMAL, -1, 10, 2, true);
        TableMeta desired = table("t", List.of(desiredAttr));
        ActualTable actual = actualTable("t", List.of(actualAttr));

        List<SchemaOperation> ops = reconcileAndRecord(desired, actual, true);

        assertThat(ops)
                .hasSize(1)
                .containsExactly(new SchemaOperation.AlterColumnLength("t", desiredAttr));
    }

    @Test
    @DisplayName(
            "a logical type change against every other ColumnType is always a drop + recreate, "
                    + "never an in-place alter")
    void typeChangeAgainstEveryOtherKindIsDropAndRecreate() {
        for (ColumnType desiredType : ColumnType.values()) {
            ColumnType actualType =
                    desiredType == ColumnType.INT ? ColumnType.LONG : ColumnType.INT;

            AttributeMeta desiredAttr = attr("a", desiredType, -1, -1, -1, true);
            AttributeMeta actualAttr = attr("a", actualType, -1, -1, -1, true);
            TableMeta desired = table("t", List.of(desiredAttr));
            ActualTable actual = actualTable("t", List.of(actualAttr));

            List<SchemaOperation> ops = reconcileAndRecord(desired, actual, true);

            assertThat(ops)
                    .as("desired type %s vs actual type %s", desiredType, actualType)
                    .containsExactly(
                            new SchemaOperation.DropColumn("t", "a"),
                            new SchemaOperation.AddColumn("t", desiredAttr));
        }
    }

    // Pins DATABASE-CORE-RECONCILE-23, DATABASE-CORE-RECONCILE-24.
    @Test
    @DisplayName(
            "TEXT to JSONB and JSONB to TEXT are each a drop + recreate in auto mode, and an unchanged "
                    + "JSONB column plans nothing")
    void jsonbTypeChangeIsDropAndRecreateAndAnUnchangedJsonbColumnPlansNothing() {
        AttributeMeta jsonb = attr("doc", ColumnType.JSONB, -1, -1, -1, true);
        AttributeMeta text = attr("doc", ColumnType.TEXT, -1, -1, -1, true);

        List<SchemaOperation> toJsonb =
                reconcileAndRecord(
                        table("t", List.of(jsonb)), actualTable("t", List.of(text)), true);
        List<SchemaOperation> toText =
                reconcileAndRecord(
                        table("t", List.of(text)), actualTable("t", List.of(jsonb)), true);
        List<SchemaOperation> unchanged =
                reconcileAndRecord(
                        table("t", List.of(jsonb)), actualTable("t", List.of(jsonb)), true);

        assertThat(toJsonb)
                .containsExactly(
                        new SchemaOperation.DropColumn("t", "doc"),
                        new SchemaOperation.AddColumn("t", jsonb));
        assertThat(toText)
                .containsExactly(
                        new SchemaOperation.DropColumn("t", "doc"),
                        new SchemaOperation.AddColumn("t", text));
        assertThat(unchanged).isEmpty();
    }

    // --- plan ordering: FK cycles between two brand-new tables
    // --------------------------------------

    @Test
    @DisplayName(
            "two brand-new tables with cyclic foreign keys pointing at each other still order "
                    + "BOTH CreateTable operations before EITHER AddForeignKey operation")
    void twoNewTablesWithCyclicForeignKeysBothCreatesPrecedeBothForeignKeyAdds() {
        AttributeMeta aToB = referenceAttr("b_id", "b");
        TableMeta tableA = table("a", List.of(aToB));
        AttributeMeta bToA = referenceAttr("a_id", "a");
        TableMeta tableB = table("b", List.of(bToA));

        RecordingDialect dialect = new RecordingDialect(List.of());
        FakeConnection connection = new FakeConnection();

        SchemaReconciler.reconcile(
                dialect, connection.asConnection(), config(true), List.of(tableA, tableB));

        List<SchemaOperation> ops = dialect.recordedOperations();
        int lastCreateTableIndex = lastIndexOfType(ops, SchemaOperation.CreateTable.class);
        int firstAddForeignKeyIndex = firstIndexOfType(ops, SchemaOperation.AddForeignKey.class);

        assertThat(ops).filteredOn(SchemaOperation.CreateTable.class::isInstance).hasSize(2);
        assertThat(ops).filteredOn(SchemaOperation.AddForeignKey.class::isInstance).hasSize(2);
        assertThat(lastCreateTableIndex).isLessThan(firstAddForeignKeyIndex);
    }

    @Test
    @DisplayName(
            "an existing table's newly-desired foreign key to a brand-new table is still ordered "
                    + "after that new table's CreateTable")
    void existingTableForeignKeyToABrandNewTableIsOrderedAfterItsCreate() {
        AttributeMeta newFk = referenceAttr("customer_id", "customers");
        TableMeta newTable = table("customers", List.of());
        TableMeta existingTable = table("orders", List.of(newFk));
        ActualTable existingActual =
                actualTable("orders", List.of(), IdColumnState.OK, List.of(), List.of(), List.of());

        RecordingDialect dialect = new RecordingDialect(List.of(existingActual));
        FakeConnection connection = new FakeConnection();

        SchemaReconciler.reconcile(
                dialect, connection.asConnection(), config(true), List.of(existingTable, newTable));

        List<SchemaOperation> ops = dialect.recordedOperations();
        int createTableIndex = firstIndexOfType(ops, SchemaOperation.CreateTable.class);
        int addForeignKeyIndex = firstIndexOfType(ops, SchemaOperation.AddForeignKey.class);

        assertThat(createTableIndex).isGreaterThanOrEqualTo(0);
        assertThat(addForeignKeyIndex).isGreaterThan(createTableIndex);
    }

    private static int firstIndexOfType(
            @NotNull List<SchemaOperation> ops, @NotNull Class<?> type) {
        for (int i = 0; i < ops.size(); i++) {
            if (type.isInstance(ops.get(i))) {
                return i;
            }
        }
        return -1;
    }

    private static int lastIndexOfType(@NotNull List<SchemaOperation> ops, @NotNull Class<?> type) {
        int last = -1;
        for (int i = 0; i < ops.size(); i++) {
            if (type.isInstance(ops.get(i))) {
                last = i;
            }
        }
        return last;
    }

    // --- MANUAL mixed with MANAGED, alongside a genuine orphan
    // --------------------------------------

    @Test
    @DisplayName(
            "a MANUAL table is never orphaned alongside a genuine orphan table under "
                    + "schema-drop-orphans = true and a non-empty prefix — only the genuine orphan is dropped")
    void manualTableNeverOrphanedAlongsideAGenuineOrphanTable() {
        AttributeMeta a = stringAttr("a", true);
        TableMeta managedKnown = table("known", List.of(a));
        TableMeta manualReports = manualTable("reports");

        ActualTable knownActual = actualTable("app_known", List.of(a));
        ActualTable reportsActual =
                actualTable(
                        "app_reports",
                        List.of(stringAttr("whatever", true)),
                        IdColumnState.MALFORMED,
                        List.of(),
                        List.of(),
                        List.of());
        ActualTable strayActual = actualTable("app_stray", List.of());

        RecordingDialect dialect =
                new RecordingDialect(List.of(knownActual, reportsActual, strayActual));
        FakeConnection connection = new FakeConnection();

        SchemaReconciler.reconcile(
                dialect,
                connection.asConnection(),
                config("app_", true),
                List.of(managedKnown, manualReports));

        assertThat(dialect.recordedOperations())
                .containsExactly(new SchemaOperation.DropTable("app_stray"));
    }

    @Test
    @DisplayName(
            "a MANUAL table's actual column mismatches never surface as column operations, even "
                    + "when a sibling MANAGED table in the same run genuinely needs a column alter")
    void manualTableColumnMismatchNeverDiffedAlongsideAManagedTableAlter() {
        AttributeMeta desiredManagedAttr = stringAttr("x", true);
        TableMeta managed = table("managed", List.of(desiredManagedAttr));
        TableMeta manual = manualTable("manual");

        ActualTable managedActual =
                actualTable("managed", List.of(stringAttr("x", false))); // notNull differs
        ActualTable manualActual =
                actualTable("manual", List.of(stringAttr("totally_different", true)));

        RecordingDialect dialect = new RecordingDialect(List.of(managedActual, manualActual));
        FakeConnection connection = new FakeConnection();

        SchemaReconciler.reconcile(
                dialect, connection.asConnection(), config(true), List.of(managed, manual));

        assertThat(dialect.recordedOperations())
                .containsExactly(new SchemaOperation.AlterColumnNotNull("managed", "x", true));
    }

    // --- trust-boundary null guards
    // ------------------------------------------------------------------

    @Test
    @DisplayName("reconcile(...) rejects a null dialect with a named NullPointerException")
    @SuppressWarnings("DataFlowIssue") // intentional null to a @NotNull param, asserting fail-fast
    // (INFRA-SUPPRESS-9)
    void reconcileRejectsNullDialect() {
        FakeConnection connection = new FakeConnection();

        assertThatThrownBy(() ->
                        SchemaReconciler.reconcile(
                                null, connection.asConnection(), config(true), List.of()))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("dialect");
    }

    @Test
    @DisplayName("reconcile(...) rejects a null connection with a named NullPointerException")
    @SuppressWarnings("DataFlowIssue") // intentional null to a @NotNull param, asserting fail-fast
    // (INFRA-SUPPRESS-9)
    void reconcileRejectsNullConnection() {
        RecordingDialect dialect = new RecordingDialect(List.of());

        assertThatThrownBy(() -> SchemaReconciler.reconcile(dialect, null, config(true), List.of()))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("connection");
    }

    @Test
    @DisplayName("reconcile(...) rejects a null config with a named NullPointerException")
    @SuppressWarnings("DataFlowIssue") // intentional null to a @NotNull param, asserting fail-fast
    // (INFRA-SUPPRESS-9)
    void reconcileRejectsNullConfig() {
        RecordingDialect dialect = new RecordingDialect(List.of());
        FakeConnection connection = new FakeConnection();

        assertThatThrownBy(() ->
                        SchemaReconciler.reconcile(
                                dialect, connection.asConnection(), null, List.of()))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("config");
    }

    @Test
    @DisplayName(
            "reconcile(...) rejects a null desiredTables list with a named NullPointerException")
    @SuppressWarnings("DataFlowIssue") // intentional null to a @NotNull param, asserting fail-fast
    // (INFRA-SUPPRESS-9)
    void reconcileRejectsNullDesiredTablesList() {
        RecordingDialect dialect = new RecordingDialect(List.of());
        FakeConnection connection = new FakeConnection();

        // Explicit cast: SchemaReconciler.reconcile
        // now has two distinct 4-arg overloads (this List<TableMeta> one and the newer
        // Set<String> alwaysKnownPhysicalNames one) - a bare null literal is ambiguous between
        // them.
        assertThatThrownBy(() ->
                        SchemaReconciler.reconcile(
                                dialect,
                                connection.asConnection(),
                                config(true),
                                (List<TableMeta>) null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("desiredTables");
    }

    @Test
    @DisplayName(
            "a null element inside an otherwise non-null desiredTables list fails fast rather than "
                    + "propagating an NPE deep inside the diff loop")
    void reconcileRejectsNullElementInsideDesiredTablesList() {
        RecordingDialect dialect = new RecordingDialect(List.of());
        FakeConnection connection = new FakeConnection();
        List<TableMeta> withNullElement =
                new ArrayList<>(Arrays.asList(table("t", List.of()), null));

        assertThatThrownBy(() ->
                        SchemaReconciler.reconcile(
                                dialect, connection.asConnection(), config(true), withNullElement))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("desiredTables element");
    }

    @Test
    @DisplayName(
            "a hostile Dialect.introspect(...) returning null (bypassing its own @NotNull contract "
                    + "at runtime) fails fast with an addressed NullPointerException rather than an NPE deep "
                    + "inside the diff loop")
    void hostileDialectIntrospectReturningNullFailsFast() {
        HostileDialect dialect = new HostileDialect(HostileDialect.Misbehavior.NULL_INTROSPECT);
        FakeConnection connection = new FakeConnection();

        assertThatThrownBy(() ->
                        SchemaReconciler.reconcile(
                                dialect, connection.asConnection(), config(true), List.of()))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("introspect");
    }

    @Test
    @DisplayName(
            "a hostile Dialect.ddl(...) returning null (bypassing its own @NotNull contract at "
                    + "runtime) fails fast with an addressed NullPointerException rather than an NPE deep "
                    + "inside statement execution")
    void hostileDialectDdlReturningNullFailsFast() {
        HostileDialect dialect = new HostileDialect(HostileDialect.Misbehavior.NULL_DDL);
        FakeConnection connection = new FakeConnection();
        TableMeta desired = table("t", List.of());

        assertThatThrownBy(() ->
                        SchemaReconciler.reconcile(
                                dialect, connection.asConnection(), config(true), List.of(desired)))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("ddl");
    }

    // --- the public EntityRegistry-backed overload, never exercised by the Bucket-A oracle
    // -----------

    private static final class DelegationProbeEntity implements KekropEntity {}

    @Test
    @DisplayName(
            "the public 2-arg reconcile(dialect, connection, config) overload delegates to "
                    + "EntityRegistry.all() — a registered entity is genuinely diffed, not silently skipped")
    void publicOverloadDelegatesToEntityRegistryAll() {
        AttributeMeta a = stringAttr("a", false);
        TableMeta desired = table("delegation_probe", List.of(a));
        EntityRegistry.register(DelegationProbeEntity.class, desired);

        ActualTable actual = actualTable("delegation_probe", List.of());
        RecordingDialect dialect = new RecordingDialect(List.of(actual));
        FakeConnection connection = new FakeConnection();

        SchemaReconciler.reconcile(dialect, connection.asConnection(), config(true));

        // EntityRegistry is static, process-wide state; the module-wide, autodetected
        // EntityRegistryResetExtension only clears it once this whole test class is done,
        // not before/between its own tests, so other tables this class itself might otherwise
        // register
        // could still be present here — this asserts only that OUR entity was genuinely diffed,
        // never
        // that the recorded plan is exhaustive over the whole registry.
        assertThat(dialect.recordedOperations())
                .contains(new SchemaOperation.AddColumn("delegation_probe", a));
    }

    // --- empty registry x non-empty actual schema, and vice versa
    // -------------------------------------

    @Test
    @DisplayName(
            "an empty registry against a non-empty actual schema drops every actual table as an "
                    + "orphan (prefix non-empty, schema-drop-orphans = true)")
    void emptyRegistryWithNonEmptyActualDropsEveryActualTableAsOrphan() {
        ActualTable orphanOne = actualTable("app_orphan_one", List.of());
        ActualTable orphanTwo = actualTable("app_orphan_two", List.of());

        RecordingDialect dialect = new RecordingDialect(List.of(orphanOne, orphanTwo));
        FakeConnection connection = new FakeConnection();

        SchemaReconciler.reconcile(
                dialect, connection.asConnection(), config("app_", true), List.of());

        assertThat(dialect.recordedOperations())
                .containsExactlyInAnyOrder(
                        new SchemaOperation.DropTable("app_orphan_one"),
                        new SchemaOperation.DropTable("app_orphan_two"));
    }

    @Test
    @DisplayName(
            "a non-empty registry against a completely empty actual schema creates every table, "
                    + "with no false orphan reported")
    void nonEmptyRegistryWithEmptyActualSchemaCreatesEveryTable() {
        TableMeta tableA = table("a", List.of(stringAttr("x", true)));
        TableMeta tableB = table("b", List.of(stringAttr("y", true)));

        RecordingDialect dialect = new RecordingDialect(List.of());
        FakeConnection connection = new FakeConnection();

        SchemaReconciler.reconcile(
                dialect, connection.asConnection(), config(true), List.of(tableA, tableB));

        assertThat(dialect.recordedOperations())
                .filteredOn(SchemaOperation.CreateTable.class::isInstance)
                .hasSize(2);
        assertThat(dialect.recordedOperations())
                .noneMatch(SchemaOperation.DropTable.class::isInstance);
    }

    // --- a case-only duplicate actual table name pair from introspection
    // ------------------------------

    @Test
    @DisplayName(
            "two actual tables whose physical names differ only in case, and both genuinely match "
                    + "no desired table, are BOTH planned for dropping (each keeps its own actual physical name) "
                    + "— a duplicate normalized name never causes one of them to be silently skipped as an "
                    + "orphan")
    void twoCaseOnlyDuplicateOrphanActualTablesAreBothDropped() {
        ActualTable lower = actualTable("app_orphan", List.of());
        ActualTable upper = actualTable("APP_ORPHAN", List.of());

        RecordingDialect dialect = new RecordingDialect(List.of(lower, upper));
        FakeConnection connection = new FakeConnection();

        SchemaReconciler.reconcile(
                dialect, connection.asConnection(), config("app_", true), List.of());

        assertThat(dialect.recordedOperations())
                .containsExactlyInAnyOrder(
                        new SchemaOperation.DropTable("app_orphan"),
                        new SchemaOperation.DropTable("APP_ORPHAN"));
    }

    @Test
    @DisplayName(
            "when two actual tables' physical names differ only in case and ONE of them matches a "
                    + "desired table, the diff is run against exactly one of the two candidates (whichever the "
                    + "dialect reported LAST) and neither candidate is ever also reported as an orphan — pinning "
                    + "the current last-one-wins selection so a future change to it is a deliberate decision, "
                    + "not a silent behaviour change")
    void caseOnlyDuplicateActualTablesOneMatchingIsDiffedAgainstTheLastReportedCandidateOnly() {
        AttributeMeta a = stringAttr("a", true);
        TableMeta desired = table("known", List.of(a));

        // "known" matches with no divergence; "KNOWN" (reported LAST) carries an orphan column. Per
        // the
        // by-physical-name index map (LinkedHashMap#put on a normalized key), the LAST entry wins
        // the
        // lookup used for diffing.
        ActualTable firstCandidate = actualTable("known", List.of(a));
        ActualTable lastCandidate = actualTable("KNOWN", List.of(a, stringAttr("legacy", false)));

        RecordingDialect dialect = new RecordingDialect(List.of(firstCandidate, lastCandidate));
        FakeConnection connection = new FakeConnection();

        SchemaReconciler.reconcile(
                dialect, connection.asConnection(), config(true), List.of(desired));

        // Diffed against lastCandidate ("KNOWN"), which carries the orphan column -> one
        // DropColumn.
        // Every generated operation carries the DESIRED table's own physical name ("known"), never
        // the
        // matched actual candidate's own casing — consistent with every column operation elsewhere
        // in
        // this diff. Neither "known" nor "KNOWN" is ALSO reported as an orphan TABLE (both
        // normalize to
        // a known name).
        assertThat(dialect.recordedOperations())
                .containsExactly(new SchemaOperation.DropColumn("known", "legacy"));
    }
}
