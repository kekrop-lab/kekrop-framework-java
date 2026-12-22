package org.kekrop.database;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

// Pins DATABASE-CONDITION-3, DATABASE-CONDITION-12, DATABASE-CONDITION-13, DATABASE-CONDITION-14.
/**
 * Bucket-A coverage for the JSONB operators of {@link KekropCondition}: DSL construction of every new
 * leaf, the {@code path(...)} builder with its string operator set, and the construction refusals (a
 * {@code null} argument, an empty key, an empty path), including by direct construction of a leaf.
 * Applicability to an attribute type is {@code WhereResolver}'s job, in {@code kekrop-database-core}.
 */
@DisplayName("KekropCondition JSONB operators")
class KekropConditionJsonbTest {

    // --- construction of the key / containment leaves -------------------------------------------

    @Test
    @DisplayName(
            "contains(json) and containedBy(json) build their leaves carrying the field name and the text")
    void containsAndContainedByBuildLeaves() {
        KekropCondition contains = KekropCondition.field("doc").contains("{\"a\": 1}");
        KekropCondition containedBy = KekropCondition.field("doc").containedBy("{\"a\": 1}");

        assertThat(contains).isEqualTo(new KekropCondition.Contains("doc", "{\"a\": 1}"));
        assertThat(containedBy).isEqualTo(new KekropCondition.ContainedBy("doc", "{\"a\": 1}"));
    }

    @Test
    @DisplayName("hasKey(key) builds a HasKey leaf carrying the field name and the key")
    void hasKeyBuildsLeaf() {
        KekropCondition condition = KekropCondition.field("doc").hasKey("cardId");

        assertThat(condition).isEqualTo(new KekropCondition.HasKey("doc", "cardId"));
    }

    @Test
    @DisplayName(
            "hasAnyKey(first, rest...) and hasAllKeys(first, rest...) collect every key, in call order")
    void hasAnyKeyAndHasAllKeysCollectKeysInOrder() {
        KekropCondition any = KekropCondition.field("doc").hasAnyKey("a", "b", "c");
        KekropCondition all = KekropCondition.field("doc").hasAllKeys("x", "y");
        KekropCondition single = KekropCondition.field("doc").hasAnyKey("only");

        assertThat(((KekropCondition.HasAnyKey) any).keys()).containsExactly("a", "b", "c");
        assertThat(((KekropCondition.HasAnyKey) any).fieldName()).isEqualTo("doc");
        assertThat(((KekropCondition.HasAllKeys) all).keys()).containsExactly("x", "y");
        assertThat(((KekropCondition.HasAnyKey) single).keys()).containsExactly("only");
    }

    @Test
    @DisplayName(
            "the keys of a key-list leaf are an unmodifiable copy, detached from the caller's list")
    void keyListIsAnUnmodifiableCopy() {
        List<String> source = new ArrayList<>(List.of("a", "b"));

        KekropCondition.HasAnyKey leaf = new KekropCondition.HasAnyKey("doc", source);
        source.add("c");

        assertThat(leaf.keys()).containsExactly("a", "b");
        assertThatThrownBy(() -> leaf.keys().add("z"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    // --- construction of the path leaves --------------------------------------------------------

    @Test
    @DisplayName(
            "path(first, rest...) collects the path in call order, an array index being an ordinary element")
    void pathCollectsElementsInOrder() {
        KekropCondition condition =
                KekropCondition.field("doc").path("items", "0", "name").eq("Sword");

        assertThat(condition).isInstanceOf(KekropCondition.PathCompare.class);
        KekropCondition.PathCompare compare = (KekropCondition.PathCompare) condition;
        assertThat(compare.fieldName()).isEqualTo("doc");
        assertThat(compare.path()).containsExactly("items", "0", "name");
        assertThat(compare.value()).isEqualTo("Sword");
        assertThat(compare.operator().name()).isEqualTo("EQ");
    }

    @Test
    @DisplayName("every PathField comparison builds a PathCompare with its own operator constant")
    void everyPathComparisonCarriesItsOperator() {
        KekropCondition.PathField path = KekropCondition.field("doc").path("a");

        assertThat(((KekropCondition.PathCompare) path.eq("v")).operator().name()).isEqualTo("EQ");
        assertThat(((KekropCondition.PathCompare) path.notEq("v")).operator().name())
                .isEqualTo("NOT_EQ");
        assertThat(((KekropCondition.PathCompare) path.lt("v")).operator().name()).isEqualTo("LT");
        assertThat(((KekropCondition.PathCompare) path.lte("v")).operator().name())
                .isEqualTo("LTE");
        assertThat(((KekropCondition.PathCompare) path.gt("v")).operator().name()).isEqualTo("GT");
        assertThat(((KekropCondition.PathCompare) path.gte("v")).operator().name())
                .isEqualTo("GTE");
        assertThat(((KekropCondition.PathCompare) path.like("v%")).operator().name())
                .isEqualTo("LIKE");
    }

    @Test
    @DisplayName(
            "PathField in(first, rest...) and in(List) collect every value in order; in(List) accepts an "
                    + "empty list")
    void pathInCollectsValuesInOrderAndAcceptsAnEmptyList() {
        KekropCondition.PathField path = KekropCondition.field("doc").path("a", "b");

        KekropCondition.PathIn varargs = (KekropCondition.PathIn) path.in("x", "y", "z");
        KekropCondition.PathIn list = (KekropCondition.PathIn) path.in(List.of("p", "q"));
        KekropCondition.PathIn empty = (KekropCondition.PathIn) path.in(List.of());

        assertThat(varargs.fieldName()).isEqualTo("doc");
        assertThat(varargs.path()).containsExactly("a", "b");
        assertThat(varargs.values()).containsExactly("x", "y", "z");
        assertThat(list.values()).containsExactly("p", "q");
        assertThat(empty.values()).isEmpty();
    }

    @Test
    @DisplayName(
            "PathField isNull() and isNotNull() build PathIsNull and PathIsNotNull over the path")
    void pathIsNullAndIsNotNullBuildLeaves() {
        KekropCondition.PathField path = KekropCondition.field("doc").path("a", "b");

        assertThat(path.isNull())
                .isEqualTo(new KekropCondition.PathIsNull("doc", List.of("a", "b")));
        assertThat(path.isNotNull())
                .isEqualTo(new KekropCondition.PathIsNotNull("doc", List.of("a", "b")));
    }

    @Test
    @DisplayName("the path of a path leaf is an unmodifiable copy, detached from the caller's list")
    void pathIsAnUnmodifiableCopy() {
        List<String> source = new ArrayList<>(List.of("a", "b"));

        KekropCondition.PathIsNull leaf = new KekropCondition.PathIsNull("doc", source);
        source.add("c");

        assertThat(leaf.path()).containsExactly("a", "b");
        assertThatThrownBy(() -> leaf.path().add("z"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("the new leaves compose with and/or/not like every other leaf")
    void newLeavesComposeWithCombinators() {
        KekropCondition has = KekropCondition.field("doc").hasKey("a");
        KekropCondition path = KekropCondition.field("doc").path("b").isNotNull();

        KekropCondition.And and =
                (KekropCondition.And) KekropCondition.and(has, KekropCondition.not(path));

        assertThat(and.operands()).containsExactly(has, KekropCondition.not(path));
    }

    // --- refusals -------------------------------------------------------------------------------

    @Test
    @DisplayName("contains(null) and containedBy(null) fail fast with a KekropDatabaseException")
    void containsNullFailsFast() {
        KekropCondition.Field field = KekropCondition.field("doc");

        assertThatThrownBy(() -> field.contains(null)).isInstanceOf(KekropDatabaseException.class);
        assertThatThrownBy(() -> field.containedBy(null))
                .isInstanceOf(KekropDatabaseException.class);
    }

    @Test
    @DisplayName(
            "an empty-string json is not refused at construction: JSON validity is the database's")
    void emptyJsonIsNotRefusedAtConstruction() {
        KekropCondition.Field field = KekropCondition.field("doc");

        assertThat(field.contains("")).isEqualTo(new KekropCondition.Contains("doc", ""));
        assertThat(field.containedBy("")).isEqualTo(new KekropCondition.ContainedBy("doc", ""));
    }

    @Test
    @DisplayName("hasKey(null) and hasKey(\"\") fail fast")
    void hasKeyRejectsNullAndEmpty() {
        KekropCondition.Field field = KekropCondition.field("doc");

        assertThatThrownBy(() -> field.hasKey(null)).isInstanceOf(KekropDatabaseException.class);
        assertThatThrownBy(() -> field.hasKey("")).isInstanceOf(KekropDatabaseException.class);
    }

    @Test
    @DisplayName(
            "hasAnyKey and hasAllKeys reject a null or empty first key and a null or empty element of rest")
    void keyListsRejectNullAndEmptyElements() {
        KekropCondition.Field field = KekropCondition.field("doc");

        assertThatThrownBy(() -> field.hasAnyKey(null)).isInstanceOf(KekropDatabaseException.class);
        assertThatThrownBy(() -> field.hasAnyKey("")).isInstanceOf(KekropDatabaseException.class);
        assertThatThrownBy(() -> field.hasAnyKey("a", (String) null))
                .isInstanceOf(KekropDatabaseException.class);
        assertThatThrownBy(() -> field.hasAnyKey("a", ""))
                .isInstanceOf(KekropDatabaseException.class);
        assertThatThrownBy(() -> field.hasAllKeys(null))
                .isInstanceOf(KekropDatabaseException.class);
        assertThatThrownBy(() -> field.hasAllKeys("")).isInstanceOf(KekropDatabaseException.class);
        assertThatThrownBy(() -> field.hasAllKeys("a", (String) null))
                .isInstanceOf(KekropDatabaseException.class);
        assertThatThrownBy(() -> field.hasAllKeys("a", ""))
                .isInstanceOf(KekropDatabaseException.class);
    }

    @Test
    @DisplayName(
            "path(...) rejects a null or empty first element and a null or empty element of rest")
    void pathRejectsNullAndEmptyElements() {
        KekropCondition.Field field = KekropCondition.field("doc");

        assertThatThrownBy(() -> field.path(null)).isInstanceOf(KekropDatabaseException.class);
        assertThatThrownBy(() -> field.path("")).isInstanceOf(KekropDatabaseException.class);
        assertThatThrownBy(() -> field.path("a", (String) null))
                .isInstanceOf(KekropDatabaseException.class);
        assertThatThrownBy(() -> field.path("a", "")).isInstanceOf(KekropDatabaseException.class);
    }

    @Test
    @DisplayName(
            "a PathField comparison with a null value fails fast, pointing at isNull()/isNotNull()")
    void pathComparisonRejectsNullValue() {
        KekropCondition.PathField path = KekropCondition.field("doc").path("a");

        assertThatThrownBy(() -> path.eq(null))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("isNull");
        assertThatThrownBy(() -> path.notEq(null))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("isNotNull");
        assertThatThrownBy(() -> path.lt(null)).isInstanceOf(KekropDatabaseException.class);
        assertThatThrownBy(() -> path.lte(null)).isInstanceOf(KekropDatabaseException.class);
        assertThatThrownBy(() -> path.gt(null)).isInstanceOf(KekropDatabaseException.class);
        assertThatThrownBy(() -> path.gte(null)).isInstanceOf(KekropDatabaseException.class);
        assertThatThrownBy(() -> path.like(null)).isInstanceOf(KekropDatabaseException.class);
    }

    @Test
    @DisplayName(
            "a null PathField comparison value names the Java method the user wrote, never the enum constant")
    void pathComparisonNullMessageNamesTheJavaMethod() {
        KekropCondition.PathField path = KekropCondition.field("doc").path("a");

        assertThatThrownBy(() -> path.eq(null)).hasMessageContaining("path(...).eq(null)");
        assertThatThrownBy(() -> path.notEq(null)).hasMessageContaining("path(...).notEq(null)");
        assertThatThrownBy(() -> path.lt(null)).hasMessageContaining("path(...).lt(null)");
        assertThatThrownBy(() -> path.lte(null)).hasMessageContaining("path(...).lte(null)");
        assertThatThrownBy(() -> path.gt(null)).hasMessageContaining("path(...).gt(null)");
        assertThatThrownBy(() -> path.gte(null)).hasMessageContaining("path(...).gte(null)");
        assertThatThrownBy(() -> path.like(null)).hasMessageContaining("path(...).like(null)");
    }

    @Test
    @DisplayName(
            "PathField in(...) rejects a null first value and a null element anywhere in rest or in the list")
    void pathInRejectsNullElements() {
        KekropCondition.PathField path = KekropCondition.field("doc").path("a");

        assertThatThrownBy(() -> path.in(null, "b")).isInstanceOf(KekropDatabaseException.class);
        assertThatThrownBy(() -> path.in("a", "b", null))
                .isInstanceOf(KekropDatabaseException.class);
        assertThatThrownBy(() -> path.in(Arrays.asList("a", null)))
                .isInstanceOf(KekropDatabaseException.class);
    }

    @Test
    @DisplayName(
            "direct construction of a leaf is guarded exactly like the builder: null, empty key, empty "
                    + "keys list, empty path list")
    void directConstructionIsGuarded() {
        assertThatThrownBy(() -> new KekropCondition.Contains("doc", null))
                .isInstanceOf(KekropDatabaseException.class);
        assertThatThrownBy(() -> new KekropCondition.ContainedBy("doc", null))
                .isInstanceOf(KekropDatabaseException.class);
        assertThatThrownBy(() -> new KekropCondition.HasKey("doc", ""))
                .isInstanceOf(KekropDatabaseException.class);
        assertThatThrownBy(() -> new KekropCondition.HasAnyKey("doc", List.of()))
                .isInstanceOf(KekropDatabaseException.class);
        assertThatThrownBy(() -> new KekropCondition.HasAllKeys("doc", List.of()))
                .isInstanceOf(KekropDatabaseException.class);
        assertThatThrownBy(() -> new KekropCondition.HasAllKeys("doc", List.of("a", "")))
                .isInstanceOf(KekropDatabaseException.class);
        assertThatThrownBy(() -> new KekropCondition.PathIsNull("doc", List.of()))
                .isInstanceOf(KekropDatabaseException.class);
        assertThatThrownBy(() -> new KekropCondition.PathIsNotNull("doc", List.of("a", "")))
                .isInstanceOf(KekropDatabaseException.class);
        assertThatThrownBy(() -> new KekropCondition.PathIn("doc", List.of(), List.of("x")))
                .isInstanceOf(KekropDatabaseException.class);
        // Deliberately violates the not-null element contract: the compact constructor must refuse
        // it.
        List<String> valuesWithNull = Arrays.asList("x", null);
        assertThatThrownBy(() -> new KekropCondition.PathIn("doc", List.of("a"), valuesWithNull))
                .isInstanceOf(KekropDatabaseException.class);
    }

    @Test
    @DisplayName("a PathIn leaf accepts an empty values list by direct construction")
    void pathInAcceptsEmptyValuesByDirectConstruction() {
        KekropCondition.PathIn in = new KekropCondition.PathIn("doc", List.of("a"), List.of());

        assertThat(in.values()).isEmpty();
    }
}
