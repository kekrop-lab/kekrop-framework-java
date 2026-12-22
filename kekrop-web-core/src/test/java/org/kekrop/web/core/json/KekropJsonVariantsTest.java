package org.kekrop.web.core.json;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.web.Variant;
import org.kekrop.web.Variants;

/**
 * A {@link Variants} union travels through {@link KekropJson} by its discriminator property, from the closed
 * set of permitted records, and never by a class name from the payload.
 *
 * <p>Pins {@code WEB-CORE-JSON-10}, {@code WEB-CORE-JSON-14}, {@code WEB-CORE-JSON-15},
 * {@code WEB-CORE-JSON-16}, {@code WEB-CORE-JSON-17}.
 *
 * <p>The typed accessors of the parse failure are expected as {@code discriminator()} (the property name)
 * and {@code allowedTags()} (the tags in permits order).
 */
@DisplayName("KekropJson @Variants unions")
class KekropJsonVariantsTest {

    @Variants(by = "type")
    public sealed interface Change permits Strength, Name, InventoryAdd, Untagged {}

    @Variant("strength")
    public record Strength(int value) implements Change {}

    @Variant("name")
    public record Name(String value) implements Change {}

    @Variant("inventory.add")
    public record InventoryAdd(Item item) implements Change {}

    /** A permitted subtype without {@code @Variant}: never selected. */
    public record Untagged(int value) implements Change {}

    @Variants(by = "kind")
    public sealed interface Item permits Existing, Fresh {}

    @Variant("existing")
    public record Existing(String id) implements Item {}

    @Variant("new")
    public record Fresh(String title) implements Item {}

    @Variants(by = "kind")
    public sealed interface Amount permits Price, Total {}

    @Variant("price")
    public record Price(BigDecimal amount) implements Amount {}

    @Variant("total")
    public record Total(long count) implements Amount {}

    public record Holder(Change change, List<Change> changes) {}

    public record OwnType(Strength strength) {}

    private static final List<String> TAGS = List.of("strength", "name", "inventory.add");

    private static void assertRefused(String json) {
        assertThatThrownBy(() -> KekropJson.readValue(json, Change.class))
                .isInstanceOfSatisfying(
                        KekropJsonParseException.class,
                        e -> {
                            assertThat(e.discriminator()).isEqualTo("type");
                            assertThat(e.allowedTags()).containsExactlyElementsOf(TAGS);
                        });
    }

    private static String tagOf(Change value) {
        return value.getClass().getAnnotation(Variant.class).value();
    }

    @Test
    @DisplayName("each variant reads with the tag first")
    void readsEachVariantTagFirst() {
        assertThat(KekropJson.readValue("{\"type\":\"strength\",\"value\":18}", Change.class))
                .isEqualTo(new Strength(18));
        assertThat(KekropJson.readValue("{\"type\":\"name\",\"value\":\"Aria\"}", Change.class))
                .isEqualTo(new Name("Aria"));
        assertThat(
                        KekropJson.readValue(
                                "{\"type\":\"inventory.add\",\"item\":{\"kind\":\"existing\",\"id\":\"i1\"}}",
                                Change.class))
                .isEqualTo(new InventoryAdd(new Existing("i1")));
    }

    @Test
    @DisplayName("each variant reads with the tag last")
    void readsEachVariantTagLast() {
        assertThat(KekropJson.readValue("{\"value\":18,\"type\":\"strength\"}", Change.class))
                .isEqualTo(new Strength(18));
        assertThat(KekropJson.readValue("{\"value\":\"Aria\",\"type\":\"name\"}", Change.class))
                .isEqualTo(new Name("Aria"));
        assertThat(
                        KekropJson.readValue(
                                "{\"item\":{\"id\":\"i1\",\"kind\":\"existing\"},\"type\":\"inventory.add\"}",
                                Change.class))
                .isEqualTo(new InventoryAdd(new Existing("i1")));
    }

    @Test
    @DisplayName("a mixed List of variants reads in order")
    void readsMixedListInOrder() {
        String json =
                "{\"change\":{\"value\":\"x\",\"type\":\"name\"},\"changes\":["
                        + "{\"type\":\"name\",\"value\":\"A\"},"
                        + "{\"value\":5,\"type\":\"strength\"},"
                        + "{\"type\":\"inventory.add\",\"item\":{\"kind\":\"new\",\"title\":\"Sword\"}}]}";

        Holder holder = KekropJson.readValue(json, Holder.class);

        assertThat(holder.change()).isEqualTo(new Name("x"));
        assertThat(holder.changes())
                .containsExactly(
                        new Name("A"), new Strength(5), new InventoryAdd(new Fresh("Sword")));
    }

    @Test
    @DisplayName(
            "a nested union member reads, and a union reads as a top-level body with the tag last")
    void readsNestedUnion() {
        assertThat(
                        KekropJson.readValue(
                                "{\"type\":\"inventory.add\",\"item\":{\"kind\":\"new\",\"title\":\"Bow\"}}",
                                Change.class))
                .isEqualTo(new InventoryAdd(new Fresh("Bow")));
        assertThat(KekropJson.readValue("{\"title\":\"Bow\",\"kind\":\"new\"}", Item.class))
                .isEqualTo(new Fresh("Bow"));
    }

    @Test
    @DisplayName(
            "a BigDecimal member read through the union keeps its scale and digits, as through the record")
    void readsBigDecimalWithoutLoss() {
        List<String> numbers =
                List.of(
                        "1.10",
                        "12345678901234567890.123456789",
                        "0.1000000000000000055511151231257827");

        for (String number : numbers) {
            String tagFirst = "{\"kind\":\"price\",\"amount\":" + number + "}";
            String tagLast = "{\"amount\":" + number + ",\"kind\":\"price\"}";

            Amount first = KekropJson.readValue(tagFirst, Amount.class);
            Amount last = KekropJson.readValue(tagLast, Amount.class);

            Price direct = KekropJson.readValue(tagFirst, Price.class);
            assertThat(direct.amount()).isEqualTo(new BigDecimal(number));
            assertThat(first).isEqualTo(direct);
            assertThat(last).isEqualTo(direct);
            assertThat(((Price) first).amount().scale()).isEqualTo(direct.amount().scale());
            assertThat(((Price) last).amount().scale()).isEqualTo(direct.amount().scale());
        }
    }

    @Test
    @DisplayName(
            "a long near Long.MAX_VALUE read through the union keeps its value, as through the record")
    void readsLargeLongWithoutLoss() {
        String tagFirst = "{\"kind\":\"total\",\"count\":" + (Long.MAX_VALUE - 1) + "}";
        String tagLast = "{\"count\":" + (Long.MAX_VALUE - 1) + ",\"kind\":\"total\"}";

        Total direct = KekropJson.readValue(tagFirst, Total.class);

        assertThat(direct.count()).isEqualTo(Long.MAX_VALUE - 1);
        assertThat(KekropJson.readValue(tagFirst, Amount.class)).isEqualTo(direct);
        assertThat(KekropJson.readValue(tagLast, Amount.class)).isEqualTo(direct);
    }

    @Test
    @DisplayName("writing each variant through the union puts the tag first and round-trips")
    void writesThroughUnionTagFirstAndRoundTrips() {
        List<Change> values =
                List.of(new Strength(18), new Name("Aria"), new InventoryAdd(new Fresh("Sword")));

        for (Change value : values) {
            Holder holder = new Holder(value, null);

            String json = KekropJson.writeValueAsString(holder);

            assertThat(json).startsWith("{\"change\":{\"type\":\"" + tagOf(value) + "\"");
            assertThat(KekropJson.readValue(json, Holder.class)).isEqualTo(holder);
        }
    }

    @Test
    @DisplayName(
            "a union-typed member and List element are written with the tag first, nested unions too")
    void writesMembersThroughUnion() {
        Holder holder =
                new Holder(
                        new Strength(1),
                        List.of(new Name("n"), new InventoryAdd(new Existing("i1"))));

        String json = KekropJson.writeValueAsString(holder);

        assertThat(json).contains("\"change\":{\"type\":\"strength\",\"value\":1}");
        assertThat(json).contains("{\"type\":\"name\",\"value\":\"n\"}");
        assertThat(json)
                .contains(
                        "{\"type\":\"inventory.add\",\"item\":{\"kind\":\"existing\",\"id\":\"i1\"}}");
        assertThat(KekropJson.readValue(json, Holder.class)).isEqualTo(holder);
    }

    @Test
    @DisplayName("a variant record is written with the tag first whatever its declared type")
    void writesRecordWithTagWhateverDeclaredType() {
        String top = KekropJson.writeValueAsString(new Strength(18));
        String member = KekropJson.writeValueAsString(new OwnType(new Strength(18)));
        String list =
                KekropJson.writeValueAsString(
                        List.of(
                                new Strength(1),
                                new Name("n"),
                                new InventoryAdd(new Existing("i1"))));

        assertThat(top).isEqualTo("{\"type\":\"strength\",\"value\":18}");
        assertThat(member).isEqualTo("{\"strength\":{\"type\":\"strength\",\"value\":18}}");
        assertThat(list)
                .isEqualTo(
                        "[{\"type\":\"strength\",\"value\":1},{\"type\":\"name\",\"value\":\"n\"},"
                                + "{\"type\":\"inventory.add\",\"item\":{\"kind\":\"existing\",\"id\":\"i1\"}}]");
    }

    @Test
    @DisplayName(
            "reading through the record's own type ignores the discriminator as an unknown member")
    void readsThroughRecordTypeIgnoringTag() {
        assertThat(KekropJson.readValue("{\"type\":\"strength\",\"value\":18}", Strength.class))
                .isEqualTo(new Strength(18));
        assertThat(
                        KekropJson.readValue(
                                "{\"strength\":{\"type\":\"strength\",\"value\":18}}",
                                OwnType.class))
                .isEqualTo(new OwnType(new Strength(18)));
    }

    @Test
    @DisplayName("a missing discriminator fails naming the property and the allowed tags")
    void missingDiscriminatorFails() {
        assertRefused("{\"value\":18}");
    }

    @Test
    @DisplayName("a numeric discriminator fails naming the property and the allowed tags")
    void numericDiscriminatorFails() {
        assertRefused("{\"type\":1,\"value\":18}");
    }

    @Test
    @DisplayName("an unknown tag fails naming the property and the allowed tags")
    void unknownTagFails() {
        assertRefused("{\"type\":\"dexterity\",\"value\":18}");
    }

    @Test
    @DisplayName("the message names the union, the property and the allowed tags in permits order")
    void messageNamesUnionPropertyAndTags() {
        assertThatThrownBy(() -> KekropJson.readValue("{\"type\":\"dexterity\"}", Change.class))
                .isInstanceOf(KekropJsonParseException.class)
                .hasMessageContaining("Change")
                .hasMessageContaining("type")
                .hasMessageContaining("strength, name, inventory.add");
    }

    @Test
    @DisplayName("a nested union with an unknown tag fails naming its own property and tags")
    void nestedUnknownTagFails() {
        String json = "{\"type\":\"inventory.add\",\"item\":{\"kind\":\"gone\"}}";

        assertThatThrownBy(() -> KekropJson.readValue(json, Change.class))
                .isInstanceOfSatisfying(
                        KekropJsonParseException.class,
                        e -> {
                            assertThat(e.discriminator()).isEqualTo("kind");
                            assertThat(e.allowedTags()).containsExactly("existing", "new");
                        });
    }

    @Test
    @DisplayName(
            "a class name in the payload is never instantiated and fails as an unknown or missing tag")
    void classNameInPayloadIsRefused() {
        assertRefused("{\"@class\":\"java.lang.Runtime\",\"value\":1}");
        assertRefused("{\"type\":\"" + Strength.class.getName() + "\",\"value\":1}");
        assertRefused("{\"type\":\"java.lang.Runtime\"}");
    }

    @Test
    @DisplayName("a permitted subtype without @Variant is never selected")
    void untaggedSubtypeIsNeverSelected() {
        assertRefused("{\"type\":\"Untagged\",\"value\":1}");
        assertRefused("{\"type\":\"" + Untagged.class.getName() + "\",\"value\":1}");
    }
}
