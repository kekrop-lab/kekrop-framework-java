package org.kekrop.database.core.changelog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.core.metadata.AttributeMeta;

// Pins DATABASE-CORE-DECLARATIVE-2, DATABASE-CORE-DECLARATIVE-3, DATABASE-CORE-DECLARATIVE-4,
// DATABASE-CORE-EVOLUTION-5.
/**
 * Bucket-A contract oracle for {@link ChangeLogOperation}: the
 * declarative operation kinds' own field shapes and constructor-level validation — the semantics {@code
 * kekrop-database-postgres}'s own SQL rendering builds on. Structural equality (a plain Java {@code
 * record}) is this hierarchy's own canonical form: two operations built from the same field values are
 * {@code equals}, which is the "checksum stability" property at this layer — the actual checksum
 * VALUE is computed elsewhere, never by this hierarchy itself (mirrors {@link
 * ChangeLogEntry.RawStatement}'s own "checksum supplied, never computed" shape).
 */
@DisplayName("ChangeLogOperation contract")
class ChangeLogOperationTest {

    private static final AttributeMeta STRING_COLUMN =
            new AttributeMeta("name", ColumnType.STRING, 255, -1, -1, true, null);
    private static final AttributeMeta UUID_COLUMN =
            new AttributeMeta("public_id", ColumnType.UUID, -1, -1, -1, true, null);
    private static final AttributeMeta LONG_COLUMN =
            new AttributeMeta("counter", ColumnType.LONG, -1, -1, -1, true, null);

    @Test
    @DisplayName("RenameColumn carries table/from/to verbatim, and rejects a null field")
    @SuppressWarnings("DataFlowIssue")
    void renameColumnCarriesFieldsVerbatim() {
        ChangeLogOperation.RenameColumn rename =
                new ChangeLogOperation.RenameColumn("kekrop_user", "name", "full_name");

        assertThat(rename.table()).isEqualTo("kekrop_user");
        assertThat(rename.from()).isEqualTo("name");
        assertThat(rename.to()).isEqualTo("full_name");
        assertThatThrownBy(() -> new ChangeLogOperation.RenameColumn(null, "name", "full_name"))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName(
            "Two RenameColumn instances built from the same fields are equal - the canonical form "
                    + "a later checksum would be computed over")
    void renameColumnStructuralEqualityIsStable() {
        ChangeLogOperation.RenameColumn a = new ChangeLogOperation.RenameColumn("t", "a", "b");
        ChangeLogOperation.RenameColumn b = new ChangeLogOperation.RenameColumn("t", "a", "b");

        assertThat(a).isEqualTo(b).hasSameHashCodeAs(b);
    }

    @Test
    @DisplayName("RenameTable carries from/to verbatim")
    void renameTableCarriesFieldsVerbatim() {
        ChangeLogOperation.RenameTable rename =
                new ChangeLogOperation.RenameTable("kekrop_old", "kekrop_new");

        assertThat(rename.from()).isEqualTo("kekrop_old");
        assertThat(rename.to()).isEqualTo("kekrop_new");
    }

    @Test
    @DisplayName("DropColumn carries table/column verbatim")
    void dropColumnCarriesFieldsVerbatim() {
        ChangeLogOperation.DropColumn drop =
                new ChangeLogOperation.DropColumn("kekrop_user", "legacy");

        assertThat(drop.table()).isEqualTo("kekrop_user");
        assertThat(drop.column()).isEqualTo("legacy");
    }

    @Test
    @DisplayName("DropTable carries table verbatim")
    void dropTableCarriesFieldVerbatim() {
        assertThat(new ChangeLogOperation.DropTable("kekrop_legacy").table())
                .isEqualTo("kekrop_legacy");
    }

    @Test
    @DisplayName("AddColumn with a Fill.Constant accepts a value the column's ColumnType accepts")
    void addColumnAcceptsAConstantFillOfTheRightJavaType() {
        ChangeLogOperation.AddColumn addColumn =
                new ChangeLogOperation.AddColumn(
                        "kekrop_user", LONG_COLUMN, new ChangeLogOperation.Fill.Constant(1L));

        assertThat(addColumn.column()).isEqualTo(LONG_COLUMN);
        assertThat(((ChangeLogOperation.Fill.Constant) addColumn.fill()).value()).isEqualTo(1L);
    }

    @Test
    @DisplayName(
            "AddColumn with a Fill.Constant of the wrong Java type fails fast, naming the column and "
                    + "the offending Java type - never silently coerced")
    void addColumnRejectsAConstantFillOfTheWrongJavaType() {
        assertThatThrownBy(() ->
                        new ChangeLogOperation.AddColumn(
                                "kekrop_user",
                                LONG_COLUMN,
                                new ChangeLogOperation.Fill.Constant("not-a-long")))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("counter")
                .hasMessageContaining("String");
    }

    @Test
    @DisplayName("AddColumn with Fill.RandomUuid accepts a STRING column")
    void addColumnAcceptsRandomUuidFillOnAStringColumn() {
        ChangeLogOperation.AddColumn addColumn =
                new ChangeLogOperation.AddColumn(
                        "kekrop_user", STRING_COLUMN, new ChangeLogOperation.Fill.RandomUuid());

        assertThat(addColumn.fill()).isInstanceOf(ChangeLogOperation.Fill.RandomUuid.class);
    }

    @Test
    @DisplayName("AddColumn with Fill.RandomUuid accepts a UUID column")
    void addColumnAcceptsRandomUuidFillOnAUuidColumn() {
        ChangeLogOperation.AddColumn addColumn =
                new ChangeLogOperation.AddColumn(
                        "kekrop_user", UUID_COLUMN, new ChangeLogOperation.Fill.RandomUuid());

        assertThat(addColumn.fill()).isInstanceOf(ChangeLogOperation.Fill.RandomUuid.class);
        assertThat(addColumn.column()).isEqualTo(UUID_COLUMN);
    }

    @Test
    @DisplayName(
            "AddColumn with Fill.RandomUuid on a column that is neither STRING nor UUID fails fast - the "
                    + "message names the column, its type and both accepted types")
    void addColumnRejectsRandomUuidFillOnAColumnThatIsNeitherStringNorUuid() {
        assertThatThrownBy(() ->
                        new ChangeLogOperation.AddColumn(
                                "kekrop_user",
                                LONG_COLUMN,
                                new ChangeLogOperation.Fill.RandomUuid()))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("counter")
                .hasMessageContaining("LONG")
                .hasMessageContaining("STRING")
                .hasMessageContaining("UUID")
                // the pre-#901 wording mentioned UUID only as the filler's text form, never as an
                // accepted type
                .message()
                .doesNotContain("UUID string");
    }

    @Test
    @DisplayName("ChangeType requires column to match to.name()")
    void changeTypeRequiresColumnToMatchTargetShapeName() {
        AttributeMeta to = new AttributeMeta("name", ColumnType.TEXT, -1, -1, -1, true, null);

        assertThatThrownBy(() ->
                        new ChangeLogOperation.ChangeType(
                                "kekrop_user", "different", to, "different::text"))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("different")
                .hasMessageContaining("name");
    }

    @Test
    @DisplayName(
            "ChangeType requires a non-blank using expression - always required, narrowing included")
    void changeTypeRequiresANonBlankUsingExpression() {
        AttributeMeta to = new AttributeMeta("name", ColumnType.TEXT, -1, -1, -1, true, null);

        assertThatThrownBy(() -> new ChangeLogOperation.ChangeType("kekrop_user", "name", to, "  "))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("using");
    }

    @Test
    @DisplayName("ChangeType carries its fields verbatim once valid")
    void changeTypeCarriesFieldsVerbatimOnceValid() {
        AttributeMeta to = new AttributeMeta("name", ColumnType.TEXT, -1, -1, -1, true, null);
        ChangeLogOperation.ChangeType changeType =
                new ChangeLogOperation.ChangeType("kekrop_user", "name", to, "name::text");

        assertThat(changeType.table()).isEqualTo("kekrop_user");
        assertThat(changeType.column()).isEqualTo("name");
        assertThat(changeType.to()).isEqualTo(to);
        assertThat(changeType.using()).isEqualTo("name::text");
    }

    @Test
    @DisplayName("every one of the six operations rejects a null component and is equal by value")
    @SuppressWarnings("DataFlowIssue")
    void everyOperationRejectsANullComponentAndIsEqualByValue() {
        ChangeLogOperation.Fill fill = new ChangeLogOperation.Fill.Constant("x");

        assertThatThrownBy(() -> new ChangeLogOperation.RenameColumn("t", null, "b"))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new ChangeLogOperation.RenameColumn("t", "a", null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new ChangeLogOperation.RenameTable(null, "b"))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new ChangeLogOperation.RenameTable("a", null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new ChangeLogOperation.DropColumn(null, "c"))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new ChangeLogOperation.DropColumn("t", null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new ChangeLogOperation.DropTable(null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new ChangeLogOperation.AddColumn(null, STRING_COLUMN, fill))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new ChangeLogOperation.AddColumn("t", null, fill))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new ChangeLogOperation.AddColumn("t", STRING_COLUMN, null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() ->
                        new ChangeLogOperation.ChangeType(null, "name", STRING_COLUMN, "x::text"))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() ->
                        new ChangeLogOperation.ChangeType("t", null, STRING_COLUMN, "x::text"))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new ChangeLogOperation.ChangeType("t", "name", null, "x::text"))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(
                        () -> new ChangeLogOperation.ChangeType("t", "name", STRING_COLUMN, null))
                .isInstanceOf(NullPointerException.class);

        assertThat(new ChangeLogOperation.RenameTable("a", "b"))
                .isEqualTo(new ChangeLogOperation.RenameTable("a", "b"));
        assertThat(new ChangeLogOperation.DropColumn("t", "c"))
                .isEqualTo(new ChangeLogOperation.DropColumn("t", "c"));
        assertThat(new ChangeLogOperation.DropTable("t"))
                .isEqualTo(new ChangeLogOperation.DropTable("t"));
        assertThat(new ChangeLogOperation.AddColumn("t", STRING_COLUMN, fill))
                .isEqualTo(
                        new ChangeLogOperation.AddColumn(
                                "t", STRING_COLUMN, new ChangeLogOperation.Fill.Constant("x")));
        assertThat(new ChangeLogOperation.ChangeType("t", "name", STRING_COLUMN, "x::text"))
                .isEqualTo(
                        new ChangeLogOperation.ChangeType("t", "name", STRING_COLUMN, "x::text"));
    }
}
