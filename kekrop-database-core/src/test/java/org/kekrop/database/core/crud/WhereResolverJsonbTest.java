package org.kekrop.database.core.crud;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropCondition;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.SchemaMode;
import org.kekrop.database.core.dialect.WherePredicate;
import org.kekrop.database.core.metadata.AttributeMeta;
import org.kekrop.database.core.metadata.EntityRegistry;
import org.kekrop.database.core.metadata.TableMeta;

// Pins DATABASE-CORE-WHERE-1, DATABASE-CORE-WHERE-16, DATABASE-CORE-WHERE-17,
// DATABASE-CORE-WHERE-18,
// DATABASE-QUERY-12.
/**
 * Bucket-A coverage for the resolution of the JSONB condition leaves by {@link WhereResolver}: the
 * predicate each leaf resolves to, the flattening order of the bind values (path elements and keys
 * before the compared values, left to right across a nested tree), and the eager refusal of every JSONB
 * operator on an attribute that is not {@code JSONB}.
 */
@DisplayName("WhereResolver JSONB operators")
class WhereResolverJsonbTest {

    private static final class JsonbProbeEntity implements KekropEntity {
        @Override
        public @Nullable Long id() {
            return null;
        }
    }

    private static final TableMeta META =
            new TableMeta(
                    "where_resolver_jsonb_probe",
                    SchemaMode.MANAGED,
                    List.of(
                            new AttributeMeta("name", ColumnType.STRING, 255, -1, -1, false, null),
                            new AttributeMeta("score", ColumnType.INT, -1, -1, -1, false, null),
                            new AttributeMeta("doc", ColumnType.JSONB, -1, -1, -1, false, null)),
                    List.of());

    @BeforeAll
    static void registerEntity() {
        EntityRegistry.register(JsonbProbeEntity.class, META);
        EntityRegistry.registerFieldNames(
                JsonbProbeEntity.class, Map.of("name", "name", "score", "score", "doc", "doc"));
    }

    private static ResolvedWhere resolve(KekropCondition condition) {
        return WhereResolver.resolve(JsonbProbeEntity.class, condition);
    }

    // --- resolution to predicates ---------------------------------------------------------------

    @Test
    @DisplayName(
            "contains and containedBy resolve to their predicates over one flattened json value")
    void containsAndContainedByResolve() {
        ResolvedWhere contains = resolve(KekropCondition.field("doc").contains("{\"a\":1}"));
        ResolvedWhere containedBy = resolve(KekropCondition.field("doc").containedBy("{\"b\":2}"));

        assertThat(contains.values()).containsExactly("{\"a\":1}");
        assertThat(contains.predicate()).isEqualTo(new WherePredicate.Contains("doc", 0));
        assertThat(containedBy.values()).containsExactly("{\"b\":2}");
        assertThat(containedBy.predicate()).isEqualTo(new WherePredicate.ContainedBy("doc", 0));
    }

    @Test
    @DisplayName("hasKey resolves to HasKey over one flattened key")
    void hasKeyResolves() {
        ResolvedWhere resolved = resolve(KekropCondition.field("doc").hasKey("cardId"));

        assertThat(resolved.values()).containsExactly("cardId");
        assertThat(resolved.predicate()).isEqualTo(new WherePredicate.HasKey("doc", 0));
    }

    @Test
    @DisplayName(
            "hasAnyKey and hasAllKeys resolve to predicates over every key's own index, in order")
    void hasAnyKeyAndHasAllKeysResolve() {
        ResolvedWhere any = resolve(KekropCondition.field("doc").hasAnyKey("a", "b", "c"));
        ResolvedWhere all = resolve(KekropCondition.field("doc").hasAllKeys("x", "y"));

        assertThat(any.values()).containsExactly("a", "b", "c");
        assertThat(any.predicate())
                .isEqualTo(new WherePredicate.HasAnyKey("doc", List.of(0, 1, 2)));
        assertThat(all.values()).containsExactly("x", "y");
        assertThat(all.predicate()).isEqualTo(new WherePredicate.HasAllKeys("doc", List.of(0, 1)));
    }

    @Test
    @DisplayName("a path comparison flattens the path elements first, then the compared value")
    void pathComparisonFlattensPathBeforeValue() {
        ResolvedWhere resolved =
                resolve(KekropCondition.field("doc").path("stats", "str").eq("18"));

        assertThat(resolved.values()).containsExactly("stats", "str", "18");
        assertThat(resolved.predicate())
                .isEqualTo(
                        new WherePredicate.PathComparison(
                                "doc", List.of(0, 1), WherePredicate.Operator.EQ, 2));
    }

    @Test
    @DisplayName(
            "every PathField comparison resolves to the matching Operator of the plain comparison")
    void everyPathComparisonResolvesItsOperator() {
        KekropCondition.PathField path = KekropCondition.field("doc").path("a");

        assertThat(resolve(path.notEq("v")).predicate())
                .isEqualTo(
                        new WherePredicate.PathComparison(
                                "doc", List.of(0), WherePredicate.Operator.NOT_EQ, 1));
        assertThat(resolve(path.lt("v")).predicate())
                .isEqualTo(
                        new WherePredicate.PathComparison(
                                "doc", List.of(0), WherePredicate.Operator.LT, 1));
        assertThat(resolve(path.lte("v")).predicate())
                .isEqualTo(
                        new WherePredicate.PathComparison(
                                "doc", List.of(0), WherePredicate.Operator.LTE, 1));
        assertThat(resolve(path.gt("v")).predicate())
                .isEqualTo(
                        new WherePredicate.PathComparison(
                                "doc", List.of(0), WherePredicate.Operator.GT, 1));
        assertThat(resolve(path.gte("v")).predicate())
                .isEqualTo(
                        new WherePredicate.PathComparison(
                                "doc", List.of(0), WherePredicate.Operator.GTE, 1));
        assertThat(resolve(path.like("v%")).predicate())
                .isEqualTo(
                        new WherePredicate.PathComparison(
                                "doc", List.of(0), WherePredicate.Operator.LIKE, 1));
    }

    @Test
    @DisplayName("a path IN flattens the path elements first, then every listed value")
    void pathInFlattensPathBeforeValues() {
        ResolvedWhere resolved = resolve(KekropCondition.field("doc").path("a", "b").in("x", "y"));

        assertThat(resolved.values()).containsExactly("a", "b", "x", "y");
        assertThat(resolved.predicate())
                .isEqualTo(new WherePredicate.PathIn("doc", List.of(0, 1), List.of(2, 3)));
    }

    @Test
    @DisplayName("a path IN over an empty list resolves with empty valueIndexes")
    void pathInOverAnEmptyListResolvesWithEmptyValueIndexes() {
        ResolvedWhere resolved = resolve(KekropCondition.field("doc").path("a").in(List.of()));

        assertThat(resolved.predicate())
                .isEqualTo(new WherePredicate.PathIn("doc", List.of(0), List.of()));
    }

    @Test
    @DisplayName("path isNull and isNotNull resolve to predicates carrying only the path indexes")
    void pathIsNullAndIsNotNullResolve() {
        ResolvedWhere isNull = resolve(KekropCondition.field("doc").path("a", "0").isNull());
        ResolvedWhere isNotNull = resolve(KekropCondition.field("doc").path("a", "0").isNotNull());

        assertThat(isNull.values()).containsExactly("a", "0");
        assertThat(isNull.predicate())
                .isEqualTo(new WherePredicate.PathIsNull("doc", List.of(0, 1)));
        assertThat(isNotNull.values()).containsExactly("a", "0");
        assertThat(isNotNull.predicate())
                .isEqualTo(new WherePredicate.PathIsNotNull("doc", List.of(0, 1)));
    }

    @Test
    @DisplayName(
            "JSONB leaves inside and/not flatten left to right across the whole tree in one walk")
    void jsonbLeavesFlattenAcrossANestedTree() {
        ResolvedWhere resolved =
                resolve(
                        KekropCondition.and(
                                KekropCondition.field("doc").hasKey("k"),
                                KekropCondition.not(
                                        KekropCondition.field("doc").path("p", "q").eq("v")),
                                KekropCondition.field("name").eq("Ada"),
                                KekropCondition.field("doc").contains("{}")));

        assertThat(resolved.values()).containsExactly("k", "p", "q", "v", "Ada", "{}");
        assertThat(resolved.predicate())
                .isEqualTo(
                        new WherePredicate.And(
                                List.of(
                                        new WherePredicate.HasKey("doc", 0),
                                        new WherePredicate.Not(
                                                new WherePredicate.PathComparison(
                                                        "doc",
                                                        List.of(1, 2),
                                                        WherePredicate.Operator.EQ,
                                                        3)),
                                        new WherePredicate.Comparison(
                                                "name", WherePredicate.Operator.EQ, 4),
                                        new WherePredicate.Contains("doc", 5))));
    }

    // --- refusal on an attribute that is not JSONB ----------------------------------------------

    @Test
    @DisplayName(
            "every JSONB operator on a STRING attribute fails fast, addressed by the field and the STRING type")
    void everyJsonbOperatorOnAStringAttributeFailsFast() {
        KekropCondition.Field name = KekropCondition.field("name");
        List<KekropCondition> conditions =
                List.of(
                        name.contains("{}"),
                        name.containedBy("{}"),
                        name.hasKey("a"),
                        name.hasAnyKey("a", "b"),
                        name.hasAllKeys("a", "b"),
                        name.path("a").eq("x"),
                        name.path("a").notEq("x"),
                        name.path("a").lt("x"),
                        name.path("a").lte("x"),
                        name.path("a").gt("x"),
                        name.path("a").gte("x"),
                        name.path("a").like("x%"),
                        name.path("a").in("x", "y"),
                        name.path("a").isNull(),
                        name.path("a").isNotNull());

        for (KekropCondition condition : conditions) {
            assertThatThrownBy(() -> resolve(condition))
                    .as(condition.toString())
                    .isInstanceOf(KekropDatabaseException.class)
                    .hasMessageContaining("name")
                    .hasMessageContaining("STRING");
        }
    }

    @Test
    @DisplayName("a JSONB operator on an INT attribute and on the id key fails fast")
    void jsonbOperatorOnANonJsonbNonStringAttributeFailsFast() {
        assertThatThrownBy(() -> resolve(KekropCondition.field("score").hasKey("a")))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("score")
                .hasMessageContaining("INT");
        assertThatThrownBy(() -> resolve(KekropCondition.field("id").contains("{}")))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("id");
        assertThatThrownBy(() -> resolve(KekropCondition.field("id").path("a").isNull()))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("id");
    }

    @Test
    @DisplayName("a failure anywhere in a nested tree fails the whole resolve")
    void aFailureInANestedTreeFailsTheWholeResolve() {
        KekropCondition tree =
                KekropCondition.or(
                        KekropCondition.field("doc").hasKey("a"),
                        KekropCondition.and(
                                KekropCondition.field("name").eq("Ada"),
                                KekropCondition.not(KekropCondition.field("name").hasKey("a"))));

        assertThatThrownBy(() -> resolve(tree))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("name");
    }

    @Test
    @DisplayName(
            "an unknown field with a JSONB operator fails as an unknown field, naming the known fields")
    void unknownFieldWithAJsonbOperatorFailsAsUnknownField() {
        assertThatThrownBy(() -> resolve(KekropCondition.field("nope").hasKey("a")))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("nope")
                .hasMessageContaining("doc");
    }

    @Test
    @DisplayName(
            "the operators of the scalar set other than eq/notEq/in/isNull/isNotNull stay refused on JSONB")
    void scalarRefusalsOnJsonbRemain() {
        assertThatThrownBy(() -> resolve(KekropCondition.field("doc").like("%a%")))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("doc");
        assertThatThrownBy(() -> resolve(KekropCondition.field("doc").gt("{}")))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("doc");
    }

    @Test
    @DisplayName("a path comparison on a non-JSONB attribute names the Java method the user wrote")
    void pathRefusalNamesTheJavaMethod() {
        KekropCondition.PathField path = KekropCondition.field("name").path("a");

        assertThatThrownBy(() -> resolve(path.eq("x"))).hasMessageContaining("path(...).eq ");
        assertThatThrownBy(() -> resolve(path.notEq("x"))).hasMessageContaining("path(...).notEq ");
        assertThatThrownBy(() -> resolve(path.lte("x"))).hasMessageContaining("path(...).lte ");
        assertThatThrownBy(() -> resolve(path.like("x"))).hasMessageContaining("path(...).like ");
    }
}
