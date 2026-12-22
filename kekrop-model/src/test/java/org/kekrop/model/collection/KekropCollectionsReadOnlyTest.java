package org.kekrop.model.collection;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.model.collection.list.KekropGenericList;
import org.kekrop.model.collection.list.KekropList;
import org.kekrop.model.collection.map.KekropGenericMap;
import org.kekrop.model.collection.map.KekropMap;

class KekropCollectionsReadOnlyTest {

    @Test
    @DisplayName("Read-only list should reject every mutation with an immutability error")
    void shouldRejectMutationsOnReadOnlyList() {
        KekropList<String> list = (KekropList<String>) KekropGenericList.<String>empty();

        assertThatThrownBy(() -> list.add("test"))
                .isInstanceOf(UnsupportedOperationException.class)
                .hasMessage("This list is immutable");

        assertThatThrownBy(() -> list.addFirst("test"))
                .isInstanceOf(UnsupportedOperationException.class)
                .hasMessage("This list is immutable");

        assertThatThrownBy(list::clear)
                .isInstanceOf(UnsupportedOperationException.class)
                .hasMessage("This list is immutable");
    }

    @Test
    @DisplayName("Mutable list should accept additions and clearing")
    void shouldAllowMutationsOnMutableList() {
        KekropList<String> list = KekropGenericList.of();

        list.add("test");

        assertThat(list).containsExactly("test");

        list.clear();

        assertThat(list).isEmpty();
    }

    @Test
    @DisplayName("Read-only map should reject every mutation with an immutability error")
    void shouldRejectMutationsOnReadOnlyMap() {
        KekropMap<String, String> map =
                (KekropMap<String, String>) KekropGenericMap.<String, String>empty();

        assertThatThrownBy(() -> map.put("key", "value"))
                .isInstanceOf(UnsupportedOperationException.class)
                .hasMessage("This map is immutable");

        assertThatThrownBy(map::clear)
                .isInstanceOf(UnsupportedOperationException.class)
                .hasMessage("This map is immutable");
    }

    @Test
    @DisplayName("Mutable map should accept puts and clearing")
    void shouldAllowMutationsOnMutableMap() {
        KekropMap<String, String> map = KekropGenericMap.of();

        map.put("key", "value");

        assertThat(map.get("key")).isEqualTo("value");

        map.clear();

        assertThat(map.isEmpty()).isTrue();
    }
}
