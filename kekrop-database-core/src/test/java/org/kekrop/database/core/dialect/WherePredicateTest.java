package org.kekrop.database.core.dialect;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropDatabaseException;

/**
 * Adversarial coverage for {@link WherePredicate} ({@code
 * DATABASE-CORE-DIALECT-18} verify pass): the resolved predicate tree is documented as
 * "mirroring {@code KekropCondition}'s shape one level down". {@code KekropCondition.And}/{@code Or}/
 * {@code In}'s own compact constructors close the exact same gap this class probes — a nested record's
 * canonical constructor is implicitly {@code public} (JLS §9.5), so direct construction bypassing the
 * static factories/{@code WhereResolver} can otherwise build a structurally invalid node (an empty or
 * singleton {@code And}/{@code Or}, an empty {@code In}) that would render into syntactically invalid
 * SQL (e.g. an empty {@code} operand list, or {@code column IN}) if it ever reached a {@link
 * Dialect}'s {@code switch}-based renderer — the same failure mode {@code KekropCondition} fixed for the api-side
 * type. {@link WherePredicate}'s own compact constructors
 * currently do NOT enforce this — see the failing tests below.
 */
@DisplayName("WherePredicate arity (mirrors the KekropCondition guard)")
class WherePredicateTest {

    @Test
    @DisplayName(
            "new WherePredicate.And(List.of()) should fail fast, mirroring "
                    + "KekropCondition.And's own arity guard — an empty And cannot render as valid SQL")
    void andShouldRejectEmptyOperandList() {
        assertThatThrownBy(() -> new WherePredicate.And(List.of()))
                .isInstanceOf(KekropDatabaseException.class);
    }

    @Test
    @DisplayName(
            "new WherePredicate.And(List.of(single)) should fail fast, mirroring "
                    + "KekropCondition.And's own arity guard — a singleton And is meaningless as a composite")
    void andShouldRejectSingletonOperandList() {
        WherePredicate single = new WherePredicate.IsNull("name");

        assertThatThrownBy(() -> new WherePredicate.And(List.of(single)))
                .isInstanceOf(KekropDatabaseException.class);
    }

    @Test
    @DisplayName(
            "new WherePredicate.Or(List.of()) should fail fast, mirroring "
                    + "KekropCondition.Or's own arity guard — an empty Or cannot render as valid SQL")
    void orShouldRejectEmptyOperandList() {
        assertThatThrownBy(() -> new WherePredicate.Or(List.of()))
                .isInstanceOf(KekropDatabaseException.class);
    }

    @Test
    @DisplayName(
            "new WherePredicate.Or(List.of(single)) should fail fast, mirroring "
                    + "KekropCondition.Or's own arity guard — a singleton Or is meaningless as a composite")
    void orShouldRejectSingletonOperandList() {
        WherePredicate single = new WherePredicate.IsNull("name");

        assertThatThrownBy(() -> new WherePredicate.Or(List.of(single)))
                .isInstanceOf(KekropDatabaseException.class);
    }

    @Test
    @DisplayName(
            "new WherePredicate.In(column, type, List.of()) is legal — an empty valueIndexes "
                    + "list matches no row, rendered by the dialect as FALSE, never invalid SQL")
    void inAcceptsEmptyValueIndexList() {
        WherePredicate.In in = new WherePredicate.In("name", ColumnType.STRING, List.of());

        assertThat(in.valueIndexes()).isEmpty();
    }

    // --- DATABASE-CORE-DIALECT-19: the operator set and the stateless All/None
    // -------------------------

    @Test
    @DisplayName(
            "Operator has exactly the eight constants EQ, NOT_EQ, LT, LTE, GT, GTE, LIKE and ILIKE")
    void operatorHasExactlyTheEightComparisonConstants() {
        assertThat(WherePredicate.Operator.values())
                .containsExactly(
                        WherePredicate.Operator.EQ,
                        WherePredicate.Operator.NOT_EQ,
                        WherePredicate.Operator.LT,
                        WherePredicate.Operator.LTE,
                        WherePredicate.Operator.GT,
                        WherePredicate.Operator.GTE,
                        WherePredicate.Operator.LIKE,
                        WherePredicate.Operator.ILIKE);
    }

    @Test
    @DisplayName("All and None carry no state, so every instance is interchangeable")
    void allAndNoneCarryNoState() {
        assertThat(WherePredicate.All.class.getRecordComponents()).isEmpty();
        assertThat(WherePredicate.None.class.getRecordComponents()).isEmpty();
        assertThat(new WherePredicate.All()).isEqualTo(new WherePredicate.All());
        assertThat(new WherePredicate.None()).isEqualTo(new WherePredicate.None());
        assertThat(new WherePredicate.All()).isNotEqualTo(new WherePredicate.None());
    }
}
