package org.kekrop.database.core.dialect;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

// Pins DATABASE-CORE-DIALECT-14.
/**
 * Adversarial coverage: {@link BindSlot} is covered here by dedicated tests.
 */
@DisplayName("BindSlot contract")
class BindSlotTest {

    @Test
    @DisplayName("Attribute rejects a null name")
    @SuppressWarnings("DataFlowIssue") // intentional null to a @NotNull param, asserting fail-fast
    // (INFRA-SUPPRESS-9)
    void attributeRejectsNullName() {
        assertThatThrownBy(() -> new BindSlot.Attribute(null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName(
            "Attribute equality is by name, per standard record semantics — two slots addressing the "
                    + "same attribute are interchangeable, e.g. for asserting a repeated-slot bind list")
    void attributeEqualityIsByName() {
        assertThat(new BindSlot.Attribute("name")).isEqualTo(new BindSlot.Attribute("name"));
        assertThat(new BindSlot.Attribute("name")).isNotEqualTo(new BindSlot.Attribute("active"));
    }

    @Test
    @DisplayName("Id has no state: every instance is equal to every other instance")
    void idInstancesAreAllEqual() {
        assertThat(new BindSlot.Id()).isEqualTo(new BindSlot.Id());
    }

    @Test
    @DisplayName(
            "Id.COLUMN_NAME is the fixed physical column name every Dialect must emit the surrogate "
                    + "id under")
    void idColumnNameIsFixed() {
        assertThat(BindSlot.Id.COLUMN_NAME).isEqualTo("id");
    }

    // --- paging slots — happy path ----------------------------------------------

    @Test
    @DisplayName("Limit has no state: every instance is equal to every other instance")
    void limitInstancesAreAllEqual() {
        assertThat(new BindSlot.Limit()).isEqualTo(new BindSlot.Limit());
    }

    @Test
    @DisplayName("Offset has no state: every instance is equal to every other instance")
    void offsetInstancesAreAllEqual() {
        assertThat(new BindSlot.Offset()).isEqualTo(new BindSlot.Offset());
    }

    @Test
    @DisplayName("Limit and Offset are distinct slot kinds, never equal to each other")
    void limitAndOffsetAreDistinct() {
        assertThat(new BindSlot.Limit()).isNotEqualTo(new BindSlot.Offset());
    }

    // --- DATABASE-CORE-DIALECT-13: the sealed family of six slot kinds
    // ---------------------------------

    @Test
    @DisplayName(
            "BindSlot is sealed and has exactly the six slot kinds Attribute, Id, Limit, Offset, "
                    + "WhereValue and WhereArray")
    void isSealedWithExactlyTheSixSlotKinds() {
        assertThat(BindSlot.class.isSealed()).isTrue();
        assertThat(BindSlot.class.getPermittedSubclasses())
                .extracting(Class::getSimpleName)
                .containsExactlyInAnyOrder(
                        "Attribute", "Id", "Limit", "Offset", "WhereValue", "WhereArray");
    }

    @Test
    @DisplayName("WhereValue is equal by its index")
    void whereValueEqualityIsByIndex() {
        assertThat(new BindSlot.WhereValue(2)).isEqualTo(new BindSlot.WhereValue(2));
        assertThat(new BindSlot.WhereValue(2)).isNotEqualTo(new BindSlot.WhereValue(3));
    }

    @Test
    @DisplayName("WhereArray rejects null components and holds an unmodifiable copy of the indexes")
    @SuppressWarnings("DataFlowIssue") // intentional null to a @NotNull param, asserting fail-fast
    // (INFRA-SUPPRESS-9)
    void whereArrayRejectsNullComponentsAndHoldsAnUnmodifiableCopy() {
        java.util.List<Integer> indexes = new java.util.ArrayList<>(java.util.List.of(0, 1));

        assertThatThrownBy(() ->
                        new BindSlot.WhereArray(null, org.kekrop.database.ColumnType.LONG, "int8"))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new BindSlot.WhereArray(indexes, null, "int8"))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() ->
                        new BindSlot.WhereArray(indexes, org.kekrop.database.ColumnType.LONG, null))
                .isInstanceOf(NullPointerException.class);

        BindSlot.WhereArray slot =
                new BindSlot.WhereArray(indexes, org.kekrop.database.ColumnType.LONG, "int8");
        indexes.add(2);

        assertThat(slot.valueIndexes()).containsExactly(0, 1);
        assertThatThrownBy(() -> slot.valueIndexes().add(9))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
