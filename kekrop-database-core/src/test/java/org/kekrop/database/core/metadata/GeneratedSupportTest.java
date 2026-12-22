package org.kekrop.database.core.metadata;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.database.KekropDatabaseException;

/** Pins DATABASE-CORE-VALUES-9: {@link GeneratedSupport} behaves as the JDK calls it stands for. */
@DisplayName("GeneratedSupport")
class GeneratedSupportTest {

    @Test
    @DisplayName("stringEquals is String.equals")
    void stringEqualsIsStringEquals() {
        assertThat(GeneratedSupport.stringEquals("a", "xa".substring(1))).isTrue();
        assertThat(GeneratedSupport.stringEquals("a", "b")).isFalse();
    }

    @Test
    @DisplayName(
            "listOf is a fixed-size Arrays.asList view that accepts a more specific array type")
    void listOfIsAFixedSizeArraysAsListView() {
        String[] elements = {"x", "y"};

        List<Object> list = GeneratedSupport.listOf(elements);

        assertThat(list).containsExactly("x", "y");
        assertThatThrownBy(() -> list.add("z")).isInstanceOf(UnsupportedOperationException.class);
        list.set(0, "w");
        assertThat(elements[0]).isEqualTo("w");
    }

    @Test
    @DisplayName("mapOf builds an insertion-ordered map from two parallel arrays")
    void mapOfBuildsAnInsertionOrderedMap() {
        Map<String, String> map =
                GeneratedSupport.mapOf(new String[] {"b", "a", "c"}, new String[] {"1", "2", "3"});

        assertThat(map)
                .containsExactly(Map.entry("b", "1"), Map.entry("a", "2"), Map.entry("c", "3"));
        assertThat(GeneratedSupport.mapOf(new String[0], new String[0])).isEmpty();
    }

    @Test
    @DisplayName("mapOf throws KekropDatabaseException when the array lengths differ")
    void mapOfRejectsMismatchedLengths() {
        assertThatThrownBy(
                        () -> GeneratedSupport.mapOf(new String[] {"a", "b"}, new String[] {"1"}))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("length mismatch");
    }
}
