package org.kekrop.database.core.metadata;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.RecordComponent;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.database.ColumnType;
import org.kekrop.database.SchemaMode;

// Pins DATABASE-CORE-METADATA-2.
/**
 * Bucket-A contract oracle for {@link TableMeta}, pinning the contract: the exact
 * component set, the {@code attributes}/{@code indexes} defensive-copy/unmodifiable invariants, and
 * value equality.
 */
@DisplayName("TableMeta contract")
class TableMetaTest {

    private static final AttributeMeta LOGIN =
            new AttributeMeta("login", ColumnType.STRING, 255, -1, -1, true, null);

    private static final IndexMeta LOGIN_INDEX = new IndexMeta(List.of("login"), true, "");

    @Test
    @DisplayName("declares exactly the components name/schemaMode/attributes/indexes")
    void declaresExactlyTheContractComponents() {
        assertThat(TableMeta.class.getRecordComponents())
                .extracting(RecordComponent::getName)
                .containsExactly("name", "schemaMode", "attributes", "indexes");
    }

    @Test
    @DisplayName("a fully-populated instance exposes every component as given")
    void fullyPopulatedInstanceExposesEveryComponent() {
        TableMeta meta =
                new TableMeta("user", SchemaMode.MANAGED, List.of(LOGIN), List.of(LOGIN_INDEX));

        assertThat(meta.name()).isEqualTo("user");
        assertThat(meta.schemaMode()).isEqualTo(SchemaMode.MANAGED);
        assertThat(meta.attributes()).containsExactly(LOGIN);
        assertThat(meta.indexes()).containsExactly(LOGIN_INDEX);
    }

    @Test
    @DisplayName("a table with no attributes/indexes carries empty (never null) lists")
    void emptyAttributesAndIndexesAreLegal() {
        TableMeta meta = new TableMeta("user", SchemaMode.MANUAL, List.of(), List.of());

        assertThat(meta.attributes()).isEmpty();
        assertThat(meta.indexes()).isEmpty();
    }

    @Test
    @DisplayName(
            "defensively copies attributes and indexes: mutating the source lists after "
                    + "construction does not affect the stored values")
    void defensivelyCopiesAttributesAndIndexes() {
        List<AttributeMeta> attributeSource = new ArrayList<>(List.of(LOGIN));
        List<IndexMeta> indexSource = new ArrayList<>(List.of(LOGIN_INDEX));

        TableMeta meta = new TableMeta("user", SchemaMode.MANAGED, attributeSource, indexSource);
        attributeSource.clear();
        indexSource.clear();

        assertThat(meta.attributes()).containsExactly(LOGIN);
        assertThat(meta.indexes()).containsExactly(LOGIN_INDEX);
    }

    @Test
    @DisplayName("attributes()/indexes() are unmodifiable")
    void attributesAndIndexesAreUnmodifiable() {
        TableMeta meta =
                new TableMeta("user", SchemaMode.MANAGED, List.of(LOGIN), List.of(LOGIN_INDEX));

        assertThatThrownBy(() -> meta.attributes().add(LOGIN))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> meta.indexes().add(LOGIN_INDEX))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("rejects a null name")
    @SuppressWarnings("DataFlowIssue") // intentional null to a @NotNull param, asserting fail-fast
    // (INFRA-SUPPRESS-9)
    void rejectsNullName() {
        assertThatThrownBy(() -> new TableMeta(null, SchemaMode.MANAGED, List.of(), List.of()))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("rejects a null schemaMode")
    @SuppressWarnings("DataFlowIssue") // intentional null to a @NotNull param, asserting fail-fast
    // (INFRA-SUPPRESS-9)
    void rejectsNullSchemaMode() {
        assertThatThrownBy(() -> new TableMeta("user", null, List.of(), List.of()))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("rejects a null attributes list")
    @SuppressWarnings("DataFlowIssue") // intentional null to a @NotNull param, asserting fail-fast
    // (INFRA-SUPPRESS-9)
    void rejectsNullAttributes() {
        assertThatThrownBy(() -> new TableMeta("user", SchemaMode.MANAGED, null, List.of()))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("rejects a null indexes list")
    @SuppressWarnings("DataFlowIssue") // intentional null to a @NotNull param, asserting fail-fast
    // (INFRA-SUPPRESS-9)
    void rejectsNullIndexes() {
        assertThatThrownBy(() -> new TableMeta("user", SchemaMode.MANAGED, List.of(), null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("two instances with equal components are equal and share a hash code")
    void valueEquality() {
        TableMeta first =
                new TableMeta("user", SchemaMode.MANAGED, List.of(LOGIN), List.of(LOGIN_INDEX));
        TableMeta second =
                new TableMeta("user", SchemaMode.MANAGED, List.of(LOGIN), List.of(LOGIN_INDEX));

        assertThat(first).isEqualTo(second);
        assertThat(first.hashCode()).isEqualTo(second.hashCode());
    }

    @Test
    @DisplayName("two instances differing in one component are not equal")
    void differingComponentBreaksEquality() {
        TableMeta first =
                new TableMeta("user", SchemaMode.MANAGED, List.of(LOGIN), List.of(LOGIN_INDEX));
        TableMeta second =
                new TableMeta("user", SchemaMode.MANUAL, List.of(LOGIN), List.of(LOGIN_INDEX));

        assertThat(first).isNotEqualTo(second);
    }

    @Test
    @DisplayName(
            "rejects an attributes list containing a null element, even though the list itself "
                    + "is non-null")
    void rejectsNullElementInAttributes() {
        List<AttributeMeta> withNull = new ArrayList<>();
        withNull.add(LOGIN);
        withNull.add(null);

        assertThatThrownBy(() -> new TableMeta("user", SchemaMode.MANAGED, withNull, List.of()))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName(
            "rejects an indexes list containing a null element, even though the list itself "
                    + "is non-null")
    void rejectsNullElementInIndexes() {
        List<IndexMeta> withNull = new ArrayList<>();
        withNull.add(LOGIN_INDEX);
        withNull.add(null);

        assertThatThrownBy(() -> new TableMeta("user", SchemaMode.MANAGED, List.of(), withNull))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName(
            "attributes() is order-sensitive: the same elements in a different order are not equal, "
                    + "matching the documented 'declaration order' contract")
    void attributeOrderIsSignificantForEquality() {
        AttributeMeta email =
                new AttributeMeta("email", ColumnType.STRING, 255, -1, -1, true, null);
        TableMeta loginThenEmail =
                new TableMeta("user", SchemaMode.MANAGED, List.of(LOGIN, email), List.of());
        TableMeta emailThenLogin =
                new TableMeta("user", SchemaMode.MANAGED, List.of(email, LOGIN), List.of());

        assertThat(loginThenEmail).isNotEqualTo(emailThenLogin);
    }

    @Test
    @DisplayName(
            "equality does not depend on the concrete List implementation of the source lists, "
                    + "only on content")
    void equalityIsIndependentOfSourceListImplementation() {
        TableMeta fromImmutableList =
                new TableMeta("user", SchemaMode.MANAGED, List.of(LOGIN), List.of(LOGIN_INDEX));
        TableMeta fromArrayList =
                new TableMeta(
                        "user",
                        SchemaMode.MANAGED,
                        new ArrayList<>(List.of(LOGIN)),
                        new ArrayList<>(List.of(LOGIN_INDEX)));

        assertThat(fromImmutableList).isEqualTo(fromArrayList);
        assertThat(fromImmutableList.hashCode()).isEqualTo(fromArrayList.hashCode());
    }
}
