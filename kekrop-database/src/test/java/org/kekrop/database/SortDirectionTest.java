package org.kekrop.database;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Pins DATABASE-QUERY-18: {@link SortDirection} is a top-level enum of exactly ASC and DESC. */
@DisplayName("SortDirection")
class SortDirectionTest {

    @Test
    @DisplayName("is a top-level enum with exactly the constants ASC and DESC, in that order")
    void isATopLevelEnumOfExactlyAscAndDesc() {
        assertThat(SortDirection.class.isEnum()).isTrue();
        assertThat(SortDirection.class.getEnclosingClass()).isNull();
        assertThat(SortDirection.values()).containsExactly(SortDirection.ASC, SortDirection.DESC);
    }
}
