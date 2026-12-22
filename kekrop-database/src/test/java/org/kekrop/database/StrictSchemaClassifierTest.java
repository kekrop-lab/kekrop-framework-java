package org.kekrop.database;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

// Pins DATABASE-STRICT-2, DATABASE-STRICT-3, DATABASE-STRICT-5, DATABASE-STRICT-6.
/**
 * Happy-path/new-code oracle for {@link StrictSchemaClassifier} (shared
 * classification+formatter) — the deep classification matrix and the suggestion-text corpus already live
 * in {@code kekrop-database-core}'s {@code SchemaReconcilerStrictModeTest}, which now exercises this exact
 * code through {@code SchemaReconciler}'s own conversion; this suite pins the classifier directly, against
 * the build-time-safe {@link StrictSchemaOperation} mirror, decoupled from any runtime type.
 */
@DisplayName("StrictSchemaClassifier")
class StrictSchemaClassifierTest {

    @Test
    @DisplayName(
            "DropColumn/DropTable are always destructive; CreateTable/AlterColumnLength are never")
    void baseClassificationMatrix() {
        List<StrictSchemaOperation> plan = List.of();

        assertThat(
                        StrictSchemaClassifier.isDestructive(
                                new StrictSchemaOperation.DropColumn("t", "a"), plan))
                .isTrue();
        assertThat(
                        StrictSchemaClassifier.isDestructive(
                                new StrictSchemaOperation.DropTable("t"), plan))
                .isTrue();
        assertThat(
                        StrictSchemaClassifier.isDestructive(
                                new StrictSchemaOperation.CreateTable("t"), plan))
                .isFalse();
        assertThat(
                        StrictSchemaClassifier.isDestructive(
                                new StrictSchemaOperation.AlterColumnLength("t"), plan))
                .isFalse();
    }

    @Test
    @DisplayName(
            "a nullable AddColumn is never destructive; a NOT NULL AddColumn with no matching drop is")
    void addColumnClassification() {
        List<StrictSchemaOperation> plan =
                List.of(new StrictSchemaOperation.AddColumn("t", "a", true));

        assertThat(
                        StrictSchemaClassifier.isDestructive(
                                new StrictSchemaOperation.AddColumn("t", "a", false), plan))
                .isFalse();
        assertThat(
                        StrictSchemaClassifier.isDestructive(
                                new StrictSchemaOperation.AddColumn("t", "a", true), plan))
                .isTrue();
    }

    @Test
    @DisplayName(
            "a NOT NULL AddColumn paired with a matching DropColumn (type-mismatch drop+recreate) is not "
                    + "destructive on its own — the pairing exclusion")
    void addColumnPairedWithDropColumnIsNotDoubleCounted() {
        StrictSchemaOperation addColumn = new StrictSchemaOperation.AddColumn("t", "a", true);
        StrictSchemaOperation dropColumn = new StrictSchemaOperation.DropColumn("t", "a");
        List<StrictSchemaOperation> plan = List.of(dropColumn, addColumn);

        assertThat(StrictSchemaClassifier.isDestructive(addColumn, plan)).isFalse();
        assertThat(StrictSchemaClassifier.isDestructive(dropColumn, plan)).isTrue();
    }

    @Test
    @DisplayName("suggestEntries: a lone dropped column suggests only drop-column")
    void suggestEntriesForLoneDroppedColumn() {
        StrictSchemaOperation dropColumn = new StrictSchemaOperation.DropColumn("t", "legacy");
        List<StrictSchemaOperation> plan = List.of(dropColumn);

        List<String> suggestions = StrictSchemaClassifier.suggestEntries(plan, List.of(dropColumn));

        assertThat(suggestions).hasSize(1);
        assertThat(suggestions.getFirst())
                .contains("drop-column")
                .contains("table: t")
                .contains("column: legacy");
    }

    @Test
    @DisplayName(
            "suggestEntries: a vanished + appeared column on the same table suggests BOTH rename-column "
                    + "and drop-column")
    void suggestEntriesForRenameCandidate() {
        StrictSchemaOperation dropColumn = new StrictSchemaOperation.DropColumn("t", "name");
        StrictSchemaOperation addColumn =
                new StrictSchemaOperation.AddColumn("t", "full_name", false);
        List<StrictSchemaOperation> plan = List.of(dropColumn, addColumn);

        List<String> suggestions = StrictSchemaClassifier.suggestEntries(plan, List.of(dropColumn));

        assertThat(suggestions).hasSize(2);
        assertThat(suggestions)
                .anySatisfy(s ->
                        assertThat(s)
                                .contains("rename-column")
                                .contains("from: name")
                                .contains("to: full_name"));
        assertThat(suggestions)
                .anySatisfy(s -> assertThat(s).contains("drop-column").contains("column: name"));
    }

    @Test
    @DisplayName(
            "suggestEntries: a same-column DropColumn+AddColumn pair suggests change-type only")
    void suggestEntriesForTypeMismatch() {
        StrictSchemaOperation dropColumn = new StrictSchemaOperation.DropColumn("t", "a");
        StrictSchemaOperation addColumn = new StrictSchemaOperation.AddColumn("t", "a", true);
        List<StrictSchemaOperation> plan = List.of(dropColumn, addColumn);

        List<String> suggestions = StrictSchemaClassifier.suggestEntries(plan, List.of(dropColumn));

        assertThat(suggestions).hasSize(1);
        assertThat(suggestions.getFirst())
                .contains("change-type")
                .contains("table: t")
                .contains("column: a");
    }

    @Test
    @DisplayName(
            "suggestEntries: a dropped orphan table suggests drop-table, plus rename-table for each "
                    + "table created in the same pass")
    void suggestEntriesForDroppedTable() {
        StrictSchemaOperation dropTable = new StrictSchemaOperation.DropTable("old_t");
        StrictSchemaOperation createTable = new StrictSchemaOperation.CreateTable("new_t");
        List<StrictSchemaOperation> plan = List.of(dropTable, createTable);

        List<String> suggestions = StrictSchemaClassifier.suggestEntries(plan, List.of(dropTable));

        assertThat(suggestions).hasSize(2);
        assertThat(suggestions)
                .anySatisfy(s ->
                        assertThat(s)
                                .contains("rename-table")
                                .contains("from: old_t")
                                .contains("to: new_t"));
        assertThat(suggestions)
                .anySatisfy(s -> assertThat(s).contains("drop-table").contains("table: old_t"));
    }

    @Test
    @DisplayName("suggestEntries: a NOT NULL AddColumn with no seed suggests add-column with fill")
    void suggestEntriesForAddColumnNoSeed() {
        StrictSchemaOperation addColumn =
                new StrictSchemaOperation.AddColumn("t", "required_field", true);
        List<StrictSchemaOperation> plan = List.of(addColumn);

        List<String> suggestions = StrictSchemaClassifier.suggestEntries(plan, List.of(addColumn));

        assertThat(suggestions).hasSize(1);
        assertThat(suggestions.getFirst())
                .contains("add-column")
                .contains("column: required_field")
                .contains("fill:");
    }

    @Test
    @DisplayName("describeDestructiveOperation names DropColumn/DropTable/AddColumn precisely")
    void describeDestructiveOperationNamesEachKind() {
        assertThat(
                        StrictSchemaClassifier.describeDestructiveOperation(
                                new StrictSchemaOperation.DropColumn("t", "a")))
                .isEqualTo("drop column 'a' on table 't'");
        assertThat(
                        StrictSchemaClassifier.describeDestructiveOperation(
                                new StrictSchemaOperation.DropTable("t")))
                .isEqualTo("drop table 't'");
        assertThat(
                        StrictSchemaClassifier.describeDestructiveOperation(
                                new StrictSchemaOperation.AddColumn("t", "a", true)))
                .contains("add NOT NULL column 'a'")
                .contains("table 't'");
    }

    @Test
    @DisplayName("describeDestructiveOperation rejects a non-destructive operation")
    void describeDestructiveOperationRejectsNonDestructive() {
        org.assertj.core.api.Assertions.assertThatThrownBy(() ->
                        StrictSchemaClassifier.describeDestructiveOperation(
                                new StrictSchemaOperation.CreateTable("t")))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName(
            "StrictSchemaOperation is sealed and permits exactly the thirteen documented records, each "
                    + "carrying the table name")
    void operationHierarchyIsSealedWithExactlyThirteenRecordMembers() {
        Class<?>[] permitted = StrictSchemaOperation.class.getPermittedSubclasses();

        assertThat(StrictSchemaOperation.class.isSealed()).isTrue();
        assertThat(permitted)
                .extracting(Class::getSimpleName)
                .containsExactlyInAnyOrder(
                        "CreateTable",
                        "AddColumn",
                        "DropColumn",
                        "AlterColumnLength",
                        "AlterColumnNotNull",
                        "BackfillColumn",
                        "BackfillGeneratedExternalId",
                        "SetNotNull",
                        "CreateIndex",
                        "DropIndex",
                        "AddForeignKey",
                        "DropForeignKey",
                        "DropTable");
        assertThat(permitted)
                .allSatisfy(type -> {
                    assertThat(type.isRecord()).isTrue();
                    assertThat(type.getRecordComponents())
                            .extracting(java.lang.reflect.RecordComponent::getName)
                            .contains("table");
                });
    }

    @Test
    @DisplayName("every member other than DropColumn, DropTable and AddColumn is never destructive")
    void everyOtherMemberIsNeverDestructive() {
        List<StrictSchemaOperation> others =
                List.of(
                        new StrictSchemaOperation.CreateTable("t"),
                        new StrictSchemaOperation.AlterColumnLength("t"),
                        new StrictSchemaOperation.AlterColumnNotNull("t"),
                        new StrictSchemaOperation.BackfillColumn("t"),
                        new StrictSchemaOperation.BackfillGeneratedExternalId("t"),
                        new StrictSchemaOperation.SetNotNull("t"),
                        new StrictSchemaOperation.CreateIndex("t"),
                        new StrictSchemaOperation.DropIndex("t"),
                        new StrictSchemaOperation.AddForeignKey("t"),
                        new StrictSchemaOperation.DropForeignKey("t"));

        assertThat(others)
                .allSatisfy(operation ->
                        assertThat(StrictSchemaClassifier.isDestructive(operation, others))
                                .isFalse());
    }

    @Test
    @DisplayName(
            "the AddColumn pairing compares the column name case-insensitively and a drop on another "
                    + "table does not pair")
    void addColumnPairingIsCaseInsensitiveOnColumnAndScopedToTheTable() {
        StrictSchemaOperation addColumn = new StrictSchemaOperation.AddColumn("t", "NAME", true);

        assertThat(
                        StrictSchemaClassifier.isDestructive(
                                addColumn,
                                List.of(
                                        new StrictSchemaOperation.DropColumn("t", "name"),
                                        addColumn)))
                .isFalse();
        assertThat(
                        StrictSchemaClassifier.isDestructive(
                                addColumn,
                                List.of(
                                        new StrictSchemaOperation.DropColumn("other", "name"),
                                        addColumn)))
                .isTrue();
        assertThat(
                        StrictSchemaClassifier.isDestructive(
                                addColumn,
                                List.of(
                                        new StrictSchemaOperation.DropColumn("t", "other"),
                                        addColumn)))
                .isTrue();
    }

    @Test
    @DisplayName(
            "each suggestion is exactly two lines of change-log entry YAML in the documented shape")
    void suggestionsAreTwoLineEntryYamlInTheDocumentedShape() {
        StrictSchemaOperation dropColumn = new StrictSchemaOperation.DropColumn("t", "name");
        StrictSchemaOperation addOne = new StrictSchemaOperation.AddColumn("t", "full_name", false);
        StrictSchemaOperation addTwo =
                new StrictSchemaOperation.AddColumn("t", "display_name", false);
        StrictSchemaOperation dropTable = new StrictSchemaOperation.DropTable("old_t");
        StrictSchemaOperation createTable = new StrictSchemaOperation.CreateTable("new_t");
        StrictSchemaOperation notNullAdd = new StrictSchemaOperation.AddColumn("u", "req", true);
        List<StrictSchemaOperation> plan =
                List.of(dropColumn, addOne, addTwo, dropTable, createTable, notNullAdd);

        List<String> suggestions =
                StrictSchemaClassifier.suggestEntries(
                        plan, List.of(dropColumn, dropTable, notNullAdd));

        assertThat(suggestions)
                .containsExactly(
                        "  - id: rename-t-name-to-full_name\n"
                                + "    rename-column: {table: t, from: name, to: full_name}",
                        "  - id: rename-t-name-to-display_name\n"
                                + "    rename-column: {table: t, from: name, to: display_name}",
                        "  - id: drop-t-name\n    drop-column: {table: t, column: name}",
                        "  - id: rename-old_t-to-new_t\n    rename-table: {from: old_t, to: new_t}",
                        "  - id: drop-old_t\n    drop-table: {table: old_t}",
                        "  - id: add-u-req\n"
                                + "    add-column: {table: u, column: req, fill: \"<constant value or random-uuid>\"}");
        assertThat(suggestions).allSatisfy(s -> assertThat(s.split("\n", -1)).hasSize(2));
    }

    @Test
    @DisplayName(
            "describeDestructiveOperation's rejection says isDestructive's own filtering is broken")
    void describeDestructiveOperationRejectionNamesTheBrokenFiltering() {
        org.assertj.core.api.Assertions.assertThatThrownBy(() ->
                        StrictSchemaClassifier.describeDestructiveOperation(
                                new StrictSchemaOperation.CreateIndex("t")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("isDestructive")
                .hasMessageContaining("broken");
    }
}
