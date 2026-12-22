package org.kekrop.database.it;

import static org.assertj.core.api.Assertions.assertThat;
import static org.kekrop.database.it.SchemaIntrospectionColumnsIT.onlyTable;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.kekrop.database.core.metadata.AttributeMeta;
import org.kekrop.database.core.schema.ActualTable;
import org.kekrop.database.core.schema.NamedForeignKey;
import org.kekrop.database.postgres.PostgresDialect;

/**
 * Live-database coverage of {@link PostgresDialect#introspect} foreign-key read-back (facts
 * DATABASE-POSTGRES-INTROSPECT-11 and DATABASE-POSTGRES-UNMATCHABLE-3): a single-column reference
 * round-trips to (column, referencedTable), a multi-column foreign key — which
 * {@link NamedForeignKey#column()} structurally cannot represent (a single {@code String}) — gets a
 * deliberately unmatchable definition,
 * and a foreign-key column additionally carrying its own unique index reports both
 * independently, neither shadowing the other.
 */
@ExtendWith(PostgresItExtension.class)
class SchemaIntrospectionForeignKeyIT {

    private static final PostgresDialect DIALECT = new PostgresDialect();

    @Test
    void singleColumnForeignKeyRoundTripsToColumnAndReferencedTable(Connection connection)
            throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(
                    "CREATE TABLE ref_parent (id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, "
                            + "name varchar(30))");
            statement.execute(
                    "CREATE TABLE fk_child (id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, "
                            + "parent_id bigint NOT NULL REFERENCES ref_parent (id))");
        }

        ActualTable child = onlyTable(DIALECT.introspect(connection, ""), "fk_child");

        assertThat(child.foreignKeys()).hasSize(1);
        NamedForeignKey foreignKey = child.foreignKeys().getFirst();
        assertThat(foreignKey.column()).isEqualToIgnoringCase("parent_id");
        assertThat(foreignKey.referencedTable()).isEqualToIgnoringCase("ref_parent");

        // FK truth lives exclusively in foreignKeys: meta.attributes never carries a
        // non-null referenceTable() on the actual side.
        AttributeMeta parentIdAttribute =
                child.meta().attributes().stream()
                        .filter(a -> a.name().equalsIgnoreCase("parent_id"))
                        .findFirst()
                        .orElseThrow(
                                () -> new AssertionError("no parent_id attribute in " + child));
        assertThat(parentIdAttribute.referenceTable()).isNull();
    }

    @Test
    void multiColumnForeignKeyIsReportedWithADeliberatelyUnmatchableDefinition(
            Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(
                    "CREATE TABLE ref_target (id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, "
                            + "k1 integer NOT NULL, k2 integer NOT NULL, UNIQUE (k1, k2))");
            statement.execute(
                    "CREATE TABLE fk_multi (id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, "
                            + "col_one integer NOT NULL, col_two integer NOT NULL, "
                            + "FOREIGN KEY (col_one, col_two) REFERENCES ref_target (k1, k2))");
        }

        ActualTable multi = onlyTable(DIALECT.introspect(connection, ""), "fk_multi");

        assertThat(multi.foreignKeys()).hasSize(1);
        NamedForeignKey foreignKey = multi.foreignKeys().getFirst();
        // A multi-column foreign key cannot be represented by NamedForeignKey.column (a
        // single String) — the joined-column text goes in that slot, so it never equals either
        // underlying
        // column name alone and can never match a legitimately-buildable single-column reference.
        assertThat(foreignKey.column()).containsIgnoringCase("col_one");
        assertThat(foreignKey.column()).containsIgnoringCase("col_two");
        assertThat(foreignKey.column()).isNotEqualToIgnoringCase("col_one");
        assertThat(foreignKey.column()).isNotEqualToIgnoringCase("col_two");
    }

    @Test
    void foreignKeyColumnCarryingItsOwnUniqueIndexReportsBothIndependently(Connection connection)
            throws SQLException {
        // readIndexes() and readForeignKeys() are separate pg_catalog queries scoped by the same
        // table
        // oid — this proves neither shadows the other when both a unique index and a foreign-key
        // constraint sit on the very same column (a legitimate, common shape: e.g. a 1:1-reference
        // FK
        // enforced unique).
        try (Statement statement = connection.createStatement()) {
            statement.execute(
                    "CREATE TABLE fk_and_index_parent (id bigint GENERATED ALWAYS AS IDENTITY "
                            + "PRIMARY KEY)");
            statement.execute(
                    "CREATE TABLE fk_and_index_child (id bigint GENERATED ALWAYS AS IDENTITY "
                            + "PRIMARY KEY, parent_id bigint NOT NULL REFERENCES fk_and_index_parent (id))");
            statement.execute(
                    "CREATE UNIQUE INDEX fk_and_index_child_ix_parent_id_u "
                            + "ON fk_and_index_child (parent_id)");
        }

        ActualTable child = onlyTable(DIALECT.introspect(connection, ""), "fk_and_index_child");

        assertThat(child.foreignKeys()).hasSize(1);
        assertThat(child.foreignKeys().getFirst().column()).isEqualToIgnoringCase("parent_id");
        assertThat(child.foreignKeys().getFirst().referencedTable())
                .isEqualToIgnoringCase("fk_and_index_parent");

        assertThat(child.indexes()).hasSize(1);
        assertThat(child.indexes().getFirst().definition().columns()).containsExactly("parent_id");
        assertThat(child.indexes().getFirst().definition().unique()).isTrue();
    }
}
