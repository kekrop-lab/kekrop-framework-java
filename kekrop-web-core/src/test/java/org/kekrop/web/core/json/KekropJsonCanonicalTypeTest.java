package org.kekrop.web.core.json;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.web.Variant;
import org.kekrop.web.Variants;

/**
 * {@link KekropJson#readValue(byte[], String)} reads a body into the type a Jackson canonical type string
 * names, keeping every type argument, and fails as a {@link KekropJsonParseException} for the body and as an
 * {@link IllegalArgumentException} naming the string for the type string.
 *
 * <p>Pins {@code WEB-CORE-JSON-18}, {@code WEB-CORE-JSON-19}.
 */
@DisplayName("KekropJson canonical type read")
class KekropJsonCanonicalTypeTest {

    public record Item(String name) {}

    public record Wrapper<T>(T value) {}

    @Variants(by = "kind")
    public sealed interface Shape permits Circle, Square {}

    @Variant("circle")
    public record Circle(int radius) implements Shape {}

    @Variant("square")
    public record Square(int side) implements Shape {}

    private static final String ITEM = Item.class.getName();
    private static final String WRAPPER = Wrapper.class.getName();
    private static final String SHAPE = Shape.class.getName();

    private static byte[] bytes(String json) {
        return json.getBytes(StandardCharsets.UTF_8);
    }

    @Test
    @DisplayName("List<Wrapper<Item>> reads with typed elements at every depth")
    void readsListOfGenericWrapperWithTypedElements() {
        String type = "java.util.List<" + WRAPPER + "<" + ITEM + ">>";

        Object result =
                KekropJson.readValue(
                        bytes("[{\"value\":{\"name\":\"a\"}},{\"value\":{\"name\":\"b\"}}]"), type);

        assertThat(result).isInstanceOf(List.class);
        List<?> list = (List<?>) result;
        assertThat(list).hasSize(2);
        Wrapper<?> first = (Wrapper<?>) list.getFirst();
        assertThat(first.value()).isInstanceOf(Item.class);
        assertThat(((Item) first.value()).name()).isEqualTo("a");
        assertThat(((Item) ((Wrapper<?>) list.get(1)).value()).name()).isEqualTo("b");
    }

    @Test
    @DisplayName("Map<String, List<Item>> reads with typed values")
    void readsMapOfListsWithTypedElements() {
        String type = "java.util.Map<java.lang.String," + "java.util.List<" + ITEM + ">>";

        Object result = KekropJson.readValue(bytes("{\"k\":[{\"name\":\"x\"}]}"), type);

        assertThat(result).isInstanceOf(Map.class);
        Object element = ((List<?>) ((Map<?, ?>) result).get("k")).getFirst();
        assertThat(element).isInstanceOf(Item.class);
        assertThat(((Item) element).name()).isEqualTo("x");
    }

    @Test
    @DisplayName("A @Variants union element inside a generic wrapper binds as its variant")
    void bindsUnionElementInsideGenericWrapperAsVariant() {
        String type = "java.util.List<" + WRAPPER + "<" + SHAPE + ">>";

        Object result =
                KekropJson.readValue(
                        bytes(
                                "[{\"value\":{\"kind\":\"circle\",\"radius\":3}},{\"value\":{\"kind\":\"square\",\"side\":4}}]"),
                        type);

        List<?> list = (List<?>) result;
        assertThat(((Wrapper<?>) list.get(0)).value()).isEqualTo(new Circle(3));
        assertThat(((Wrapper<?>) list.get(1)).value()).isEqualTo(new Square(4));
    }

    @Test
    @DisplayName("A malformed type string is an IllegalArgumentException naming the string")
    void malformedTypeStringIsIllegalArgumentNamingTheString() {
        String type = "java.util.List<" + ITEM;

        assertThatThrownBy(() -> KekropJson.readValue(bytes("[]"), type))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining(type);
    }

    @Test
    @DisplayName("An unresolvable class name is an IllegalArgumentException naming the string")
    void unresolvableClassNameIsIllegalArgumentNamingTheString() {
        String type = "java.util.List<org.kekrop.web.core.json.DoesNotExist>";

        assertThatThrownBy(() -> KekropJson.readValue(bytes("[]"), type))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining(type);
    }

    @Test
    @DisplayName("A deserialize failure is a KekropJsonParseException")
    void deserializeFailureIsParseException() {
        String type = "java.util.List<" + ITEM + ">";

        assertThatThrownBy(() -> KekropJson.readValue(bytes("{\"not\":\"a list\"}"), type))
                .isInstanceOf(KekropJsonParseException.class);
    }

    @Test
    @DisplayName("A JSON null body is a KekropJsonParseException, never null")
    void nullBodyIsParseException() {
        String type = "java.util.List<" + ITEM + ">";

        assertThatThrownBy(() -> KekropJson.readValue(bytes("null"), type))
                .isInstanceOf(KekropJsonParseException.class);
    }
}
