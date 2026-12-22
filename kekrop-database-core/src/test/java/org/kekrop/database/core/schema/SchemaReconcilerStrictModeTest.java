package org.kekrop.database.core.schema;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.SchemaMode;
import org.kekrop.database.core.config.KekropDatabaseConfig;
import org.kekrop.database.core.config.SchemaChangesMode;
import org.kekrop.database.core.metadata.AttributeMeta;
import org.kekrop.database.core.metadata.TableMeta;

// Pins DATABASE-CORE-STRICT-4, DATABASE-CORE-STRICT-5, DATABASE-CORE-STRICT-6,
// DATABASE-CORE-STRICT-7.
/**
 * Bucket-A contract oracle for {@code SchemaReconciler}'s strict-reconciliation gate ({@code DATABASE-CORE-STRICT-1}):
 * the "Strict classification" matrix (every {@code SchemaOperation} kind, including the framework-owned
 * seeding triple and {@code external_id} path staying allowed), the whole-plan refusal
 * ("nothing executed" — {@link RecordingDialect#recordedOperations()} stays empty on a strict refusal,
 * since {@link org.kekrop.database.core.dialect.Dialect#ddl} is never reached), the suggestion text, and
 * {@link SchemaChangesMode#AUTO} staying unchanged. A dedicated class, apart from the already-large
 * {@link SchemaReconcilerTest}, since this suite exercises one orthogonal concern (the mode gate) against
 * plans {@link SchemaReconcilerTest} already builds and asserts for the diff matrix itself.
 */
@DisplayName("SchemaReconciler strict-mode gate")
class SchemaReconcilerStrictModeTest {

    private static @NotNull KekropDatabaseConfig config(
            @NotNull SchemaChangesMode mode, boolean dropOrphans) {
        return config(mode, dropOrphans, "");
    }

    private static @NotNull KekropDatabaseConfig config(
            @NotNull SchemaChangesMode mode, boolean dropOrphans, @NotNull String prefix) {
        return new KekropDatabaseConfig(
                "jdbc:x", null, null, null, "test", prefix, 10, dropOrphans, mode);
    }

    private static @NotNull TableMeta table(
            @NotNull String name, @NotNull List<@NotNull AttributeMeta> attributes) {
        return new TableMeta(name, SchemaMode.MANAGED, attributes, List.of());
    }

    private static @NotNull AttributeMeta stringAttr(@NotNull String name, boolean notNull) {
        return new AttributeMeta(name, ColumnType.STRING, 255, -1, -1, notNull, null);
    }

    private static @NotNull ActualTable actualTable(
            @NotNull String physicalName, @NotNull List<@NotNull AttributeMeta> attributes) {
        TableMeta meta = new TableMeta(physicalName, SchemaMode.MANAGED, attributes, List.of());
        return new ActualTable(
                physicalName, meta, IdColumnState.OK, List.of(), List.of(), List.of());
    }

    // --- allowed without an entry
    // -----------------------------------------------------------------

    @Test
    @DisplayName("a new table (CreateTable + CreateIndex/AddForeignKey) is allowed in strict")
    void createTableIsAllowedInStrict() {
        TableMeta desired = table("t", List.of(stringAttr("a", false)));

        assertThatCode(() -> reconcileStrict(desired, null)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("a new nullable column (AddColumn) is allowed in strict")
    void addNullableColumnIsAllowedInStrict() {
        AttributeMeta a = stringAttr("a", false);
        TableMeta desired = table("t", List.of(a));
        ActualTable actual = actualTable("t", List.of());

        assertThatCode(() -> reconcileStrict(desired, actual)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("widening a column's length (AlterColumnLength) is allowed in strict")
    void widenColumnLengthIsAllowedInStrict() {
        AttributeMeta wide = new AttributeMeta("a", ColumnType.STRING, 500, -1, -1, true, null);
        AttributeMeta narrow = new AttributeMeta("a", ColumnType.STRING, 50, -1, -1, true, null);
        TableMeta desired = table("t", List.of(wide));
        ActualTable actual = actualTable("t", List.of(narrow));

        assertThatCode(() -> reconcileStrict(desired, actual)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName(
            "narrowing a column's length (AlterColumnLength, both directions arbitrated by the "
                    + "database itself) is allowed in strict")
    void narrowColumnLengthIsAllowedInStrict() {
        AttributeMeta narrow = new AttributeMeta("a", ColumnType.STRING, 10, -1, -1, true, null);
        AttributeMeta wide = new AttributeMeta("a", ColumnType.STRING, 255, -1, -1, true, null);
        TableMeta desired = table("t", List.of(narrow));
        ActualTable actual = actualTable("t", List.of(wide));

        assertThatCode(() -> reconcileStrict(desired, actual)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("relaxing NOT NULL (AlterColumnNotNull, notNull=false) is allowed in strict")
    void relaxNotNullIsAllowedInStrict() {
        AttributeMeta relaxed = stringAttr("a", false);
        AttributeMeta strict = stringAttr("a", true);
        TableMeta desired = table("t", List.of(relaxed));
        ActualTable actual = actualTable("t", List.of(strict));

        assertThatCode(() -> reconcileStrict(desired, actual)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName(
            "tightening NOT NULL on an already-present column (AlterColumnNotNull, notNull=true — "
                    + "\"set NOT NULL\") is allowed in strict")
    void tightenNotNullIsAllowedInStrict() {
        AttributeMeta tightened = stringAttr("a", true);
        AttributeMeta relaxed = stringAttr("a", false);
        TableMeta desired = table("t", List.of(tightened));
        ActualTable actual = actualTable("t", List.of(relaxed));

        assertThatCode(() -> reconcileStrict(desired, actual)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("create index / add FK are allowed in strict")
    void createIndexAndAddForeignKeyAreAllowedInStrict() {
        org.kekrop.database.core.metadata.IndexMeta index =
                new org.kekrop.database.core.metadata.IndexMeta(List.of("a"), false, "");
        AttributeMeta reference =
                new AttributeMeta("customer_id", ColumnType.LONG, -1, -1, -1, true, "customers");
        List<AttributeMeta> attributes = List.of(stringAttr("a", false), reference);
        TableMeta desired = new TableMeta("t", SchemaMode.MANAGED, attributes, List.of(index));
        ActualTable actual = actualTable("t", attributes);

        assertThatCode(() -> reconcileStrict(desired, actual)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName(
            "drop + recreate of a changed index/foreign key (no data carried) is "
                    + "allowed in strict")
    void dropAndRecreateIndexIsAllowedInStrict() {
        org.kekrop.database.core.metadata.IndexMeta desiredIndex =
                new org.kekrop.database.core.metadata.IndexMeta(List.of("a"), true, "");
        NamedIndex actualIndex =
                new NamedIndex(
                        "ix_old",
                        new org.kekrop.database.core.metadata.IndexMeta(List.of("a"), false, ""));
        AttributeMeta a = stringAttr("a", true);
        TableMeta desired =
                new TableMeta("t", SchemaMode.MANAGED, List.of(a), List.of(desiredIndex));
        ActualTable actual =
                new ActualTable(
                        "t",
                        new TableMeta("t", SchemaMode.MANAGED, List.of(a), List.of()),
                        IdColumnState.OK,
                        List.of(),
                        List.of(actualIndex),
                        List.of());

        assertThatCode(() -> reconcileStrict(desired, actual)).doesNotThrowAnyException();
    }

    // --- framework-owned, always allowed --------------------------------------------------------

    @Test
    @DisplayName(
            "the seeding triple (AddColumn (nullable) -> BackfillColumn -> SetNotNull) is "
                    + "allowed in strict")
    void seedingTripleIsAllowedInStrict() {
        AttributeMeta version =
                new AttributeMeta("version", ColumnType.LONG, -1, -1, -1, true, null);
        TableMeta desired = table("t", List.of(version));
        ActualTable actual = actualTable("t", List.of());
        Map<SchemaReconciler.ColumnSeedKey, Object> seeds =
                Map.of(new SchemaReconciler.ColumnSeedKey("t", version), 1L);

        RecordingDialect dialect = new RecordingDialect(List.of(actual));
        FakeConnection connection = new FakeConnection();

        assertThatCode(() ->
                        SchemaReconciler.reconcile(
                                dialect,
                                connection.asConnection(),
                                config(SchemaChangesMode.STRICT, true),
                                List.of(desired),
                                seeds))
                .doesNotThrowAnyException();
        assertThat(dialect.recordedOperations()).hasSize(3);
    }

    @Test
    @DisplayName(
            "the external_id path (AddColumn (nullable) -> BackfillGeneratedExternalId -> "
                    + "SetNotNull) is allowed in strict")
    void externalIdPathIsAllowedInStrict() {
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

        assertThatCode(() -> reconcileStrict(desired, actual)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName(
            "the created_at/updated_at path (AddColumn (nullable) -> "
                    + "BackfillGeneratedTimestamp -> SetNotNull) is allowed in strict, exactly like external_id")
    void createdAtColumnPathIsAllowedInStrict() {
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

        assertThatCode(() -> reconcileStrict(desired, actual)).doesNotThrowAnyException();
    }

    // --- destructive
    // -------------------------------------------------------------------------------

    @Test
    @DisplayName(
            "a type mismatch (DropColumn + AddColumn) refuses the WHOLE plan in "
                    + "strict — nothing executed")
    void typeMismatchRefusesInStrict() {
        AttributeMeta desiredAttr = new AttributeMeta("a", ColumnType.LONG, -1, -1, -1, true, null);
        AttributeMeta actualAttr = stringAttr("a", true);
        TableMeta desired = table("t", List.of(desiredAttr));
        ActualTable actual = actualTable("t", List.of(actualAttr));

        assertThatThrownBy(() -> reconcileStrict(desired, actual))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("strict")
                .hasMessageContaining("t")
                .hasMessageContaining("a")
                .hasMessageContaining("change-type");
    }

    @Test
    @DisplayName(
            "a type mismatch on a NOT NULL column is ONE destructive change (change-type), never "
                    + "two — the drop+recreate's own re-add AddColumn half must not ALSO be reported as an "
                    + "unrelated 'NOT NULL column with no seed value' problem, and must not suggest an "
                    + "unrelated add-column/fill entry alongside the correct change-type one")
    void typeMismatchOnNotNullColumnIsOneDestructiveChangeNotTwoWithNoStrayAddColumnSuggestion() {
        AttributeMeta desiredAttr = new AttributeMeta("a", ColumnType.LONG, -1, -1, -1, true, null);
        AttributeMeta actualAttr = stringAttr("a", true);
        TableMeta desired = table("t", List.of(desiredAttr));
        ActualTable actual = actualTable("t", List.of(actualAttr));

        assertThatThrownBy(() -> reconcileStrict(desired, actual))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("1 destructive operation")
                .hasMessageContaining("change-type")
                .hasMessageNotContaining("no seed value to backfill")
                .hasMessageNotContaining("add-column:");
    }

    @Test
    @DisplayName(
            "an orphan column drop (schema-drop-orphans=true) refuses in strict — "
                    + "\"even with schema-drop-orphans on\"")
    void orphanColumnDropRefusesInStrictEvenWithDropOrphansOn() {
        TableMeta desired = table("t", List.of());
        ActualTable actual = actualTable("t", List.of(stringAttr("legacy", false)));

        RecordingDialect dialect = new RecordingDialect(List.of(actual));
        FakeConnection connection = new FakeConnection();

        assertThatThrownBy(() ->
                        SchemaReconciler.reconcile(
                                dialect,
                                connection.asConnection(),
                                config(SchemaChangesMode.STRICT, true),
                                List.of(desired)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("legacy")
                .hasMessageContaining("drop-column");
        assertThat(dialect.recordedOperations())
                .as("strict refusal executes nothing — Dialect.ddl is never called")
                .isEmpty();
    }

    @Test
    @DisplayName(
            "schema-drop-orphans=false keeps the orphan out of the plan entirely — nothing to "
                    + "refuse, strict succeeds")
    void orphanColumnKeptAsWarningNeverBlocksStrict() {
        TableMeta desired = table("t", List.of());
        ActualTable actual = actualTable("t", List.of(stringAttr("legacy", false)));

        RecordingDialect dialect = new RecordingDialect(List.of(actual));
        FakeConnection connection = new FakeConnection();

        assertThatCode(() ->
                        SchemaReconciler.reconcile(
                                dialect,
                                connection.asConnection(),
                                config(SchemaChangesMode.STRICT, false),
                                List.of(desired)))
                .doesNotThrowAnyException();
        assertThat(dialect.recordedOperations()).isEmpty();
    }

    @Test
    @DisplayName(
            "an orphan table drop refuses in strict, naming the table and suggesting drop-table "
                    + "(a non-empty prefix — amendment A1 — so orphan-table dropping is not itself disabled)")
    void orphanTableDropRefusesInStrict() {
        ActualTable orphan = actualTable("app_stray", List.of());

        RecordingDialect dialect = new RecordingDialect(List.of(orphan));
        FakeConnection connection = new FakeConnection();

        assertThatThrownBy(() ->
                        SchemaReconciler.reconcile(
                                dialect,
                                connection.asConnection(),
                                config(SchemaChangesMode.STRICT, true, "app_"),
                                List.of()))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("app_stray")
                .hasMessageContaining("drop-table");
    }

    @Test
    @DisplayName(
            "an orphan table drop under the default prefix refuses with the table-name-prefix "
                    + "sentence after the offenders and before the suggested entries, and still "
                    + "suggests drop-table")
    void orphanTableRefusalNamesTablePrefixSettingWithDefaultPrefix() {
        String prefix = KekropDatabaseConfig.DEFAULT_TABLE_NAME_PREFIX;
        String message = orphanTableRefusalMessage(prefix + "book", prefix);

        assertThat(sentenceBetweenOffendersAndSuggestions(message))
                .contains("database.table-name-prefix")
                .contains(prefix);
        assertThat(message).contains(prefix + "book").contains("drop-table");
    }

    @Test
    @DisplayName(
            "an orphan table drop under a custom prefix names that prefix, not the default one, "
                    + "in the table-name-prefix sentence")
    void orphanTableRefusalNamesTablePrefixSettingWithCustomPrefix() {
        String message = orphanTableRefusalMessage("shop_stray", "shop_");

        assertThat(sentenceBetweenOffendersAndSuggestions(message))
                .contains("database.table-name-prefix")
                .contains("shop_")
                .doesNotContain(KekropDatabaseConfig.DEFAULT_TABLE_NAME_PREFIX);
        assertThat(message).contains("shop_stray").contains("drop-table");
    }

    @Test
    @DisplayName("an orphan column drop refusal does not name the table-name-prefix setting")
    void orphanColumnRefusalDoesNotNameTablePrefixSetting() {
        TableMeta desired = table("t", List.of());
        ActualTable actual = actualTable("t", List.of(stringAttr("legacy", false)));

        assertThatThrownBy(() -> reconcileStrict(desired, actual))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("drop-column")
                .hasMessageNotContaining("table-name-prefix");
    }

    @Test
    @DisplayName("a type mismatch refusal does not name the table-name-prefix setting")
    void typeMismatchRefusalDoesNotNameTablePrefixSetting() {
        AttributeMeta desiredAttr = new AttributeMeta("a", ColumnType.LONG, -1, -1, -1, true, null);
        TableMeta desired = table("t", List.of(desiredAttr));
        ActualTable actual = actualTable("t", List.of(stringAttr("a", true)));

        assertThatThrownBy(() -> reconcileStrict(desired, actual))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("change-type")
                .hasMessageNotContaining("table-name-prefix");
    }

    @Test
    @DisplayName(
            "a NOT NULL column without a seed refusal does not name the table-name-prefix setting")
    void notNullColumnWithoutSeedRefusalDoesNotNameTablePrefixSetting() {
        AttributeMeta notNullNoSeed =
                new AttributeMeta("required_field", ColumnType.LONG, -1, -1, -1, true, null);
        TableMeta desired = table("t", List.of(notNullNoSeed));
        ActualTable actual = actualTable("t", List.of());

        assertThatThrownBy(() -> reconcileStrict(desired, actual))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("add-column")
                .hasMessageNotContaining("table-name-prefix");
    }

    @Test
    @DisplayName(
            "a user NOT NULL column added with no seed value refuses in strict, suggesting "
                    + "add-column with fill")
    void userNotNullAddColumnWithNoSeedRefusesInStrict() {
        AttributeMeta notNullNoSeed =
                new AttributeMeta("required_field", ColumnType.LONG, -1, -1, -1, true, null);
        TableMeta desired = table("t", List.of(notNullNoSeed));
        ActualTable actual = actualTable("t", List.of());

        assertThatThrownBy(() -> reconcileStrict(desired, actual))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("required_field")
                .hasMessageContaining("add-column");
    }

    @Test
    @DisplayName(
            "a vanished + appeared column on the same table suggests BOTH rename-column and "
                    + "drop-column (one suggestion per plausible intent)")
    void vanishedAndAppearedColumnSuggestsBothRenameAndDrop() {
        TableMeta desired = table("t", List.of(stringAttr("full_name", false)));
        ActualTable actual = actualTable("t", List.of(stringAttr("name", false)));

        assertThatThrownBy(() -> reconcileStrict(desired, actual))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("rename-column")
                .hasMessageContaining("from: name")
                .hasMessageContaining("to: full_name")
                .hasMessageContaining("drop-column")
                .hasMessageContaining("column: name");
    }

    // --- auto mode unchanged
    // -----------------------------------------------------------------------

    @Test
    @DisplayName("AUTO mode executes a destructive plan exactly as before strict mode existed")
    void autoModeExecutesDestructivePlanUnchanged() {
        TableMeta desired = table("t", List.of());
        ActualTable actual = actualTable("t", List.of(stringAttr("legacy", false)));

        RecordingDialect dialect = new RecordingDialect(List.of(actual));
        FakeConnection connection = new FakeConnection();

        assertThatCode(() ->
                        SchemaReconciler.reconcile(
                                dialect,
                                connection.asConnection(),
                                config(SchemaChangesMode.AUTO, true),
                                List.of(desired)))
                .doesNotThrowAnyException();
        assertThat(dialect.recordedOperations())
                .containsExactly(new SchemaOperation.DropColumn("t", "legacy"));
    }

    @Test
    @DisplayName(
            "autoModeWarning() names AUTO and that operations execute unconditionally (a caller running in AUTO is told so at every open(), same "
                    + "return-the-text idiom as orphanColumnsWarning()/orphanTablesWarning())")
    void autoModeWarningNamesAutoAndUnconditionalExecution() {
        String warning = SchemaReconciler.autoModeWarning();

        assertThat(warning)
                .contains("AUTO")
                .contains("schema-changes=auto")
                .contains("unconditionally");
    }

    // --- helper
    // --------------------------------------------------------------------------------------

    private static @NotNull String orphanTableRefusalMessage(
            @NotNull String orphanName, @NotNull String prefix) {
        RecordingDialect dialect =
                new RecordingDialect(List.of(actualTable(orphanName, List.of())));
        FakeConnection connection = new FakeConnection();

        KekropDatabaseException refusal =
                catchThrowableOfType(
                        KekropDatabaseException.class,
                        () ->
                                SchemaReconciler.reconcile(
                                        dialect,
                                        connection.asConnection(),
                                        config(SchemaChangesMode.STRICT, true, prefix),
                                        List.of()));
        assertThat(refusal).isNotNull();
        return refusal.getMessage();
    }

    /** The text after the last offender line and before the suggested change-log text. */
    private static @NotNull String sentenceBetweenOffendersAndSuggestions(@NotNull String message) {
        int suggestions = message.indexOf("Suggested change-log entry text");
        int lastOffender = message.lastIndexOf("  - ", suggestions);
        assertThat(suggestions).as("suggestions header present").isPositive();
        assertThat(lastOffender).as("offender list present").isNotNegative();
        int offenderEnd = message.indexOf('\n', lastOffender);
        return message.substring(offenderEnd + 1, suggestions);
    }

    private static void reconcileStrict(@NotNull TableMeta desired, @Nullable ActualTable actual) {
        RecordingDialect dialect =
                new RecordingDialect(actual == null ? List.of() : List.of(actual));
        FakeConnection connection = new FakeConnection();
        SchemaReconciler.reconcile(
                dialect,
                connection.asConnection(),
                config(SchemaChangesMode.STRICT, true),
                List.of(desired));
    }
}
