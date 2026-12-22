package org.kekrop.database.postgres;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.SchemaMode;
import org.kekrop.database.core.changelog.ChangeLogOperation;
import org.kekrop.database.core.dialect.BindSlot;
import org.kekrop.database.core.dialect.DmlStatement;
import org.kekrop.database.core.metadata.AttributeMeta;
import org.kekrop.database.core.metadata.TableMeta;
import org.kekrop.database.core.schema.SchemaOperation;

// Pins DATABASE-POSTGRES-TYPES-1, DATABASE-TYPE-22, DATABASE-CORE-CRUD-21.
/**
 * SQL-text pins of {@link ColumnType#BYTES} in {@link PostgresDialect}: the physical type {@code bytea}
 * with no length suffix in every DDL operation that renders a column, whether or not the attribute
 * declares a size limit (the limit renders no DDL); a value as a bind placeholder in the write statements
 * and never as a literal. No live database; the reverse introspection mapping is pinned against real
 * PostgreSQL in {@code BytesColumnReconciliationIT}.
 */
@DisplayName("PostgresDialect BYTES column type")
class PostgresDialectBytesTest {

    private static final PostgresDialect DIALECT = new PostgresDialect();

    private static final TableMeta BLOBS =
            new TableMeta(
                    "blobs",
                    SchemaMode.MANAGED,
                    List.of(
                            new AttributeMeta("payload", ColumnType.BYTES, -1, -1, -1, false, null),
                            new AttributeMeta(
                                    "thumbnail", ColumnType.BYTES, 1024, -1, -1, true, null)),
                    List.of());

    private static @NotNull AttributeMeta bytes(@NotNull String name, int length, boolean notNull) {
        return new AttributeMeta(name, ColumnType.BYTES, length, -1, -1, notNull, null);
    }

    @Test
    @DisplayName("AddColumn renders a nullable BYTES column as bytea with no length suffix")
    void addColumnRendersBytea() {
        List<String> rendered =
                DIALECT.ddl(new SchemaOperation.AddColumn("app_t", bytes("payload", -1, false)));

        assertThat(rendered).containsExactly("ALTER TABLE app_t ADD COLUMN payload bytea");
    }

    @Test
    @DisplayName("AddColumn renders a notNull BYTES column as bytea NOT NULL")
    void addColumnRendersNotNullBytea() {
        List<String> rendered =
                DIALECT.ddl(new SchemaOperation.AddColumn("app_t", bytes("payload", -1, true)));

        assertThat(rendered).containsExactly("ALTER TABLE app_t ADD COLUMN payload bytea NOT NULL");
    }

    @Test
    @DisplayName("a declared size limit renders no DDL: the column is bytea exactly as without one")
    void aDeclaredLimitRendersNoDdl() {
        List<String> limited =
                DIALECT.ddl(new SchemaOperation.AddColumn("app_t", bytes("payload", 1024, false)));
        List<String> unlimited =
                DIALECT.ddl(new SchemaOperation.AddColumn("app_t", bytes("payload", -1, false)));

        assertThat(limited).isEqualTo(unlimited);
        assertThat(limited).singleElement().asString().doesNotContain("(").doesNotContain("1024");
    }

    @Test
    @DisplayName("CreateTable renders BYTES columns as bytea next to the surrogate id")
    void createTableRendersBytea() {
        List<String> rendered = DIALECT.ddl(new SchemaOperation.CreateTable(BLOBS));

        assertThat(rendered)
                .containsExactly(
                        "CREATE TABLE blobs (id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, "
                                + "payload bytea, thumbnail bytea NOT NULL)");
    }

    @Test
    @DisplayName(
            "insertSql carries one placeholder per BYTES attribute and one Attribute bind slot")
    void insertSqlBindsEveryBytesAttributeAsAPlaceholder() {
        DmlStatement statement = DIALECT.insertSql("blobs", BLOBS);

        assertThat(statement.sql())
                .isEqualTo("INSERT INTO blobs (payload, thumbnail) VALUES (?, ?)");
        assertThat(statement.bindSlots())
                .containsExactly(
                        new BindSlot.Attribute("payload"), new BindSlot.Attribute("thumbnail"));
    }

    @Test
    @DisplayName("updateSql carries a placeholder per BYTES attribute and binds the id last")
    void updateSqlBindsEveryBytesAttributeAsAPlaceholder() {
        DmlStatement statement = DIALECT.updateSql("blobs", BLOBS, null);

        assertThat(statement.sql())
                .isEqualTo("UPDATE blobs SET payload = ?, thumbnail = ? WHERE id = ?");
        assertThat(statement.bindSlots())
                .containsExactly(
                        new BindSlot.Attribute("payload"),
                        new BindSlot.Attribute("thumbnail"),
                        new BindSlot.Id());
    }

    @Test
    @DisplayName(
            "BackfillColumn on a BYTES column throws naming the type and the column, never a literal")
    void backfillColumnRefusesABytesValue() {
        AttributeMeta payload = bytes("payload", -1, true);

        assertThatThrownBy(() ->
                        DIALECT.ddl(
                                new SchemaOperation.BackfillColumn(
                                        "app_t", payload, new byte[] {1, 2})))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("BYTES")
                .hasMessageContaining("payload");
    }

    @Test
    @DisplayName("add-column Fill.Constant on a BYTES column throws naming the type and the column")
    void addColumnConstantFillRefusesABytesValue() {
        AttributeMeta payload = bytes("payload", -1, true);

        assertThatThrownBy(() ->
                        DIALECT.changeLogDdl(
                                new ChangeLogOperation.AddColumn(
                                        "app_t",
                                        payload,
                                        new ChangeLogOperation.Fill.Constant(new byte[] {1, 2}))))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("BYTES")
                .hasMessageContaining("payload");
    }
}
