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
import org.kekrop.database.core.metadata.TableMeta;

// Pins DATABASE-POSTGRES-WHERE-1, DATABASE-POSTGRES-WHERE-2, DATABASE-POSTGRES-WHERE-4,
// DATABASE-POSTGRES-WHERE-6, DATABASE-POSTGRES-WHERE-13, DATABASE-POSTGRES-WHERE-14,
// DATABASE-POSTGRES-WHERE-16, DATABASE-POSTGRES-WHERE-17.
/**
 * SQL-text pins of the JSONB where predicates: the exact rendered text and bind slot list of each
 * operator, including the doubled-question-mark escape of the key-existence operators and its
 * non-effect on the placeholder order. No live database; the escape's effect through the PostgreSQL
 * JDBC driver is proven in {@code JsonbOperatorsIT}.
 */
@DisplayName("PostgresDialect JSONB where predicates")
class PostgresDialectJsonbWhereTest {

    private static final PostgresDialect DIALECT = new PostgresDialect();

    private static final TableMeta DOCS =
            new TableMeta(
                    "docs",
                    SchemaMode.MANAGED,
                    List.of(
                            new AttributeMeta("label", ColumnType.STRING, 50, -1, -1, false, null),
                            new AttributeMeta("doc", ColumnType.JSONB, -1, -1, -1, false, null)),
                    List.of());

    private static final BindSlot.WhereArray TEXT_ARRAY_0_1 =
            new BindSlot.WhereArray(List.of(0, 1), ColumnType.TEXT, "text");

    private static DmlStatement count(WherePredicate where) {
        return DIALECT.countSql("docs", DOCS, where);
    }

    // --- case-insensitive LIKE ------------------------------------------------------------------

    // Pins DATABASE-POSTGRES-WHERE-2, DATABASE-POSTGRES-WHERE-4.
    @Test
    @DisplayName("An ILIKE comparison renders column ILIKE ? with one WhereValue slot")
    void ilikeComparisonRendersTheOperatorWithOneSlot() {
        DmlStatement statement =
                count(new WherePredicate.Comparison("label", WherePredicate.Operator.ILIKE, 0));

        assertThat(statement.sql()).isEqualTo("SELECT COUNT(*) FROM docs WHERE label ILIKE ?");
        assertThat(statement.bindSlots()).containsExactly(new BindSlot.WhereValue(0));
    }

    // Pins DATABASE-POSTGRES-WHERE-17.
    @Test
    @DisplayName(
            "LIKE and ILIKE render with no ESCAPE clause, leaving the backslash as the escape character")
    void likeAndIlikeRenderWithoutAnEscapeClause() {
        DmlStatement like =
                count(new WherePredicate.Comparison("label", WherePredicate.Operator.LIKE, 0));
        DmlStatement ilike =
                count(new WherePredicate.Comparison("label", WherePredicate.Operator.ILIKE, 0));

        assertThat(like.sql()).isEqualTo("SELECT COUNT(*) FROM docs WHERE label LIKE ?");
        assertThat(ilike.sql()).doesNotContain("ESCAPE");
    }

    // --- containment ----------------------------------------------------------------------------

    @Test
    @DisplayName("Contains renders column @> ?::jsonb with one WhereValue slot")
    void containsRendersTheContainmentOperatorWithACast() {
        DmlStatement statement = count(new WherePredicate.Contains("doc", 0));

        assertThat(statement.sql()).isEqualTo("SELECT COUNT(*) FROM docs WHERE doc @> ?::jsonb");
        assertThat(statement.bindSlots()).containsExactly(new BindSlot.WhereValue(0));
    }

    @Test
    @DisplayName("ContainedBy renders column <@ ?::jsonb with one WhereValue slot")
    void containedByRendersTheInverseContainmentOperatorWithACast() {
        DmlStatement statement = count(new WherePredicate.ContainedBy("doc", 0));

        assertThat(statement.sql()).isEqualTo("SELECT COUNT(*) FROM docs WHERE doc <@ ?::jsonb");
        assertThat(statement.bindSlots()).containsExactly(new BindSlot.WhereValue(0));
    }

    // --- key existence: the operator form with the doubled question mark ------------------------

    @Test
    @DisplayName("HasKey renders column ?? ? with one WhereValue slot")
    void hasKeyRendersTheEscapedOperator() {
        DmlStatement statement = count(new WherePredicate.HasKey("doc", 0));

        assertThat(statement.sql()).isEqualTo("SELECT COUNT(*) FROM docs WHERE doc ?? ?");
        assertThat(statement.bindSlots()).containsExactly(new BindSlot.WhereValue(0));
    }

    @Test
    @DisplayName("HasAnyKey renders column ??| ? with one text-array slot over every key index")
    void hasAnyKeyRendersTheEscapedOperatorWithOneTextArraySlot() {
        DmlStatement statement = count(new WherePredicate.HasAnyKey("doc", List.of(0, 1)));

        assertThat(statement.sql()).isEqualTo("SELECT COUNT(*) FROM docs WHERE doc ??| ?");
        assertThat(statement.bindSlots()).containsExactly(TEXT_ARRAY_0_1);
    }

    @Test
    @DisplayName("HasAllKeys renders column ??& ? with one text-array slot over every key index")
    void hasAllKeysRendersTheEscapedOperatorWithOneTextArraySlot() {
        DmlStatement statement = count(new WherePredicate.HasAllKeys("doc", List.of(0, 1)));

        assertThat(statement.sql()).isEqualTo("SELECT COUNT(*) FROM docs WHERE doc ??& ?");
        assertThat(statement.bindSlots()).containsExactly(TEXT_ARRAY_0_1);
    }

    @Test
    @DisplayName("the key-existence predicates never render the jsonb_exists functions")
    void keyExistenceNeverRendersTheFunctionForm() {
        String sql =
                count(
                                new WherePredicate.And(
                                        List.of(
                                                new WherePredicate.HasKey("doc", 0),
                                                new WherePredicate.HasAnyKey("doc", List.of(1)),
                                                new WherePredicate.HasAllKeys("doc", List.of(2)))))
                        .sql();

        assertThat(sql).doesNotContain("jsonb_exists");
    }

    @Test
    @DisplayName(
            "the escape is not a placeholder: slots follow the single ? of each predicate in textual order")
    void theEscapeAddsNoSlotAndKeepsTheTextualSlotOrder() {
        DmlStatement statement =
                count(
                        new WherePredicate.And(
                                List.of(
                                        new WherePredicate.HasKey("doc", 0),
                                        new WherePredicate.Comparison(
                                                "label", WherePredicate.Operator.EQ, 1),
                                        new WherePredicate.HasAnyKey("doc", List.of(2, 3)),
                                        new WherePredicate.Contains("doc", 4))));

        assertThat(statement.sql())
                .isEqualTo(
                        "SELECT COUNT(*) FROM docs WHERE "
                                + "(doc ?? ? AND label = ? AND doc ??| ? AND doc @> ?::jsonb)");
        assertThat(statement.bindSlots())
                .containsExactly(
                        new BindSlot.WhereValue(0),
                        new BindSlot.WhereValue(1),
                        new BindSlot.WhereArray(List.of(2, 3), ColumnType.TEXT, "text"),
                        new BindSlot.WhereValue(4));
        assertThat(statement.sql().replace("??", "").chars().filter(c -> c == '?').count())
                .as("one real placeholder per slot once the escapes are removed")
                .isEqualTo(statement.bindSlots().size());
    }

    // --- path accessor --------------------------------------------------------------------------

    @Test
    @DisplayName(
            "PathComparison renders the parenthesized #>> accessor, the path array slot first, then the value")
    void pathComparisonRendersTheAccessorWithThePathSlotFirst() {
        DmlStatement statement =
                count(
                        new WherePredicate.PathComparison(
                                "doc", List.of(0, 1), WherePredicate.Operator.EQ, 2));

        assertThat(statement.sql()).isEqualTo("SELECT COUNT(*) FROM docs WHERE (doc #>> ?) = ?");
        assertThat(statement.bindSlots())
                .containsExactly(TEXT_ARRAY_0_1, new BindSlot.WhereValue(2));
    }

    @Test
    @DisplayName(
            "PathComparison renders the operator text of the plain comparison for every operator")
    void pathComparisonRendersEveryOperatorText() {
        assertThat(pathComparison(WherePredicate.Operator.NOT_EQ)).endsWith("(doc #>> ?) <> ?");
        assertThat(pathComparison(WherePredicate.Operator.LT)).endsWith("(doc #>> ?) < ?");
        assertThat(pathComparison(WherePredicate.Operator.LTE)).endsWith("(doc #>> ?) <= ?");
        assertThat(pathComparison(WherePredicate.Operator.GT)).endsWith("(doc #>> ?) > ?");
        assertThat(pathComparison(WherePredicate.Operator.GTE)).endsWith("(doc #>> ?) >= ?");
        assertThat(pathComparison(WherePredicate.Operator.LIKE)).endsWith("(doc #>> ?) LIKE ?");
    }

    private static String pathComparison(WherePredicate.Operator operator) {
        return count(new WherePredicate.PathComparison("doc", List.of(0), operator, 1)).sql();
    }

    @Test
    @DisplayName(
            "PathIsNull and PathIsNotNull render IS NULL / IS NOT NULL over the accessor, only the path slot")
    void pathNullChecksRenderOnlyThePathSlot() {
        DmlStatement isNull = count(new WherePredicate.PathIsNull("doc", List.of(0, 1)));
        DmlStatement isNotNull = count(new WherePredicate.PathIsNotNull("doc", List.of(0, 1)));

        assertThat(isNull.sql()).isEqualTo("SELECT COUNT(*) FROM docs WHERE (doc #>> ?) IS NULL");
        assertThat(isNull.bindSlots()).containsExactly(TEXT_ARRAY_0_1);
        assertThat(isNotNull.sql())
                .isEqualTo("SELECT COUNT(*) FROM docs WHERE (doc #>> ?) IS NOT NULL");
        assertThat(isNotNull.bindSlots()).containsExactly(TEXT_ARRAY_0_1);
    }

    @Test
    @DisplayName(
            "a non-empty PathIn renders = ANY(?) with the path array slot, then a text array slot of the values")
    void pathInRendersAnyOverATextArray() {
        DmlStatement statement =
                count(new WherePredicate.PathIn("doc", List.of(0, 1), List.of(2, 3, 4)));

        assertThat(statement.sql())
                .isEqualTo("SELECT COUNT(*) FROM docs WHERE (doc #>> ?) = ANY(?)");
        assertThat(statement.bindSlots())
                .containsExactly(
                        TEXT_ARRAY_0_1,
                        new BindSlot.WhereArray(List.of(2, 3, 4), ColumnType.TEXT, "text"));
    }

    @Test
    @DisplayName("an empty PathIn renders FALSE with no slot at all, the path slot included")
    void emptyPathInRendersFalseWithNoSlot() {
        DmlStatement statement = count(new WherePredicate.PathIn("doc", List.of(0), List.of()));

        assertThat(statement.sql()).isEqualTo("SELECT COUNT(*) FROM docs WHERE FALSE");
        assertThat(statement.bindSlots()).isEmpty();
    }

    @Test
    @DisplayName("JSONB predicates nest under Not and Or, with slots in textual order")
    void jsonbPredicatesNest() {
        DmlStatement statement =
                count(
                        new WherePredicate.Or(
                                List.of(
                                        new WherePredicate.Not(
                                                new WherePredicate.Contains("doc", 0)),
                                        new WherePredicate.PathIsNull("doc", List.of(1)))));

        assertThat(statement.sql())
                .isEqualTo(
                        "SELECT COUNT(*) FROM docs WHERE "
                                + "(NOT (doc @> ?::jsonb) OR (doc #>> ?) IS NULL)");
        assertThat(statement.bindSlots())
                .containsExactly(
                        new BindSlot.WhereValue(0),
                        new BindSlot.WhereArray(List.of(1), ColumnType.TEXT, "text"));
    }

    @Test
    @DisplayName("deleteWhereSql renders a JSONB predicate the same way")
    void deleteWhereRendersJsonbPredicate() {
        DmlStatement statement =
                DIALECT.deleteWhereSql("docs", DOCS, new WherePredicate.HasKey("doc", 0));

        assertThat(statement.sql()).isEqualTo("DELETE FROM docs WHERE doc ?? ?");
        assertThat(statement.bindSlots()).containsExactly(new BindSlot.WhereValue(0));
    }
}
