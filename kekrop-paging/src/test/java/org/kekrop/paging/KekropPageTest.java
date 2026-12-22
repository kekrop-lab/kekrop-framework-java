package org.kekrop.paging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Bucket-A contract oracle for {@link KekropPage} (PAGING-PAGE-1): the
 * immutable items/countTotal carrier every paged source returns.
 */
@DisplayName("KekropPage contract")
class KekropPageTest {

    @Test
    @DisplayName("items() and countTotal() return exactly what was constructed")
    void accessorsReturnConstructedValues() {
        KekropPage<String> page = new KekropPage<>(List.of("a", "b"), 5L);

        assertThat(page.items()).containsExactly("a", "b");
        assertThat(page.countTotal()).isEqualTo(5L);
    }

    @Test
    @DisplayName("an empty page (past the end of the matching rows) carries an empty items() list")
    // Pins PAGING-PAGE-2.
    void emptyPageCarriesEmptyItemsList() {
        KekropPage<String> page = new KekropPage<>(List.of(), 3L);

        assertThat(page.items()).isEmpty();
        assertThat(page.countTotal()).isEqualTo(3L);
    }

    @Test
    @DisplayName("items() is defensively copied — a caller's own mutable list is never aliased")
    // Pins PAGING-PAGE-3.
    void itemsIsDefensivelyCopied() {
        List<String> mutable = new ArrayList<>(List.of("a"));

        KekropPage<String> page = new KekropPage<>(mutable, 1L);
        mutable.add("b");

        assertThat(page.items()).containsExactly("a");
    }

    @Test
    @DisplayName("rejects a null items list")
    @SuppressWarnings("DataFlowIssue")
    void rejectsNullItems() {
        assertThatThrownBy(() -> new KekropPage<String>(null, 0L))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("rejects a negative countTotal")
    // Pins PAGING-PAGE-6.
    void rejectsNegativeCountTotal() {
        assertThatThrownBy(() -> new KekropPage<>(List.of(), -1L))
                .isInstanceOf(KekropPagingException.class)
                .hasMessageContaining("-1");
    }

    @Test
    @DisplayName("map() re-shapes every item and keeps countTotal unchanged")
    // Pins PAGING-PAGE-8 (a new page, items in order, countTotal kept).
    void mapKeepsCountTotal() {
        KekropPage<Integer> page = new KekropPage<>(List.of(1, 2, 3), 42L);

        KekropPage<String> mapped = page.map(i -> "n" + i);

        assertThat((Object) mapped).isNotSameAs(page);
        assertThat(page.items()).containsExactly(1, 2, 3);
        assertThat(mapped.items()).containsExactly("n1", "n2", "n3");
        assertThat(mapped.countTotal()).isEqualTo(42L);
    }

    @Test
    @DisplayName("map() on an empty page returns an empty page, countTotal unchanged")
    // Pins PAGING-PAGE-8 (empty page clause).
    void mapOnEmptyPageStaysEmpty() {
        KekropPage<Integer> page = new KekropPage<>(List.of(), 7L);

        KekropPage<String> mapped = page.map(i -> "n" + i);

        assertThat(mapped.items()).isEmpty();
        assertThat(mapped.countTotal()).isEqualTo(7L);
    }

    @Test
    @DisplayName("rejects a list containing a null element")
    void rejectsNullElement() {
        List<String> withNull = new ArrayList<>();
        withNull.add("a");
        withNull.add(null);

        assertThatThrownBy(() -> new KekropPage<>(withNull, 2L))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("map() fails when the mapper returns null for an item")
    void mapRejectsNullMapperResult() {
        KekropPage<Integer> page = new KekropPage<>(List.of(1, 2), 2L);

        assertThatThrownBy(() -> page.map(i -> i == 2 ? null : "n" + i))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("rejects a null mapper")
    @SuppressWarnings("DataFlowIssue")
    void mapRejectsNullMapper() {
        KekropPage<Integer> page = new KekropPage<>(List.of(1), 1L);

        assertThatThrownBy(() -> page.map(null)).isInstanceOf(NullPointerException.class);
    }
}
