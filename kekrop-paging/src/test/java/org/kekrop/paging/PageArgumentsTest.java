package org.kekrop.paging;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Contract oracle for {@link PageArguments}: the one shared page/size rule, its messages and its
 * exception type.
 */
@DisplayName("PageArguments contract")
class PageArgumentsTest {

    @Test
    @DisplayName("accepts the boundary values page = 0 and size = 1")
    // Pins PAGING-ARGUMENTS-1 (boundary pair).
    void acceptsBoundaryValues() {
        assertThatCode(() -> PageArguments.require(0, 1)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("accepts an ordinary page and size")
    // Pins PAGING-ARGUMENTS-1 (ordinary pair).
    void acceptsOrdinaryValues() {
        assertThatCode(() -> PageArguments.require(3, 25)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("rejects a negative page number with KekropPagingException naming it")
    // Pins PAGING-ARGUMENTS-2.
    void rejectsNegativePage() {
        assertThatThrownBy(() -> PageArguments.require(-1, 5))
                .isInstanceOf(KekropPagingException.class)
                .hasMessage("page(...) rejects a negative page number: -1.");
    }

    @Test
    @DisplayName("reports the page number first when both arguments are invalid")
    // Pins PAGING-ARGUMENTS-4 (check order).
    void pageNumberIsCheckedFirst() {
        assertThatThrownBy(() -> PageArguments.require(-1, 0))
                .isInstanceOf(KekropPagingException.class)
                .hasMessage("page(...) rejects a negative page number: -1.");
    }

    @Test
    @DisplayName("sets no upper bound on page or size")
    // Pins PAGING-ARGUMENTS-4 (no upper bound).
    void acceptsMaximumValues() {
        assertThatCode(() -> PageArguments.require(Integer.MAX_VALUE, Integer.MAX_VALUE))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("rejects a page size below 1 with KekropPagingException naming it")
    // Pins PAGING-ARGUMENTS-3.
    void rejectsSizeBelowOne() {
        assertThatThrownBy(() -> PageArguments.require(0, 0))
                .isInstanceOf(KekropPagingException.class)
                .hasMessage("page(...) rejects a page size below 1: 0.");
    }
}
