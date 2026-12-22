package org.kekrop.database.core.crud;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.paging.KekropPagingException;

// Pins DATABASE-CORE-QUERY-5.
/**
 * Basic contract coverage for {@link PageSpec}: the
 * compact constructor's fail-fast bounds (`page >= 0`, `size >= 1`) had zero dedicated tests before
 * this round — the direct, package-private oracle for a value carrier this simple (precedent:
 * {@code BindSlotTest}/{@code DmlStatementTest}/{@code SortKeyTest} for the sibling value carriers).
 */
@DisplayName("PageSpec contract")
class PageSpecTest {

    @Test
    @DisplayName("exposes the page and size it was built with, and computes offset = page * size")
    void exposesPageAndSizeAndComputesOffset() {
        PageSpec page = new PageSpec(2, 10);

        assertThat(page.page()).isEqualTo(2);
        assertThat(page.size()).isEqualTo(10);
        assertThat(page.offset()).isEqualTo(20L);
    }

    @Test
    @DisplayName("accepts the boundary values page = 0 and size = 1")
    void acceptsBoundaryValues() {
        PageSpec page = new PageSpec(0, 1);

        assertThat(page.page()).isZero();
        assertThat(page.size()).isEqualTo(1);
    }

    @Test
    @DisplayName("rejects a negative page number")
    void rejectsNegativePage() {
        assertThatThrownBy(() -> new PageSpec(-1, 5))
                .isInstanceOf(KekropPagingException.class)
                .hasMessageContaining("-1");
    }

    @Test
    @DisplayName("rejects a page size below 1")
    void rejectsSizeBelowOne() {
        assertThatThrownBy(() -> new PageSpec(0, 0))
                .isInstanceOf(KekropPagingException.class)
                .hasMessageContaining("size")
                .hasMessageContaining("0");
    }

    @Test
    @DisplayName(
            "offset is computed in long arithmetic, so a large page and size cannot overflow int and "
                    + "the offset is never negative")
    void offsetUsesLongArithmeticAndIsNeverNegative() {
        PageSpec page = new PageSpec(Integer.MAX_VALUE, Integer.MAX_VALUE);

        assertThat(page.offset()).isEqualTo((long) Integer.MAX_VALUE * (long) Integer.MAX_VALUE);
        assertThat(page.offset()).isPositive();
        assertThat(new PageSpec(0, 1).offset()).isZero();
    }
}
