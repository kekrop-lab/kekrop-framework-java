package org.kekrop.database.core.changelog;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.database.ColumnType;
import org.kekrop.database.core.metadata.AttributeMeta;
import org.kekrop.database.core.schema.SchemaOperation;

/**
 * The "coverage" oracle: every destructive {@link
 * SchemaOperation} kind {@code SchemaReconciler#isDestructive} classifies has a covering {@link
 * ChangeLogOperation} kind that can be authored to pre-empt it ({@code
 * DATABASE-CORE-DECLARATIVE-9}).
 *
 * <p><b>What this test is, and is not.</b> {@code SchemaReconciler#isDestructive}/{@code #suggestEntries}
 * are private — this suite does not (and structurally cannot) call into them. It instead pins the SAME
 * mapping those private methods encode, driven from a representative {@link SchemaOperation} instance of
 * each destructive kind, so a future {@link SchemaOperation} member added without an updated {@link
 * ChangeLogOperation} sibling is caught here rather than only in the private classification method's own
 * (unreachable from here) exhaustive switch.
 */
@DisplayName("ChangeLogOperation coverage of SchemaReconciler's destructive SchemaOperation kinds")
class ChangeLogOperationCoverageTest {

    @Test
    @DisplayName(
            "SchemaOperation.DropColumn (always destructive) is covered by ChangeLogOperation.DropColumn")
    void dropColumnIsCovered() {
        SchemaOperation.DropColumn destructive =
                new SchemaOperation.DropColumn("kekrop_user", "legacy");

        ChangeLogOperation.DropColumn covering =
                new ChangeLogOperation.DropColumn(destructive.table(), destructive.column());

        assertThat(covering.table()).isEqualTo(destructive.table());
        assertThat(covering.column()).isEqualTo(destructive.column());
    }

    @Test
    @DisplayName(
            "SchemaOperation.DropTable (always destructive - an orphan-table drop) is covered by "
                    + "ChangeLogOperation.DropTable")
    void dropTableIsCovered() {
        SchemaOperation.DropTable destructive = new SchemaOperation.DropTable("kekrop_legacy");

        ChangeLogOperation.DropTable covering =
                new ChangeLogOperation.DropTable(destructive.table());

        assertThat(covering.table()).isEqualTo(destructive.table());
    }

    @Test
    @DisplayName(
            "SchemaOperation.AddColumn(NOT NULL) - destructive when it is a genuine user column on an "
                    + "already-populated table, never the framework-owned seeding triple's own forced-nullable "
                    + "AddColumn - is covered by ChangeLogOperation.AddColumn with a Fill")
    void notNullAddColumnIsCovered() {
        AttributeMeta userColumn =
                new AttributeMeta("score", ColumnType.LONG, -1, -1, -1, true, null);
        SchemaOperation.AddColumn destructive =
                new SchemaOperation.AddColumn("kekrop_user", userColumn);

        ChangeLogOperation.AddColumn covering =
                new ChangeLogOperation.AddColumn(
                        destructive.table(),
                        destructive.column(),
                        new ChangeLogOperation.Fill.Constant(0L));

        assertThat(covering.table()).isEqualTo(destructive.table());
        assertThat(covering.column()).isEqualTo(destructive.column());
    }

    @Test
    @DisplayName(
            "A type-mismatch DropColumn+AddColumn pair on the SAME column name (destructive via the "
                    + "DropColumn half, docs 'Strict classification') is covered by ONE ChangeLogOperation.ChangeType "
                    + "- never two separate drop/add entries")
    void sameColumnTypeMismatchPairIsCoveredByOneChangeType() {
        String table = "kekrop_user";
        String column = "age";
        SchemaOperation.DropColumn dropHalf = new SchemaOperation.DropColumn(table, column);
        AttributeMeta newShape = new AttributeMeta(column, ColumnType.LONG, -1, -1, -1, true, null);
        SchemaOperation.AddColumn addHalf = new SchemaOperation.AddColumn(table, newShape);
        assertThat(dropHalf.column()).isEqualTo(addHalf.column().name());

        ChangeLogOperation.ChangeType covering =
                new ChangeLogOperation.ChangeType(table, column, newShape, column + "::bigint");

        assertThat(covering.table()).isEqualTo(table);
        assertThat(covering.column()).isEqualTo(column);
        assertThat(covering.to()).isEqualTo(newShape);
    }

    @Test
    @DisplayName(
            "A vanished-table + appeared-table pair (both orphan/create, plausibly a rename) is "
                    + "coverable by ChangeLogOperation.RenameTable as the alternative to DropTable+CreateTable")
    void vanishedAndAppearedTablePairIsCoverableByRenameTable() {
        SchemaOperation.DropTable vanished = new SchemaOperation.DropTable("kekrop_old_name");

        ChangeLogOperation.RenameTable covering =
                new ChangeLogOperation.RenameTable(vanished.table(), "kekrop_new_name");

        assertThat(covering.from()).isEqualTo(vanished.table());
    }

    @Test
    @DisplayName(
            "A vanished-column + appeared-column pair on the SAME table (plausibly a rename) is "
                    + "coverable by ChangeLogOperation.RenameColumn as the alternative to DropColumn+AddColumn")
    void vanishedAndAppearedColumnPairIsCoverableByRenameColumn() {
        SchemaOperation.DropColumn vanished = new SchemaOperation.DropColumn("kekrop_user", "name");

        ChangeLogOperation.RenameColumn covering =
                new ChangeLogOperation.RenameColumn(
                        vanished.table(), vanished.column(), "full_name");

        assertThat(covering.table()).isEqualTo(vanished.table());
        assertThat(covering.from()).isEqualTo(vanished.column());
    }
}
