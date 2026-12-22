package org.kekrop.model.collection.map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.model.collection.list.KekropGenericList;
import org.kekrop.model.collection.list.ReadOnlyKekropList;

/**
 * Pins the {@link KekropMap} copy-constructor contract. Lives in the map package because the
 * constructors are protected and the test needs a subclass that overrides {@code put}.
 */
@DisplayName("KekropMap copy constructor Tests")
class KekropMapCopyConstructorTest {

    /** A map whose overridable {@code put} records every call. */
    private static final class RecordingMap extends KekropMap<String, String> {
        int putCalls;

        RecordingMap() {
            super();
        }

        RecordingMap(ReadOnlyKekropMap<String, String> input) {
            super(input);
        }

        RecordingMap(Map<String, String> input) {
            super(input);
        }

        @Override
        public void put(@NotNull String key, @NotNull String value) {
            putCalls++;
            super.put(key, value);
        }
    }

    /** A source whose single key maps to null, which no real KekropMap can hold. */
    private static final class NullValueSource implements ReadOnlyKekropMap<String, String> {
        @Override
        public @Nullable String get(@NotNull String key) {
            return null;
        }

        @Override
        public boolean containsKey(@NotNull String key) {
            return true;
        }

        @Override
        public int size() {
            return 1;
        }

        @Override
        public boolean isEmpty() {
            return false;
        }

        @Override
        public @NotNull ReadOnlyKekropList<String> values() {
            return KekropGenericList.of();
        }

        @Override
        public @NotNull ReadOnlyKekropList<String> keySet() {
            return KekropGenericList.copyOf(List.of("k"));
        }

        @Override
        public boolean isReadOnly() {
            return false;
        }
    }

    @Test
    @DisplayName(
            "MODEL-CONSTRUCTORS-5: the ReadOnlyKekropMap copy constructor copies without calling an overridden put")
    void copyConstructorDoesNotDispatchToPutOverride() {
        RecordingMap source = new RecordingMap();
        source.put("a", "1");
        source.put("b", "2");

        RecordingMap copy = new RecordingMap(source);

        assertThat(copy.putCalls).isZero();
        assertThat(copy.size()).isEqualTo(2);
        assertThat(copy.get("a")).isEqualTo("1");
        assertThat(copy.get("b")).isEqualTo("2");
    }

    @Test
    @DisplayName("MODEL-CONSTRUCTORS-6: put rejects a null key and a null value")
    void putRejectsNullKeyAndValue() {
        KekropGenericMap<String, String> map = KekropGenericMap.of();

        assertThatThrownBy(() -> map.put(nothing(), "v"))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("key must not be null");
        assertThatThrownBy(() -> map.put("k", nothing()))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("value must not be null");
    }

    @Test
    @DisplayName(
            "MODEL-CONSTRUCTORS-6: the Map copy constructor rejects a null key and a null value")
    void mapCopyConstructorRejectsNulls() {
        Map<String, String> nullKey = new HashMap<>();
        nullKey.put(null, "v");
        Map<String, String> nullValue = new HashMap<>();
        nullValue.put("k", null);

        assertThatThrownBy(() -> new RecordingMap(nullKey))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("key must not be null");
        assertThatThrownBy(() -> new RecordingMap(nullValue))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("value must not be null");
    }

    @Test
    @DisplayName(
            "MODEL-CONSTRUCTORS-6: the ReadOnlyKekropMap copy constructor rejects a null value in the source")
    void readOnlyCopyConstructorRejectsNullValue() {
        assertThatThrownBy(() -> new RecordingMap(new NullValueSource()))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("value must not be null");
    }

    /**
     * A null the data-flow inspection cannot see through: the fail-fast tests pass it on purpose, and a literal
     * {@code null} would be reported as a violated parameter contract.
     */
    private static <T> T nothing() {
        return new java.util.concurrent.atomic.AtomicReference<T>().get();
    }
}
