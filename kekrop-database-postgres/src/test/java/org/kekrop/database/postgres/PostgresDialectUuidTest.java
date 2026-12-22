package org.kekrop.database.postgres;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.database.ColumnType;
import org.kekrop.database.SchemaMode;
import org.kekrop.database.core.dialect.BindSlot;
import org.kekrop.database.core.dialect.DmlStatement;
import org.kekrop.database.core.dialect.WherePredicate;
import org.kekrop.database.core.metadata.AttributeMeta;
import org.kekrop.database.core.metadata.IndexMeta;
import org.kekrop.database.core.metadata.TableMeta;
import org.kekrop.database.core.schema.SchemaOperation;

// Pins DATABASE-POSTGRES-TYPES-1, DATABASE-POSTGRES-WHERE-9, DATABASE-POSTGRES-WHERE-10.
/**
 * SQL-text pins of {@link ColumnType#UUID} in {@link PostgresDialect}: the physical type {@code uuid}
 * with no length or precision suffix in every DDL operation that renders a column, and the expanded
 * {@code IN (?, ?, ...)} form with one {@code WhereValue} slot per value, since {@code UUID} has no
 * array mapping. No live database; the reverse introspection mapping is pinned against real PostgreSQL in
 * {@code UuidColumnIT}, the suite this module's convention gives live-catalog reads to.
 */
@DisplayName("PostgresDialect UUID column type")
class PostgresDialectUuidTest {

    private static final PostgresDialect DIALECT = new PostgresDialect();

    private static final TableMeta REFS =
            new TableMeta(
                    "refs",
                    SchemaMode.MANAGED,
                    List.of(new AttributeMeta("token", ColumnType.UUID, -1, -1, -1, false, null)),
                    List.of());

    @Test
    @DisplayName(
            "AddColumn renders a nullable UUID column as uuid, with no length or precision suffix")
    void addColumnRendersUuid() {
        AttributeMeta attribute =
                new AttributeMeta("token", ColumnType.UUID, -1, -1, -1, false, null);

        List<String> rendered = DIALECT.ddl(new SchemaOperation.AddColumn("app_t", attribute));

        assertThat(rendered).containsExactly("ALTER TABLE app_t ADD COLUMN token uuid");
    }

    @Test
    @DisplayName("AddColumn renders a notNull UUID column as uuid NOT NULL")
    void addColumnRendersNotNullUuid() {
        AttributeMeta attribute =
                new AttributeMeta("token", ColumnType.UUID, -1, -1, -1, true, null);

        List<String> rendered = DIALECT.ddl(new SchemaOperation.AddColumn("app_t", attribute));

        assertThat(rendered).containsExactly("ALTER TABLE app_t ADD COLUMN token uuid NOT NULL");
    }

    @Test
    @DisplayName("CreateTable renders a UUID column as uuid next to the surrogate id")
    void createTableRendersUuid() {
        List<String> rendered = DIALECT.ddl(new SchemaOperation.CreateTable(REFS));

        assertThat(rendered)
                .containsExactly(
                        "CREATE TABLE refs (id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, token uuid)");
    }

    @Test
    @DisplayName(
            "CreateIndex over a UUID column renders a plain B-tree index with no operator class")
    void createIndexOverUuidRendersAPlainBtree() {
        IndexMeta index = new IndexMeta(List.of("token"), false, "");

        List<String> rendered = DIALECT.ddl(new SchemaOperation.CreateIndex("refs", index));

        assertThat(rendered)
                .singleElement()
                .satisfies(sql ->
                        assertThat(sql)
                                .startsWith("CREATE INDEX ")
                                .endsWith(" ON refs (token)")
                                .doesNotContain("USING gin"));
    }

    @Test
    @DisplayName(
            "A non-empty In over a UUID column renders the expanded IN (?, ?) with one WhereValue slot "
                    + "per value, never = ANY(?)")
    void inOverUuidRendersTheExpandedForm() {
        WherePredicate where = new WherePredicate.In("token", ColumnType.UUID, List.of(0, 1));

        DmlStatement statement = DIALECT.countSql("refs", REFS, where);

        assertThat(statement.sql()).isEqualTo("SELECT COUNT(*) FROM refs WHERE token IN (?, ?)");
        assertThat(statement.bindSlots())
                .containsExactly(new BindSlot.WhereValue(0), new BindSlot.WhereValue(1));
    }

    @Test
    @DisplayName(
            "An equality comparison over a UUID column renders column = ? with one WhereValue slot")
    void eqOverUuidRendersAScalarComparison() {
        WherePredicate where =
                new WherePredicate.Comparison("token", WherePredicate.Operator.EQ, 0);

        DmlStatement statement = DIALECT.countSql("refs", REFS, where);

        assertThat(statement.sql()).isEqualTo("SELECT COUNT(*) FROM refs WHERE token = ?");
        assertThat(statement.bindSlots()).containsExactly(new BindSlot.WhereValue(0));
    }
}
