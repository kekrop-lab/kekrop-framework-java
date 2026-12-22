package org.kekrop.database.core.dialect;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Adversarial coverage: {@link DmlStatement} is covered here by dedicated tests — its
 * null-safety and defensive-copy contract was only exercised incidentally through {@code CrudExecutor}'s
 * own fakes, never pinned directly.
 */
@DisplayName("DmlStatement contract")
class DmlStatementTest {

    @Test
    @DisplayName("rejects a null sql")
    @SuppressWarnings("DataFlowIssue") // intentional null to a @NotNull param, asserting fail-fast
    // (INFRA-SUPPRESS-9)
    void rejectsNullSql() {
        assertThatThrownBy(() -> new DmlStatement(null, List.of()))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("rejects a null bindSlots list")
    @SuppressWarnings("DataFlowIssue") // intentional null to a @NotNull param, asserting fail-fast
    // (INFRA-SUPPRESS-9)
    void rejectsNullBindSlots() {
        assertThatThrownBy(() -> new DmlStatement("SELECT 1", null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("rejects a null element within the bindSlots list")
    void rejectsNullElementInBindSlots() {
        List<BindSlot> slotsWithNull = new ArrayList<>();
        slotsWithNull.add(new BindSlot.Id());
        slotsWithNull.add(null);

        assertThatThrownBy(() -> new DmlStatement("SELECT 1", slotsWithNull))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName(
            "bindSlots() is an unmodifiable defensive copy: mutating the constructor argument "
                    + "afterward does not affect the stored value, and the returned list rejects mutation")
    void bindSlotsIsAnUnmodifiableDefensiveCopy() {
        List<BindSlot> mutableSource = new ArrayList<>();
        mutableSource.add(new BindSlot.Id());
        DmlStatement statement = new DmlStatement("SELECT 1", mutableSource);

        mutableSource.add(new BindSlot.Attribute("name"));

        assertThat(statement.bindSlots()).containsExactly(new BindSlot.Id());
        assertThatThrownBy(() -> statement.bindSlots().add(new BindSlot.Attribute("name")))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
