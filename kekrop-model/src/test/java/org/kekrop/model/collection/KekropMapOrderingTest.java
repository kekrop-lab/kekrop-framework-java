package org.kekrop.model.collection;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.field.classfield.KekropClassField;
import org.kekrop.model.ast.field.classfield.KekropClassFieldBuilder;
import org.kekrop.model.ast.field.map.KekropFieldMap;
import org.kekrop.model.ast.type.simple.KekropSimpleType;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;
import org.kekrop.model.collection.map.KekropGenericMap;
import org.kekrop.model.collection.map.KekropMap;

/**
 * Regression tests pinning the deterministic iteration order of {@link KekropMap} and its concrete
 * subclasses (review item 1: the backing store must be a {@link LinkedHashMap}, not a
 * {@link java.util.HashMap}).
 * <p>
 * For a byte-code generation library, member iteration order is observable in the emitted
 * class file, so it must equal declaration (insertion) order across runs and JDKs. The keys below
 * are chosen so that a {@code HashMap} backing store would almost certainly scramble them, making
 * any regression to hash-ordered storage fail these tests.
 */
@DisplayName("KekropMap deterministic ordering Tests")
class KekropMapOrderingTest {

    // Deliberately non-alphabetical, non-hash-ordered insertion sequence of valid identifiers.
    private static final List<String> INSERTION_ORDER =
            List.of(
                    "zebra",
                    "apple",
                    "mango",
                    "delta",
                    "sigma",
                    "omega",
                    "kilo",
                    "bravo",
                    "yankee",
                    "foxtrot",
                    "india",
                    "november");

    private static KekropClassField field(String name) throws KekropStructureException {
        KekropSimpleType intType =
                new KekropSimpleTypeBuilder().withType(KekropSimpleType.SimpleTypeEnum.INT).build();
        return new KekropClassFieldBuilder().withName(name).withType(intType).build();
    }

    @Nested
    @DisplayName("Base KekropMap via KekropGenericMap")
    class GenericMapOrdering {

        @Test
        @DisplayName("Should expose keySet() in insertion order")
        void keySetPreservesInsertionOrder() {
            KekropGenericMap<String, String> map = KekropGenericMap.of();

            for (String key : INSERTION_ORDER) {
                map.put(key, "v-" + key);
            }

            assertThat(map.keySet()).containsExactlyElementsOf(INSERTION_ORDER);
        }

        @Test
        @DisplayName("Should expose values() in insertion order")
        void valuesPreserveInsertionOrder() {
            KekropGenericMap<String, String> map = KekropGenericMap.of();

            for (String key : INSERTION_ORDER) {
                map.put(key, "v-" + key);
            }

            List<String> expectedValues = INSERTION_ORDER.stream().map(k -> "v-" + k).toList();
            assertThat(map.values()).containsExactlyElementsOf(expectedValues);
        }

        @Test
        @DisplayName("Should preserve source order when copying from an ordered Map")
        void copyOfMapPreservesSourceOrder() {
            Map<String, String> source = new LinkedHashMap<>();
            for (String key : INSERTION_ORDER) {
                source.put(key, "v-" + key);
            }

            KekropGenericMap<String, String> copy = KekropGenericMap.copyOf(source);

            assertThat(copy.keySet()).containsExactlyElementsOf(INSERTION_ORDER);
        }

        @Test
        @DisplayName("Should preserve source order when copying from another KekropMap")
        void copyOfReadOnlyMapPreservesSourceOrder() {
            KekropGenericMap<String, String> source = KekropGenericMap.of();
            for (String key : INSERTION_ORDER) {
                source.put(key, "v-" + key);
            }

            KekropGenericMap<String, String> copy = KekropGenericMap.copyOf(source);

            assertThat(copy.keySet()).containsExactlyElementsOf(INSERTION_ORDER);
        }
    }

    @Nested
    @DisplayName("Concrete subclass KekropFieldMap")
    class FieldMapOrdering {

        @Test
        @DisplayName("Should expose keySet() in field-insertion order")
        void keySetPreservesInsertionOrder() throws KekropStructureException {
            KekropFieldMap<KekropClassField> map = KekropFieldMap.of();

            for (String name : INSERTION_ORDER) {
                map.put(name, field(name));
            }

            assertThat(map.keySet()).containsExactlyElementsOf(INSERTION_ORDER);
        }

        @Test
        @DisplayName("Should expose values() in field-insertion order")
        void valuesPreserveInsertionOrder() throws KekropStructureException {
            KekropFieldMap<KekropClassField> map = KekropFieldMap.of();

            for (String name : INSERTION_ORDER) {
                map.put(name, field(name));
            }

            List<String> emittedNames = new java.util.ArrayList<>();
            for (KekropClassField storedField : map.values()) {
                emittedNames.add(storedField.getName());
            }

            assertThat(emittedNames).containsExactlyElementsOf(INSERTION_ORDER);
        }

        @Test
        @DisplayName("Should preserve insertion order through a copyOf snapshot")
        void copyOfPreservesInsertionOrder() throws KekropStructureException {
            KekropFieldMap<KekropClassField> source = KekropFieldMap.of();
            for (String name : INSERTION_ORDER) {
                source.put(name, field(name));
            }

            KekropFieldMap<KekropClassField> copy = KekropFieldMap.copyOf(source);

            assertThat(copy.keySet()).containsExactlyElementsOf(INSERTION_ORDER);
        }
    }
}
