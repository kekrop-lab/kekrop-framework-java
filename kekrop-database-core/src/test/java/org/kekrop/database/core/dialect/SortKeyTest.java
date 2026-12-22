package org.kekrop.database.core.dialect;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.database.SortDirection;

// Pins DATABASE-CORE-DIALECT-16.
/**
 * Basic contract coverage for {@link SortKey}.
 */
@DisplayName("SortKey contract")
class SortKeyTest {

    @Test
    @DisplayName("exposes the column and direction it was built with")
    void exposesColumnAndDirection() {
        SortKey key = new SortKey("last_name", SortDirection.DESC);

        assertThat(key.column()).isEqualTo("last_name");
        assertThat(key.direction()).isEqualTo(SortDirection.DESC);
    }

    @Test
    @DisplayName("equality is by column and direction, per standard record semantics")
    void equalityIsByColumnAndDirection() {
        assertThat(new SortKey("name", SortDirection.ASC))
                .isEqualTo(new SortKey("name", SortDirection.ASC));
        assertThat(new SortKey("name", SortDirection.ASC))
                .isNotEqualTo(new SortKey("name", SortDirection.DESC));
    }

    @Test
    @DisplayName("rejects a null column")
    @SuppressWarnings("DataFlowIssue") // intentional null to a @NotNull param, asserting fail-fast
    // (INFRA-SUPPRESS-9)
    void rejectsNullColumn() {
        assertThatThrownBy(() -> new SortKey(null, SortDirection.ASC))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("rejects a null direction")
    @SuppressWarnings("DataFlowIssue") // intentional null to a @NotNull param, asserting fail-fast
    // (INFRA-SUPPRESS-9)
    void rejectsNullDirection() {
        assertThatThrownBy(() -> new SortKey("name", null))
                .isInstanceOf(NullPointerException.class);
    }
}
