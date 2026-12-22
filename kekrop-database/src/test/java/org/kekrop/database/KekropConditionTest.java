package org.kekrop.database;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

// Pins DATABASE-CONDITION-2, DATABASE-CONDITION-3, DATABASE-CONDITION-4, DATABASE-CONDITION-7,
// DATABASE-CONDITION-8, DATABASE-CONDITION-9, DATABASE-CONDITION-16.
/**
 * Bucket-A coverage for {@link KekropCondition} ({@code DATABASE-CONDITION-1}):
 * DSL construction for every closed-set operator, the n-ary {@code and}/{@code or} arity guarantee, and
 * the "{@code = NULL} trap" fail-fast on every comparison operator (including every element of {@code
 * in(...)}). Entity-context validation (unknown field, value/attribute-type mismatch, applicability) is
 * {@code WhereResolver}'s job, in {@code kekrop-database-core} — this tree is built detached from any
 * entity context, so it is out of scope here.
 */
@DisplayName("KekropCondition")
class KekropConditionTest {

    @Test
    @DisplayName("field(name).eq(value) builds an Eq leaf carrying the field name and value")
    void eqBuildsLeaf() {
        KekropCondition condition = KekropCondition.field("name").eq("Ada");

        assertThat(condition).isInstanceOf(KekropCondition.Eq.class);
        KekropCondition.Eq eq = (KekropCondition.Eq) condition;
        assertThat(eq.fieldName()).isEqualTo("name");
        assertThat(eq.value()).isEqualTo("Ada");
    }

    @Test
    @DisplayName("every comparison operator builds its matching leaf type")
    void everyComparisonOperatorBuildsItsLeafType() {
        KekropCondition.Field field = KekropCondition.field("score");

        assertThat(field.eq(1)).isInstanceOf(KekropCondition.Eq.class);
        assertThat(field.notEq(1)).isInstanceOf(KekropCondition.NotEq.class);
        assertThat(field.lt(1)).isInstanceOf(KekropCondition.Lt.class);
        assertThat(field.lte(1)).isInstanceOf(KekropCondition.Lte.class);
        assertThat(field.gt(1)).isInstanceOf(KekropCondition.Gt.class);
        assertThat(field.gte(1)).isInstanceOf(KekropCondition.Gte.class);
        assertThat(KekropCondition.field("name").like("A%"))
                .isInstanceOf(KekropCondition.Like.class);
        assertThat(field.isNull()).isInstanceOf(KekropCondition.IsNull.class);
        assertThat(field.isNotNull()).isInstanceOf(KekropCondition.IsNotNull.class);
    }

    @Test
    @DisplayName("in(first, rest...) collects every value, in call order")
    void inCollectsEveryValueInOrder() {
        KekropCondition condition = KekropCondition.field("status").in("A", "B", "C");

        assertThat(condition).isInstanceOf(KekropCondition.In.class);
        KekropCondition.In in = (KekropCondition.In) condition;
        assertThat(in.fieldName()).isEqualTo("status");
        assertThat(in.values()).containsExactly("A", "B", "C");
    }

    @Test
    @DisplayName(
            "in(first) with no rest is a single-element condition — the signature guarantees at "
                    + "least one value")
    void inWithNoRestIsSingleElement() {
        KekropCondition.In in = (KekropCondition.In) KekropCondition.field("status").in("A");

        assertThat(in.values()).containsExactly("A");
    }

    @Test
    @DisplayName("and(first, second, rest...) combines every operand, in call order")
    void andCombinesEveryOperandInOrder() {
        KekropCondition a = KekropCondition.field("a").eq(1);
        KekropCondition b = KekropCondition.field("b").eq(2);
        KekropCondition c = KekropCondition.field("c").eq(3);

        KekropCondition.And and = (KekropCondition.And) KekropCondition.and(a, b, c);

        assertThat(and.operands()).containsExactly(a, b, c);
    }

    @Test
    @DisplayName("or(first, second, rest...) combines every operand, in call order")
    void orCombinesEveryOperandInOrder() {
        KekropCondition a = KekropCondition.field("a").eq(1);
        KekropCondition b = KekropCondition.field("b").eq(2);

        KekropCondition.Or or = (KekropCondition.Or) KekropCondition.or(a, b);

        assertThat(or.operands()).containsExactly(a, b);
    }

    @Test
    @DisplayName("not(condition) wraps the operand")
    void notWrapsTheOperand() {
        KekropCondition inner = KekropCondition.field("active").eq(true);

        KekropCondition.Not not = (KekropCondition.Not) KekropCondition.not(inner);

        assertThat(not.operand()).isEqualTo(inner);
    }

    @Test
    @DisplayName("and/or/not nest freely — grouping IS the tree's nesting")
    void combinatorsNestFreely() {
        KekropCondition tree =
                KekropCondition.and(
                        KekropCondition.field("active").eq(true),
                        KekropCondition.or(
                                KekropCondition.field("name").like("A%"),
                                KekropCondition.not(KekropCondition.field("score").isNull())));

        assertThat(tree).isInstanceOf(KekropCondition.And.class);
        List<KekropCondition> operands = ((KekropCondition.And) tree).operands();
        assertThat(operands).hasSize(2);
        assertThat(operands.get(1)).isInstanceOf(KekropCondition.Or.class);
    }

    // --- the "= NULL trap": every comparison operator rejects a null value ----------------------

    @Test
    @DisplayName("eq(null) fails fast, pointing at isNull()")
    void eqNullFailsFast() {
        assertThatThrownBy(() -> KekropCondition.field("name").eq(null))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("name")
                .hasMessageContaining("isNull");
    }

    @Test
    @DisplayName("notEq(null) fails fast, pointing at isNotNull()")
    void notEqNullFailsFast() {
        assertThatThrownBy(() -> KekropCondition.field("name").notEq(null))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("isNotNull");
    }

    @Test
    @DisplayName("lt/lte/gt/gte(null) each fail fast")
    void orderingOperatorsRejectNull() {
        KekropCondition.Field field = KekropCondition.field("score");

        assertThatThrownBy(() -> field.lt(null)).isInstanceOf(KekropDatabaseException.class);
        assertThatThrownBy(() -> field.lte(null)).isInstanceOf(KekropDatabaseException.class);
        assertThatThrownBy(() -> field.gt(null)).isInstanceOf(KekropDatabaseException.class);
        assertThatThrownBy(() -> field.gte(null)).isInstanceOf(KekropDatabaseException.class);
    }

    @Test
    @DisplayName("in(...) rejects a null first value")
    void inRejectsNullFirstValue() {
        assertThatThrownBy(() -> KekropCondition.field("status").in(null, "B"))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("isNull");
    }

    @Test
    @DisplayName("in(...) rejects a null element anywhere in rest, not only the first position")
    void inRejectsNullRestElement() {
        assertThatThrownBy(() -> KekropCondition.field("status").in("A", "B", null))
                .isInstanceOf(KekropDatabaseException.class);
    }

    @Test
    @DisplayName(
            "like(null) fails fast, pointing at isNull()/isNotNull() — same '= NULL' trap as every "
                    + "other comparison operator")
    void likeNullFailsFast() {
        assertThatThrownBy(() -> KekropCondition.field("name").like(null))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("name")
                .hasMessageContaining("isNull");
    }

    // Pins DATABASE-CONDITION-16.
    @Test
    @DisplayName(
            "field(name).likeIgnoreCase(pattern) builds a LikeIgnoreCase leaf carrying the field name and pattern")
    void likeIgnoreCaseBuildsLeaf() {
        KekropCondition condition = KekropCondition.field("name").likeIgnoreCase("%elf%");

        assertThat(condition).isInstanceOf(KekropCondition.LikeIgnoreCase.class);
        KekropCondition.LikeIgnoreCase leaf = (KekropCondition.LikeIgnoreCase) condition;
        assertThat(leaf.fieldName()).isEqualTo("name");
        assertThat(leaf.pattern()).isEqualTo("%elf%");
    }

    // Pins DATABASE-CONDITION-4, DATABASE-CONDITION-16.
    @Test
    @DisplayName("likeIgnoreCase(null) fails fast, pointing at isNull()/isNotNull()")
    void likeIgnoreCaseNullFailsFast() {
        assertThatThrownBy(() -> KekropCondition.field("name").likeIgnoreCase(null))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("name")
                .hasMessageContaining("isNull");
    }

    // Pins DATABASE-CONDITION-4, DATABASE-CONDITION-16.
    @Test
    @DisplayName("LikeIgnoreCase rejects a null pattern even via direct record construction")
    void likeIgnoreCaseRejectsNullViaDirectConstruction() {
        assertThatThrownBy(() -> new KekropCondition.LikeIgnoreCase("f", null))
                .isInstanceOf(KekropDatabaseException.class);
    }

    // --- arity is enforced even against direct record construction, bypassing the static factories
    // ---

    @Test
    @DisplayName(
            "new And(List.of()) fails fast — an empty And is unrepresentable, even via direct "
                    + "record construction")
    void andRejectsEmptyOperandListViaDirectConstruction() {
        assertThatThrownBy(() -> new KekropCondition.And(List.of()))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("and(");
    }

    @Test
    @DisplayName(
            "new And(List.of(single)) fails fast — a singleton And is unrepresentable, even via "
                    + "direct record construction")
    void andRejectsSingletonOperandListViaDirectConstruction() {
        KekropCondition single = KekropCondition.field("a").eq(1);

        assertThatThrownBy(() -> new KekropCondition.And(List.of(single)))
                .isInstanceOf(KekropDatabaseException.class);
    }

    @Test
    @DisplayName(
            "new Or(List.of()) fails fast — an empty Or is unrepresentable, even via direct "
                    + "record construction")
    void orRejectsEmptyOperandListViaDirectConstruction() {
        assertThatThrownBy(() -> new KekropCondition.Or(List.of()))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("or(");
    }

    @Test
    @DisplayName(
            "new Or(List.of(single)) fails fast — a singleton Or is unrepresentable, even via "
                    + "direct record construction")
    void orRejectsSingletonOperandListViaDirectConstruction() {
        KekropCondition single = KekropCondition.field("a").eq(1);

        assertThatThrownBy(() -> new KekropCondition.Or(List.of(single)))
                .isInstanceOf(KekropDatabaseException.class);
    }

    @Test
    @DisplayName(
            "new In(fieldName, List.of()) is legal — an empty IN matches no row, no longer a "
                    + "fail-fast, even via direct record construction")
    void inAcceptsEmptyValueListViaDirectConstruction() {
        KekropCondition.In in = new KekropCondition.In("status", List.of());

        assertThat(in.fieldName()).isEqualTo("status");
        assertThat(in.values()).isEmpty();
    }

    // --- all/none and in(List) ------------------------------------------------------

    @Test
    @DisplayName("all() builds a standalone All condition")
    void allBuildsAllCondition() {
        assertThat(KekropCondition.all()).isInstanceOf(KekropCondition.All.class);
    }

    @Test
    @DisplayName("none() builds a standalone None condition")
    void noneBuildsNoneCondition() {
        assertThat(KekropCondition.none()).isInstanceOf(KekropCondition.None.class);
    }

    @Test
    @DisplayName("field(name).in(List) collects every value, in list order")
    void inListOverloadCollectsEveryValueInOrder() {
        KekropCondition condition = KekropCondition.field("status").in(List.of("A", "B", "C"));

        assertThat(condition).isInstanceOf(KekropCondition.In.class);
        KekropCondition.In in = (KekropCondition.In) condition;
        assertThat(in.fieldName()).isEqualTo("status");
        assertThat(in.values()).containsExactly("A", "B", "C");
    }

    @Test
    @DisplayName(
            "field(name).in(List.of()) is legal and matches no row — unlike the varargs "
                    + "overload, an empty list is a valid call here")
    void inListOverloadAcceptsEmptyList() {
        KekropCondition condition = KekropCondition.field("status").in(List.of());

        assertThat(condition).isInstanceOf(KekropCondition.In.class);
        assertThat(((KekropCondition.In) condition).values()).isEmpty();
    }

    @Test
    @DisplayName(
            "field(name).in(List) rejects a null element, the same '= NULL' trap as the varargs "
                    + "overload")
    void inListOverloadRejectsNullElement() {
        assertThatThrownBy(() ->
                        KekropCondition.field("status").in(java.util.Arrays.asList("A", null)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("isNull");
    }

    // --- leaf guards, enum values and all()/none() semantics
    // --------------------------------------------

    @Test
    @DisplayName("every comparison leaf rejects a null value even via direct record construction")
    void comparisonLeavesRejectNullViaDirectConstruction() {
        assertThatThrownBy(() -> new KekropCondition.Eq("f", null))
                .isInstanceOf(KekropDatabaseException.class);
        assertThatThrownBy(() -> new KekropCondition.NotEq("f", null))
                .isInstanceOf(KekropDatabaseException.class);
        assertThatThrownBy(() -> new KekropCondition.Lt("f", null))
                .isInstanceOf(KekropDatabaseException.class);
        assertThatThrownBy(() -> new KekropCondition.Lte("f", null))
                .isInstanceOf(KekropDatabaseException.class);
        assertThatThrownBy(() -> new KekropCondition.Gt("f", null))
                .isInstanceOf(KekropDatabaseException.class);
        assertThatThrownBy(() -> new KekropCondition.Gte("f", null))
                .isInstanceOf(KekropDatabaseException.class);
        assertThatThrownBy(() -> new KekropCondition.Like("f", null))
                .isInstanceOf(KekropDatabaseException.class);
        // Built by hand so the null element is an explicit probe, not an inferred nullable type
        // argument.
        java.util.List<Object> withNullElement = new java.util.ArrayList<>();
        withNullElement.add("A");
        withNullElement.add(null);
        assertThatThrownBy(() -> new KekropCondition.In("f", withNullElement))
                .isInstanceOf(KekropDatabaseException.class);
    }

    private enum Colour {
        RED,
        GREEN
    }

    @Test
    @DisplayName(
            "an enum constant is accepted directly and carried unchanged, with no conversion in this tree")
    void enumConstantIsAcceptedDirectlyAndNotConverted() {
        KekropCondition.Field field = KekropCondition.field("colour");

        assertThat(((KekropCondition.Eq) field.eq(Colour.RED)).value()).isSameAs(Colour.RED);
        assertThat(((KekropCondition.NotEq) field.notEq(Colour.RED)).value()).isSameAs(Colour.RED);
        assertThat(((KekropCondition.Lt) field.lt(Colour.GREEN)).value()).isSameAs(Colour.GREEN);
        assertThat(((KekropCondition.Lte) field.lte(Colour.GREEN)).value()).isSameAs(Colour.GREEN);
        assertThat(((KekropCondition.Gt) field.gt(Colour.GREEN)).value()).isSameAs(Colour.GREEN);
        assertThat(((KekropCondition.Gte) field.gte(Colour.GREEN)).value()).isSameAs(Colour.GREEN);
        assertThat(((KekropCondition.In) field.in(Colour.RED, Colour.GREEN)).values())
                .containsExactly(Colour.RED, Colour.GREEN);
    }

    @Test
    @DisplayName("all() and none() are stateless, interchangeable and compose with and, or and not")
    void allAndNoneAreStatelessAndComposable() {
        assertThat(KekropCondition.All.class.getRecordComponents()).isEmpty();
        assertThat(KekropCondition.None.class.getRecordComponents()).isEmpty();
        assertThat(KekropCondition.all()).isEqualTo(KekropCondition.all());
        assertThat(KekropCondition.none()).isEqualTo(KekropCondition.none());

        KekropCondition and = KekropCondition.and(KekropCondition.all(), KekropCondition.none());
        KekropCondition or =
                KekropCondition.or(KekropCondition.all(), KekropCondition.field("a").eq(1));
        KekropCondition not = KekropCondition.not(KekropCondition.none());

        assertThat(((KekropCondition.And) and).operands())
                .containsExactly(KekropCondition.all(), KekropCondition.none());
        assertThat(((KekropCondition.Or) or).operands())
                .hasSize(2)
                .first()
                .isEqualTo(KekropCondition.all());
        assertThat(((KekropCondition.Not) not).operand()).isEqualTo(KekropCondition.none());
    }
}
