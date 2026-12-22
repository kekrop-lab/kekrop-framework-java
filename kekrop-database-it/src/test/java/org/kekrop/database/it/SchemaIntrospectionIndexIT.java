package org.kekrop.database.it;

import static org.assertj.core.api.Assertions.assertThat;
import static org.kekrop.database.it.SchemaIntrospectionColumnsIT.onlyTable;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.kekrop.database.core.metadata.IndexMeta;
import org.kekrop.database.core.schema.ActualTable;
import org.kekrop.database.core.schema.NamedIndex;
import org.kekrop.database.core.schema.SchemaOperation;
import org.kekrop.database.postgres.PostgresDialect;

/**
 * Live-database coverage of {@link PostgresDialect#introspect} index read-back (facts
 * DATABASE-POSTGRES-INTROSPECT-12 to DATABASE-POSTGRES-INTROSPECT-17 and DATABASE-POSTGRES-UNMATCHABLE-1 to
 * DATABASE-POSTGRES-UNMATCHABLE-13): plain/unique index definitions (never reporting the
 * primary key's own backing index as a user index), the {@code @Index.where} round-trip via {@code
 * COMMENT ON INDEX} in all three read-back branches (exercised through {@link
 * PostgresDialect#ddl}'s TWO-statement rendering for a {@code where}-carrying {@link
 * SchemaOperation.CreateIndex}), and the deliberately-unmatchable definition an expression-key index
 * gets. Also covers per-column ordering (DESC/NULLS FIRST), non-default operator class,
 * non-btree access method, a non-default per-column collation, and index-wide {@code NULLS NOT DISTINCT}
 * — each getting its own deliberately-unmatchable marker with a bare key-column slot (+;
 * the A3-exclusion interaction (a dropped column cascading away its own modified index without a
 * stray {@code DROP INDEX}) is covered separately in {@link
 * SchemaReconciliationConvergenceIT}.
 */
@ExtendWith(PostgresItExtension.class)
class SchemaIntrospectionIndexIT {

    private static final PostgresDialect DIALECT = new PostgresDialect();

    // Pins DATABASE-POSTGRES-INTROSPECT-12.
    @Test
    void plainAndUniqueIndexesRoundTripByDefinitionNeverIncludingThePrimaryKeysOwnIndex(
            Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(
                    "CREATE TABLE idx_table (id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, "
                            + "name varchar(50), status varchar(20))");
            statement.execute("CREATE INDEX idx_table_ix_name ON idx_table (name)");
            statement.execute(
                    "CREATE UNIQUE INDEX idx_table_ix_name_status_u ON idx_table (name, status)");
        }

        ActualTable table = onlyTable(DIALECT.introspect(connection, ""), "idx_table");

        // Exactly the two user-authored indexes — PostgreSQL's own automatic unique index backing
        // the
        // PRIMARY KEY (idx_table_pkey) must never surface here: that index truth is owned by
        // idState(),
        // never by indexes(), so it must never be reportable — let alone droppable — as a user
        // index.
        assertThat(table.indexes()).hasSize(2);
        assertThat(table.indexes())
                .extracting(NamedIndex::definition)
                .containsExactlyInAnyOrder(
                        new IndexMeta(List.of("name"), false, ""),
                        new IndexMeta(List.of("name", "status"), true, ""));
    }

    // Pins DATABASE-POSTGRES-INTROSPECT-13.
    @Test
    void whereIndexWithNoPredicateReportsEmptyWhere(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(
                    "CREATE TABLE no_predicate_table (id bigint GENERATED ALWAYS AS IDENTITY "
                            + "PRIMARY KEY, name varchar(50))");
            statement.execute(
                    "CREATE INDEX no_predicate_table_ix_name ON no_predicate_table (name)");
        }

        ActualTable table = onlyTable(DIALECT.introspect(connection, ""), "no_predicate_table");

        assertThat(table.indexes()).hasSize(1);
        assertThat(table.indexes().getFirst().definition().where()).isEmpty();
    }

    // Pins DATABASE-POSTGRES-INTROSPECT-13.
    @Test
    void whereIndexRenderedByTheDialectRoundTripsTheAuthoredTextExactlyViaTheIndexComment(
            Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(
                    "CREATE TABLE where_comment_table (id bigint GENERATED ALWAYS AS IDENTITY "
                            + "PRIMARY KEY, name varchar(50), status varchar(20))");
        }
        // An authored predicate containing a single quote — the exact case a naive COMMENT ON INDEX
        // rendering would mis-escape, dropping the round-trip.
        IndexMeta desiredIndex = new IndexMeta(List.of("name"), true, "status = 'active'");

        List<String> ddl =
                DIALECT.ddl(new SchemaOperation.CreateIndex("where_comment_table", desiredIndex));
        // (amends CreateIndex rendering): a where-carrying index renders TWO statements
        // — CREATE INDEX, then COMMENT ON INDEX carrying the authored where text verbatim — so the
        // authored text survives PostgreSQL's own predicate-text normalization.
        assertThat(ddl).hasSize(2);
        for (String sql : ddl) {
            try (Statement statement = connection.createStatement()) {
                statement.execute(sql);
            }
        }

        ActualTable table = onlyTable(DIALECT.introspect(connection, ""), "where_comment_table");

        assertThat(table.indexes()).hasSize(1);
        IndexMeta readBack = table.indexes().getFirst().definition();
        assertThat(readBack.columns()).containsExactly("name");
        assertThat(readBack.unique()).isTrue();
        assertThat(readBack.where()).isEqualTo("status = 'active'");
    }

    // Pins DATABASE-POSTGRES-INTROSPECT-13.
    @Test
    void foreignIndexWherePredicateWithoutACommentReportsThePostgresNormalizedText(
            Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(
                    "CREATE TABLE foreign_index_table (id bigint GENERATED ALWAYS AS IDENTITY "
                            + "PRIMARY KEY, name varchar(50), deleted_at timestamptz)");
            // Created directly, bypassing the dialect entirely — a "foreign" partial index with no
            // COMMENT attached, mirroring an index this framework did not itself create: the
            // authored predicate text is never recoverable, only PostgreSQL's own
            // pg_get_expr-normalized
            // form, which wraps this predicate in parentheses.
            statement.execute(
                    "CREATE INDEX foreign_index_table_ix_active ON foreign_index_table (name) "
                            + "WHERE deleted_at IS NULL");
        }

        ActualTable table = onlyTable(DIALECT.introspect(connection, ""), "foreign_index_table");

        assertThat(table.indexes()).hasSize(1);
        IndexMeta readBack = table.indexes().getFirst().definition();
        assertThat(readBack.where()).isEqualTo("(deleted_at IS NULL)");
        assertThat(readBack.where()).isNotEqualTo("deleted_at IS NULL");
    }

    // Pins DATABASE-POSTGRES-UNMATCHABLE-2.
    @Test
    void expressionKeyIndexIsReportedWithADeliberatelyUnmatchableDefinition(Connection connection)
            throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(
                    "CREATE TABLE expr_index_table (id bigint GENERATED ALWAYS AS IDENTITY "
                            + "PRIMARY KEY, name varchar(50))");
            statement.execute(
                    "CREATE INDEX expr_index_table_ix_lower ON expr_index_table (lower(name))");
        }

        ActualTable table = onlyTable(DIALECT.introspect(connection, ""), "expr_index_table");

        // The neutral model cannot represent an expression key at all (a key that is not a
        // plain column) — the reported definition must be deliberately unmatchable against any
        // legitimately-buildable IndexMeta, so the exact-match policy drops it once and
        // it never masquerades as a plain index over the underlying column "name".
        assertThat(table.indexes()).hasSize(1);
        IndexMeta readBack = table.indexes().getFirst().definition();
        assertThat(readBack).isNotEqualTo(new IndexMeta(List.of("name"), false, ""));
        assertThat(readBack.columns()).noneMatch("name"::equals);
    }

    // Pins DATABASE-POSTGRES-INTROSPECT-16.
    @Test
    void uniqueAndExcludeConstraintBackingIndexesAreNeverReported(Connection connection)
            throws SQLException {
        try (Statement statement = connection.createStatement()) {
            // Two constraint-backed indexes on the same table: a UNIQUE
            // constraint's backing index and an EXCLUDE constraint's backing index (int4range's
            // GiST
            // support ships in PostgreSQL core, no extension needed). Neither is created via CREATE
            // INDEX
            // directly — PostgreSQL creates the backing index implicitly for each constraint.
            statement.execute(
                    "CREATE TABLE constraint_backed_table (id bigint GENERATED ALWAYS AS IDENTITY "
                            + "PRIMARY KEY, code varchar(20) NOT NULL, during int4range NOT NULL, "
                            + "CONSTRAINT constraint_backed_table_code_u UNIQUE (code), "
                            + "EXCLUDE USING gist (during WITH &&))");
        }

        ActualTable table =
                onlyTable(DIALECT.introspect(connection, ""), "constraint_backed_table");

        // An index owned by a pg_constraint entry (UNIQUE or EXCLUDE; the primary key's own
        // backing index is already excluded via idState()) is foreign by definition and must never
        // surface
        // in indexes() — reporting it would produce an unexecutable "DROP INDEX" (Postgres requires
        // "ALTER TABLE ... DROP CONSTRAINT" instead).
        assertThat(table.indexes()).isEmpty();
    }

    // Pins DATABASE-POSTGRES-INTROSPECT-16.
    @Test
    void constraintBackedIndexAndAPlainIndexOnTheSameTableOnlyThePlainOneSurvives(
            Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(
                    "CREATE TABLE mixed_index_table (id bigint GENERATED ALWAYS AS IDENTITY "
                            + "PRIMARY KEY, code varchar(20) NOT NULL, label varchar(20), "
                            + "CONSTRAINT mixed_index_table_code_u UNIQUE (code))");
            statement.execute(
                    "CREATE INDEX mixed_index_table_ix_label ON mixed_index_table (label)");
        }

        ActualTable table = onlyTable(DIALECT.introspect(connection, ""), "mixed_index_table");

        // 's contype-restricted filter must reject only the UNIQUE constraint's own backing
        // index — a co-located plain CREATE INDEX on a different column is untouched.
        assertThat(table.indexes()).hasSize(1);
        assertThat(table.indexes().getFirst().definition())
                .isEqualTo(new IndexMeta(List.of("label"), false, ""));
    }

    // Pins DATABASE-POSTGRES-INTROSPECT-16.
    @Test
    void foreignKeyReferencingAPlainUniqueIndexOnTheParentDoesNotHideThatIndex(
            Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            // Regression: the parent's index is a plain CREATE UNIQUE
            // INDEX, never a UNIQUE constraint, yet PostgreSQL still accepts it as a foreign-key
            // target.
            // The unfixed filter used an unrestricted "NOT EXISTS (... pg_constraint con WHERE
            // con.conindid = ix.indexrelid)" — for contype = 'f', conindid names an index on the
            // REFERENCED table that the FK merely uses, not one it owns, so the parent's own plain
            // index
            // was wrongly excluded once the child's FK constraint existed.
            statement.execute(
                    "CREATE TABLE fkshape_parent (id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, "
                            + "code varchar(20) NOT NULL)");
            statement.execute(
                    "CREATE UNIQUE INDEX fkshape_parent_ix_code_u ON fkshape_parent (code)");
            statement.execute(
                    "CREATE TABLE fkshape_child (id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, "
                            + "code varchar(20) REFERENCES fkshape_parent (code))");
        }

        ActualTable parent = onlyTable(DIALECT.introspect(connection, ""), "fkshape_parent");

        assertThat(parent.indexes()).hasSize(1);
        assertThat(parent.indexes().getFirst().definition())
                .isEqualTo(new IndexMeta(List.of("code"), true, ""));
    }

    // Pins DATABASE-POSTGRES-UNMATCHABLE-4.
    @Test
    void coveringIndexWithIncludeColumnsIsUnmatchableAndNoLongerReadsAsAPlainComposite(
            Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(
                    "CREATE TABLE covering_index_table (id bigint GENERATED ALWAYS AS IDENTITY "
                            + "PRIMARY KEY, a varchar(20), b varchar(20))");
            statement.execute(
                    "CREATE INDEX covering_index_table_ix_a ON covering_index_table (a) INCLUDE (b)");
        }

        ActualTable table = onlyTable(DIALECT.introspect(connection, ""), "covering_index_table");

        // Indnkeyatts (not indnatts) drives the key-column read, so the key stays exactly (a);
        // the false-match risk this closes is that the same definition used to read as a plain
        // composite
        // (a, b), which could wrongly match a model index built on (a, b).
        assertThat(table.indexes()).hasSize(1);
        IndexMeta readBack = table.indexes().getFirst().definition();
        assertThat(readBack).isNotEqualTo(new IndexMeta(List.of("a", "b"), false, ""));
        assertThat(readBack).isNotEqualTo(new IndexMeta(List.of("a"), false, ""));
        assertThat(readBack.columns()).hasSize(2);
        assertThat(readBack.columns().getFirst()).isEqualToIgnoringCase("a");
        assertThat(readBack.columns().getLast())
                .containsIgnoringCase("INCLUDE")
                .containsIgnoringCase("b");
    }

    // Pins DATABASE-POSTGRES-UNMATCHABLE-4.
    @Test
    void coveringIndexWithMultipleIncludeColumnsFoldsThemAllIntoOneTrailingMarkerElement(
            Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(
                    "CREATE TABLE multi_include_table (id bigint GENERATED ALWAYS AS IDENTITY "
                            + "PRIMARY KEY, a varchar(20), b varchar(20), c varchar(20))");
            statement.execute(
                    "CREATE INDEX multi_include_table_ix_a ON multi_include_table (a) INCLUDE (b, c)");
        }

        ActualTable table = onlyTable(DIALECT.introspect(connection, ""), "multi_include_table");

        // Both trailing INCLUDE columns must fold into a SINGLE marker element (never two plain
        // list
        // entries) — the columns() list has one key-column entry plus exactly one marker entry,
        // never
        // totalColumnCount (3) entries.
        assertThat(table.indexes()).hasSize(1);
        List<String> columns = table.indexes().getFirst().definition().columns();
        assertThat(columns).hasSize(2);
        assertThat(columns.getFirst()).isEqualToIgnoringCase("a");
        assertThat(columns.getLast()).containsIgnoringCase("b").containsIgnoringCase("c");
    }

    // --------------------------------------------------------------------------------------------
    // Per-column ordering (DESC/NULLS FIRST), non-default operator
    // class, and non-btree access method — none representable by the neutral model — get a
    // deliberately unmatchable definition too, via a trailing MODIFIERS(<position>:<modifiers>) /
    // USING(<amname>) marker element, while the key-column slot itself stays exactly the bare text
    // pg_get_indexdef returned (load-bearing for SchemaReconciler's A3 exclusion, see
    // SchemaReconciliationConvergenceIT).
    // --------------------------------------------------------------------------------------------

    // Pins DATABASE-POSTGRES-UNMATCHABLE-7, DATABASE-POSTGRES-UNMATCHABLE-8.
    @Test
    void
            descOrderedColumnWithoutAnExplicitNullsOverrideIsReportedWithBothDescAndNullsFirstModifiers(
                    Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(
                    "CREATE TABLE desc_index_table (id bigint GENERATED ALWAYS AS IDENTITY "
                            + "PRIMARY KEY, email varchar(50))");
            // No explicit NULLS clause: PostgreSQL's own default for DESC is NULLS FIRST, so
            // indoption
            // carries BOTH the DESC bit and the NULLS FIRST bit set, even though only "DESC" was
            // written.
            statement.execute(
                    "CREATE INDEX desc_index_table_ix_email ON desc_index_table (email DESC)");
        }

        ActualTable table = onlyTable(DIALECT.introspect(connection, ""), "desc_index_table");

        assertThat(table.indexes()).hasSize(1);
        List<String> columns = table.indexes().getFirst().definition().columns();
        // The key-column slot stays bare ("email"), never rewritten to carry the modifier text —
        // the
        // A3 exclusion mechanic in SchemaReconciler depends on this staying an exact match against
        // the
        // column's own bare name.
        assertThat(columns.getFirst()).isEqualToIgnoringCase("email");
        assertThat(columns).hasSize(2);
        assertThat(columns.getLast()).isEqualTo("MODIFIERS(0:DESC NULLS FIRST)");
        assertThat(table.indexes().getFirst().definition())
                .isNotEqualTo(new IndexMeta(List.of("email"), false, ""));
    }

    // Pins DATABASE-POSTGRES-UNMATCHABLE-8.
    @Test
    void descNullsLastOverrideIsReportedWithOnlyTheDescModifier(Connection connection)
            throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(
                    "CREATE TABLE desc_nulls_last_table (id bigint GENERATED ALWAYS AS IDENTITY "
                            + "PRIMARY KEY, email varchar(50))");
            // Explicit NULLS LAST override on a DESC column: the NULLS FIRST bit is now false, so
            // only
            // the DESC modifier is reported.
            statement.execute(
                    "CREATE INDEX desc_nulls_last_table_ix_email ON desc_nulls_last_table (email DESC NULLS LAST)");
        }

        ActualTable table = onlyTable(DIALECT.introspect(connection, ""), "desc_nulls_last_table");

        assertThat(table.indexes()).hasSize(1);
        List<String> columns = table.indexes().getFirst().definition().columns();
        assertThat(columns.getFirst()).isEqualToIgnoringCase("email");
        assertThat(columns).hasSize(2);
        assertThat(columns.getLast()).isEqualTo("MODIFIERS(0:DESC)");
    }

    // Pins DATABASE-POSTGRES-UNMATCHABLE-8.
    @Test
    void ascNullsFirstOverrideIsReportedWithOnlyTheNullsFirstModifier(Connection connection)
            throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(
                    "CREATE TABLE asc_nulls_first_table (id bigint GENERATED ALWAYS AS IDENTITY "
                            + "PRIMARY KEY, email varchar(50))");
            // Ascending (the default direction, unwritten) with an explicit NULLS FIRST override:
            // the DESC
            // bit stays false, only the NULLS FIRST bit is set.
            statement.execute(
                    "CREATE INDEX asc_nulls_first_table_ix_email ON asc_nulls_first_table (email NULLS FIRST)");
        }

        ActualTable table = onlyTable(DIALECT.introspect(connection, ""), "asc_nulls_first_table");

        assertThat(table.indexes()).hasSize(1);
        List<String> columns = table.indexes().getFirst().definition().columns();
        assertThat(columns.getFirst()).isEqualToIgnoringCase("email");
        assertThat(columns).hasSize(2);
        assertThat(columns.getLast()).isEqualTo("MODIFIERS(0:NULLS FIRST)");
    }

    // Pins DATABASE-POSTGRES-UNMATCHABLE-7.
    @Test
    void multiColumnIndexReportsTheModifierMarkerAtTheOffendingColumnsOwnZeroBasedPosition(
            Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(
                    "CREATE TABLE multi_col_modifier_table (id bigint GENERATED ALWAYS AS IDENTITY "
                            + "PRIMARY KEY, a varchar(20), b varchar(20))");
            // Only the SECOND key column (position 1) carries a modifier — the first stays plain.
            statement.execute(
                    "CREATE INDEX multi_col_modifier_table_ix ON multi_col_modifier_table (a, b DESC)");
        }

        ActualTable table =
                onlyTable(DIALECT.introspect(connection, ""), "multi_col_modifier_table");

        assertThat(table.indexes()).hasSize(1);
        List<String> columns = table.indexes().getFirst().definition().columns();
        assertThat(columns).hasSize(3);
        assertThat(columns.get(0)).isEqualToIgnoringCase("a");
        assertThat(columns.get(1)).isEqualToIgnoringCase("b");
        assertThat(columns.get(2)).isEqualTo("MODIFIERS(1:DESC NULLS FIRST)");
    }

    // Pins DATABASE-POSTGRES-UNMATCHABLE-9.
    @Test
    void nonDefaultOperatorClassIsReportedWithAnOpclassModifierAndABareKeyColumnSlot(
            Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(
                    "CREATE TABLE opclass_index_table (id bigint GENERATED ALWAYS AS IDENTITY "
                            + "PRIMARY KEY, email varchar(50))");
            // varchar_pattern_ops is a real, non-default opclass for a varchar column (the classic
            // LIKE-'prefix%'-without-a-locale-collation use case) — pg_get_indexdef's per-column
            // call
            // strips it just like it strips DESC/NULLS FIRST, returning a bare "email".
            statement.execute(
                    "CREATE INDEX opclass_index_table_ix_email ON opclass_index_table (email varchar_pattern_ops)");
        }

        ActualTable table = onlyTable(DIALECT.introspect(connection, ""), "opclass_index_table");

        assertThat(table.indexes()).hasSize(1);
        List<String> columns = table.indexes().getFirst().definition().columns();
        assertThat(columns.getFirst()).isEqualToIgnoringCase("email");
        assertThat(columns).hasSize(2);
        assertThat(columns.getLast()).isEqualTo("MODIFIERS(0:OPCLASS(varchar_pattern_ops))");
        assertThat(table.indexes().getFirst().definition())
                .isNotEqualTo(new IndexMeta(List.of("email"), false, ""));
    }

    // Pins DATABASE-POSTGRES-UNMATCHABLE-5.
    @Test
    void nonBtreeAccessMethodIsReportedWithATrailingUsingMarker(Connection connection)
            throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(
                    "CREATE TABLE hash_index_table (id bigint GENERATED ALWAYS AS IDENTITY "
                            + "PRIMARY KEY, email varchar(50))");
            statement.execute(
                    "CREATE INDEX hash_index_table_ix_email ON hash_index_table USING hash (email)");
        }

        ActualTable table = onlyTable(DIALECT.introspect(connection, ""), "hash_index_table");

        assertThat(table.indexes()).hasSize(1);
        List<String> columns = table.indexes().getFirst().definition().columns();
        // hash has no ordering concept, so no MODIFIERS marker — only the index-wide USING marker.
        assertThat(columns).containsExactlyInAnyOrder("email", "USING(hash)");
        assertThat(columns.getFirst()).isEqualToIgnoringCase("email");
        assertThat(table.indexes().getFirst().definition())
                .isNotEqualTo(new IndexMeta(List.of("email"), false, ""));
    }

    // --------------------------------------------------------------------------------------------
    // A non-default per-column collation folds into the same
    // trailing MODIFIERS(<position>:...) marker (key-column slot stays bare), and index-wide NULLS
    // NOT
    // DISTINCT gets its own trailing bare-literal marker element, the same shape USING(<amname>)
    // uses.
    // Both make the definition deliberately unmatchable, joining the family.
    // --------------------------------------------------------------------------------------------

    // Pins DATABASE-POSTGRES-UNMATCHABLE-10.
    @Test
    void nonDefaultPerColumnCollationIsReportedWithACollateModifierAndABareKeyColumnSlot(
            Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(
                    "CREATE TABLE collation_index_table (id bigint GENERATED ALWAYS AS IDENTITY "
                            + "PRIMARY KEY, email text)");
            // "C" is PostgreSQL's own built-in byte-order collation, always present regardless of
            // the
            // server's locale — pg_get_indexdef's per-column call strips it just like it strips
            // DESC/NULLS FIRST/the opclass, returning a bare "email".
            statement.execute(
                    "CREATE INDEX collation_index_table_ix_email ON collation_index_table (email COLLATE \"C\")");
        }

        ActualTable table = onlyTable(DIALECT.introspect(connection, ""), "collation_index_table");

        assertThat(table.indexes()).hasSize(1);
        List<String> columns = table.indexes().getFirst().definition().columns();
        // The key-column slot stays bare ("email"), never rewritten to carry the collation — same
        // A3
        // rationale as the ordering/opclass modifiers above.
        assertThat(columns.getFirst()).isEqualToIgnoringCase("email");
        assertThat(columns).hasSize(2);
        assertThat(columns.getLast()).isEqualTo("MODIFIERS(0:COLLATE(C))");
        assertThat(table.indexes().getFirst().definition())
                .isNotEqualTo(new IndexMeta(List.of("email"), false, ""));
    }

    // Pins DATABASE-POSTGRES-UNMATCHABLE-10.
    @Test
    void plainIndexOnATextColumnWithDefaultCollationReportsNoCollationMarker(Connection connection)
            throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(
                    "CREATE TABLE default_collation_table (id bigint GENERATED ALWAYS AS IDENTITY "
                            + "PRIMARY KEY, email text)");
            statement.execute(
                    "CREATE INDEX default_collation_table_ix_email ON default_collation_table (email)");
        }

        ActualTable table =
                onlyTable(DIALECT.introspect(connection, ""), "default_collation_table");

        // Convergence-critical false-positive check: a plain text-column index with no explicit
        // COLLATE
        // must get NO MODIFIERS(...) marker at all. The detection compares pg_index.indcollation
        // against
        // the column's own pg_attribute.attcollation, so both read as the same (default) oid here —
        // a
        // regression that instead compared against some other fixed "default" oid, or mis-read the
        // column's own collation, would make every plain text index falsely unmatchable and the
        // diff
        // would never converge.
        assertThat(table.indexes()).hasSize(1);
        assertThat(table.indexes().getFirst().definition())
                .isEqualTo(new IndexMeta(List.of("email"), false, ""));
    }

    // Pins DATABASE-POSTGRES-UNMATCHABLE-6.
    @Test
    void uniqueIndexWithNullsNotDistinctIsReportedAsTheFlag(Connection connection)
            throws SQLException {
        Assumptions.assumeTrue(
                connection.getMetaData().getDatabaseMajorVersion() >= 15,
                "NULLS NOT DISTINCT requires PostgreSQL >= 15 (pg_index.indnullsnotdistinct)");
        try (Statement statement = connection.createStatement()) {
            statement.execute(
                    "CREATE TABLE nulls_not_distinct_table (id bigint GENERATED ALWAYS AS IDENTITY "
                            + "PRIMARY KEY, email varchar(50))");
            statement.execute(
                    "CREATE UNIQUE INDEX nulls_not_distinct_table_ix_email ON "
                            + "nulls_not_distinct_table (email) NULLS NOT DISTINCT");
        }

        ActualTable table =
                onlyTable(DIALECT.introspect(connection, ""), "nulls_not_distinct_table");

        assertThat(table.indexes()).hasSize(1);
        IndexMeta readBack = table.indexes().getFirst().definition();
        // A modelled flag (DATABASE-POSTGRES-INTROSPECT-12), no marker element among the columns.
        assertThat(readBack.columns()).containsExactly("email");
        assertThat(readBack.unique()).isTrue();
        assertThat(readBack.nullsNotDistinct()).isTrue();
        assertThat(readBack).isNotEqualTo(new IndexMeta(List.of("email"), true, ""));
    }
}
