package org.kekrop.database.core.metadata;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.RecordComponent;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.database.GinOperatorClass;
import org.kekrop.database.IndexMethod;
import org.kekrop.database.KekropDatabaseException;

// Pins DATABASE-CORE-METADATA-11.
/**
 * Bucket-A contract oracle for {@link IndexMeta}, pinning the contract: the exact
 * component set, the {@code columns} defensive-copy/unmodifiable/non-empty invariants, and value
 * equality.
 */
@DisplayName("IndexMeta contract")
class IndexMetaTest {

    // Pins DATABASE-CORE-METADATA-14.
    @Test
    @DisplayName(
            "declares exactly the components columns/unique/where/method/operatorClass/nullsNotDistinct")
    void declaresExactlyTheContractComponents() {
        assertThat(IndexMeta.class.getRecordComponents())
                .extracting(RecordComponent::getName)
                .containsExactly(
                        "columns",
                        "unique",
                        "where",
                        "method",
                        "operatorClass",
                        "nullsNotDistinct");
    }

    // Pins DATABASE-CORE-METADATA-13, DATABASE-CORE-METADATA-14.
    @Test
    @DisplayName(
            "an index built through the three-argument constructor has nullsNotDistinct false, equal to "
                    + "the six-argument form that states false")
    void threeArgumentIndexHasTheFlagFalse() {
        IndexMeta meta = new IndexMeta(List.of("login"), true, "");

        assertThat(meta.nullsNotDistinct()).isFalse();
        assertThat(meta)
                .isEqualTo(
                        new IndexMeta(
                                List.of("login"),
                                true,
                                "",
                                IndexMethod.BTREE,
                                GinOperatorClass.JSONB_OPS,
                                false));
    }

    // Pins DATABASE-CORE-METADATA-13, DATABASE-CORE-METADATA-12.
    @Test
    @DisplayName(
            "nullsNotDistinct takes part in equality: a flagged index differs from the plain one over the "
                    + "same columns")
    void nullsNotDistinctTakesPartInEquality() {
        IndexMeta plain = new IndexMeta(List.of("login"), true, "");
        IndexMeta flagged =
                new IndexMeta(
                        List.of("login"),
                        true,
                        "",
                        IndexMethod.BTREE,
                        GinOperatorClass.JSONB_OPS,
                        true);

        assertThat(flagged.nullsNotDistinct()).isTrue();
        assertThat(flagged).isNotEqualTo(plain);
        assertThat(flagged)
                .isEqualTo(
                        new IndexMeta(
                                List.of("login"),
                                true,
                                "",
                                IndexMethod.BTREE,
                                GinOperatorClass.JSONB_OPS,
                                true));
    }

    // Pins DATABASE-CORE-METADATA-13.
    @Test
    @DisplayName(
            "an index built without stating a method and operator class is BTREE with JSONB_OPS")
    void indexBuiltWithoutMethodAndOperatorClassIsBtreeWithJsonbOps() {
        IndexMeta meta = new IndexMeta(List.of("login"), false, "");

        assertThat(meta.method()).isEqualTo(IndexMethod.BTREE);
        assertThat(meta.operatorClass()).isEqualTo(GinOperatorClass.JSONB_OPS);
        assertThat(meta)
                .isEqualTo(
                        new IndexMeta(
                                List.of("login"),
                                false,
                                "",
                                IndexMethod.BTREE,
                                GinOperatorClass.JSONB_OPS));
    }

    // Pins DATABASE-CORE-METADATA-13.
    @Test
    @DisplayName("a GIN index exposes its method and operator class as given")
    void ginIndexExposesMethodAndOperatorClass() {
        IndexMeta meta =
                new IndexMeta(
                        List.of("doc"),
                        false,
                        "doc IS NOT NULL",
                        IndexMethod.GIN,
                        GinOperatorClass.JSONB_PATH_OPS);

        assertThat(meta.method()).isEqualTo(IndexMethod.GIN);
        assertThat(meta.operatorClass()).isEqualTo(GinOperatorClass.JSONB_PATH_OPS);
    }

    // Pins DATABASE-CORE-METADATA-13.
    @Test
    @DisplayName("method and operator class take part in equality: a change of either breaks it")
    void methodAndOperatorClassTakePartInEquality() {
        IndexMeta btree = new IndexMeta(List.of("doc"), false, "");
        IndexMeta gin =
                new IndexMeta(
                        List.of("doc"), false, "", IndexMethod.GIN, GinOperatorClass.JSONB_OPS);
        IndexMeta ginPathOps =
                new IndexMeta(
                        List.of("doc"),
                        false,
                        "",
                        IndexMethod.GIN,
                        GinOperatorClass.JSONB_PATH_OPS);

        assertThat(btree).isNotEqualTo(gin);
        assertThat(gin).isNotEqualTo(ginPathOps);
        assertThat(gin)
                .isEqualTo(
                        new IndexMeta(
                                List.of("doc"),
                                false,
                                "",
                                IndexMethod.GIN,
                                GinOperatorClass.JSONB_OPS));
    }

    // Pins DATABASE-CORE-METADATA-13.
    @Test
    @DisplayName("rejects a null method or a null operator class")
    @SuppressWarnings("DataFlowIssue") // intentional null to a @NotNull param, asserting fail-fast
    // (INFRA-SUPPRESS-9)
    void rejectsNullMethodAndOperatorClass() {
        assertThatThrownBy(() ->
                        new IndexMeta(List.of("doc"), false, "", null, GinOperatorClass.JSONB_OPS))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new IndexMeta(List.of("doc"), false, "", IndexMethod.GIN, null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("a fully-populated instance exposes every component as given")
    void fullyPopulatedInstanceExposesEveryComponent() {
        IndexMeta meta = new IndexMeta(List.of("login", "tenant_id"), true, "");

        assertThat(meta.columns()).containsExactly("login", "tenant_id");
        assertThat(meta.unique()).isTrue();
        assertThat(meta.where()).isEmpty();
    }

    @Test
    @DisplayName(
            "defensively copies columns: mutating the source list after construction does not "
                    + "affect the stored value")
    void defensivelyCopiesColumns() {
        List<String> source = new ArrayList<>(List.of("login"));

        IndexMeta meta = new IndexMeta(source, false, "");
        source.add("tenant_id");

        assertThat(meta.columns()).containsExactly("login");
    }

    @Test
    @DisplayName("columns() is unmodifiable")
    void columnsIsUnmodifiable() {
        IndexMeta meta = new IndexMeta(List.of("login"), false, "");

        assertThatThrownBy(() -> meta.columns().add("tenant_id"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("rejects a null columns list")
    @SuppressWarnings("DataFlowIssue") // intentional null to a @NotNull param, asserting fail-fast
    // (INFRA-SUPPRESS-9)
    void rejectsNullColumns() {
        assertThatThrownBy(() -> new IndexMeta(null, false, ""))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("rejects a columns list containing a null element")
    void rejectsNullElementInColumns() {
        List<String> withNull = new ArrayList<>();
        withNull.add("login");
        withNull.add(null);

        assertThatThrownBy(() -> new IndexMeta(withNull, false, ""))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("rejects an empty columns list")
    void rejectsEmptyColumns() {
        assertThatThrownBy(() -> new IndexMeta(List.of(), false, ""))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("must not be empty");
    }

    @Test
    @DisplayName("rejects a null where")
    @SuppressWarnings("DataFlowIssue") // intentional null to a @NotNull param, asserting fail-fast
    // (INFRA-SUPPRESS-9)
    void rejectsNullWhere() {
        assertThatThrownBy(() -> new IndexMeta(List.of("login"), false, null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("two instances with equal components are equal and share a hash code")
    void valueEquality() {
        IndexMeta first = new IndexMeta(List.of("login"), true, "");
        IndexMeta second = new IndexMeta(List.of("login"), true, "");

        assertThat(first).isEqualTo(second);
        assertThat(first.hashCode()).isEqualTo(second.hashCode());
    }

    @Test
    @DisplayName("two instances differing in one component are not equal")
    void differingComponentBreaksEquality() {
        IndexMeta first = new IndexMeta(List.of("login"), true, "");
        IndexMeta second = new IndexMeta(List.of("login"), false, "");

        assertThat(first).isNotEqualTo(second);
    }

    @Test
    @DisplayName(
            "does not reject a duplicate column name within columns() — dedup/semantic validation "
                    + "is the handler's job, this record enforces structural sanity (non-null, non-empty) only")
    void doesNotRejectDuplicateColumnNames() {
        IndexMeta meta = new IndexMeta(List.of("login", "login"), false, "");

        assertThat(meta.columns()).containsExactly("login", "login");
    }

    @Test
    @DisplayName(
            "columns() is order-sensitive: the same column names in a different order are not equal, "
                    + "matching the documented 'in column order' contract")
    void columnOrderIsSignificantForEquality() {
        IndexMeta ascending = new IndexMeta(List.of("login", "tenant_id"), true, "");
        IndexMeta descending = new IndexMeta(List.of("tenant_id", "login"), true, "");

        assertThat(ascending).isNotEqualTo(descending);
    }
}
