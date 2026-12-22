package org.kekrop.web.core.json;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.enum_.code.Code;
import org.kekrop.web.PatchField;
import org.kekrop.web.Variant;
import org.kekrop.web.Variants;

/**
 * A {@link PatchField} record component is read as absent (member omitted), cleared (JSON {@code null}) or a value
 * read exactly as the plain component type would be; outside a record component it is not defaulted; it is never
 * written.
 *
 * <p>Pins {@code WEB-CORE-JSON-23}, {@code WEB-CORE-JSON-24} and {@code WEB-CORE-JSON-25}, and through them
 * {@code WEB-CORE-JSON-2}, {@code WEB-CORE-JSON-12} and {@code WEB-CORE-JSON-14}.
 */
@DisplayName("KekropJson PatchField")
class KekropJsonPatchFieldTest {

    public enum Rarity {
        @Code("rare")
        RARE
    }

    public record Item(String id, int count) {}

    public record Entry(
            PatchField<String> name,
            PatchField<Rarity> rarity,
            PatchField<List<Item>> items,
            PatchField<Map<String, String>> titles) {}

    public record PlainEntry(
            String name, Rarity rarity, List<Item> items, Map<String, String> titles) {}

    public record Localized(PatchField<Map<Locale, String>> titles) {}

    public record Nested(PatchField<Item> item) {}

    @Variants(by = "type")
    public sealed interface Change permits Strength, Rename {}

    @Variant("strength")
    public record Strength(int value) implements Change {}

    @Variant("rename")
    public record Rename(String value) implements Change {}

    public record Changing(PatchField<Change> change, PatchField<List<Change>> changes) {}

    public static final class PlainClass {
        // Only read, never assigned in code: the test asserts Jackson leaves a non-record field
        // unset (not defaulted).
        @SuppressWarnings("unused")
        public PatchField<String> name;
    }

    @Test
    @DisplayName("an empty object reads every PatchField component as absent()")
    void omittedMembersAreAbsent() {
        Entry entry = KekropJson.readValue("{}", Entry.class);

        assertThat(entry.name()).isEqualTo(PatchField.absent());
        assertThat(entry.rarity()).isEqualTo(PatchField.absent());
        assertThat(entry.items()).isEqualTo(PatchField.absent());
        assertThat(entry.titles()).isEqualTo(PatchField.absent());
    }

    @Test
    @DisplayName("a JSON null reads every PatchField component as cleared()")
    void nullMembersAreCleared() {
        Entry entry =
                KekropJson.readValue(
                        "{\"name\":null,\"rarity\":null,\"items\":null,\"titles\":null}",
                        Entry.class);

        assertThat(entry.name()).isEqualTo(PatchField.cleared());
        assertThat(entry.rarity()).isEqualTo(PatchField.cleared());
        assertThat(entry.items()).isEqualTo(PatchField.cleared());
        assertThat(entry.titles()).isEqualTo(PatchField.cleared());
    }

    @Test
    @DisplayName("values read to of(v), v equal to what the plain component type reads")
    void valuesAreReadLikeThePlainComponents() {
        String json =
                "{\"name\":\"Elf\",\"rarity\":\"rare\",\"items\":[{\"id\":\"i1\",\"count\":2}],"
                        + "\"titles\":{\"en\":\"Elf\"}}";

        Entry entry = KekropJson.readValue(json, Entry.class);
        PlainEntry plain = KekropJson.readValue(json, PlainEntry.class);

        assertThat(entry.name()).isEqualTo(PatchField.of(plain.name()));
        assertThat(entry.rarity()).isEqualTo(PatchField.of(plain.rarity()));
        assertThat(entry.items()).isEqualTo(PatchField.of(plain.items()));
        assertThat(entry.titles()).isEqualTo(PatchField.of(plain.titles()));
        assertThat(entry.rarity().value()).isEqualTo(Rarity.RARE);
        assertThat(entry.items().value()).containsExactly(new Item("i1", 2));
    }

    @Test
    @DisplayName("each member is told apart independently within one object")
    void mixedStatesInOneObject() {
        Entry entry = KekropJson.readValue("{\"name\":\"Elf\",\"rarity\":null}", Entry.class);

        assertThat(entry.name()).isEqualTo(PatchField.of("Elf"));
        assertThat(entry.rarity()).isEqualTo(PatchField.cleared());
        assertThat(entry.items()).isEqualTo(PatchField.absent());
        assertThat(entry.titles()).isEqualTo(PatchField.absent());
    }

    @Test
    @DisplayName("the full generic type is kept: list elements are records, not maps")
    void genericTypeIsKept() {
        Entry entry =
                KekropJson.readValue(
                        "{\"items\":[{\"id\":\"a\",\"count\":1},{\"id\":\"b\",\"count\":2}]}",
                        Entry.class);

        assertThat(entry.items().value())
                .hasSize(2)
                .allSatisfy(item -> assertThat(item).isInstanceOf(Item.class));
    }

    @Test
    @DisplayName("PatchField<Map<Locale, String>> keeps its Locale keys")
    void localeKeyedMapIsKept() {
        Localized localized =
                KekropJson.readValue(
                        "{\"titles\":{\"en\":\"Elf\",\"de\":\"Elb\"}}", Localized.class);

        assertThat(localized.titles().value())
                .containsEntry(Locale.forLanguageTag("en"), "Elf")
                .containsEntry(Locale.forLanguageTag("de"), "Elb")
                .hasSize(2);
    }

    @Test
    @DisplayName(
            "PatchField<SomeRecord> reads the record, and a JSON null is cleared, an omitted member absent")
    void recordValue() {
        assertThat(
                        KekropJson.readValue("{\"item\":{\"id\":\"i1\",\"count\":3}}", Nested.class)
                                .item())
                .isEqualTo(PatchField.of(new Item("i1", 3)));
        assertThat(KekropJson.readValue("{\"item\":null}", Nested.class).item())
                .isEqualTo(PatchField.cleared());
        assertThat(KekropJson.readValue("{}", Nested.class).item()).isEqualTo(PatchField.absent());
    }

    @Test
    @DisplayName(
            "PatchField<SomeUnion> and PatchField<List<SomeUnion>> are read by the @Variants discriminator")
    void unionValue() {
        Changing changing =
                KekropJson.readValue(
                        "{\"change\":{\"value\":18,\"type\":\"strength\"},"
                                + "\"changes\":[{\"type\":\"rename\",\"value\":\"Aria\"},{\"type\":\"strength\",\"value\":9}]}",
                        Changing.class);

        assertThat(changing.change()).isEqualTo(PatchField.of(new Strength(18)));
        assertThat(changing.changes())
                .isEqualTo(PatchField.of(List.of(new Rename("Aria"), new Strength(9))));
    }

    @Test
    @DisplayName("an unknown union tag inside a PatchField is a parse failure")
    void unknownUnionTagFails() {
        assertThatThrownBy(() ->
                        KekropJson.readValue("{\"change\":{\"type\":\"nope\"}}", Changing.class))
                .isInstanceOf(KekropJsonParseException.class);
    }

    @Test
    @DisplayName("an enum value that is no code fails as a parse failure, never as cleared()")
    void unknownEnumCodeFails() {
        assertThatThrownBy(() -> KekropJson.readValue("{\"rarity\":\"nope\"}", Entry.class))
                .isInstanceOf(KekropJsonParseException.class);
    }

    @Test
    @DisplayName("a JSON number for an enum inside a PatchField is a parse failure")
    void numberForEnumFails() {
        assertThatThrownBy(() -> KekropJson.readValue("{\"rarity\":1}", Entry.class))
                .isInstanceOf(KekropJsonParseException.class);
    }

    @Test
    @DisplayName("a bad element inside a PatchField<List<Item>> is a parse failure")
    void badListElementFails() {
        assertThatThrownBy(() ->
                        KekropJson.readValue(
                                "{\"items\":[{\"id\":\"a\",\"count\":\"many\"}]}", Entry.class))
                .isInstanceOf(KekropJsonParseException.class);
        assertThatThrownBy(() -> KekropJson.readValue("{\"items\":{\"id\":\"a\"}}", Entry.class))
                .isInstanceOf(KekropJsonParseException.class);
    }

    @Test
    @DisplayName("a PatchField field of a plain class is not defaulted: an unset field stays null")
    void plainClassFieldIsNotDefaulted() {
        assertThat(KekropJson.readValue("{}", PlainClass.class).name).isNull();
    }

    @Test
    @DisplayName(
            "writing a record that holds a PatchField fails as a KekropJsonWriteException naming PatchField")
    void writingRecordWithPatchFieldFails() {
        for (Entry entry :
                List.of(
                        new Entry(
                                PatchField.of("Elf"),
                                PatchField.absent(),
                                PatchField.absent(),
                                PatchField.absent()),
                        new Entry(
                                PatchField.cleared(),
                                PatchField.absent(),
                                PatchField.absent(),
                                PatchField.absent()),
                        new Entry(
                                PatchField.absent(),
                                PatchField.absent(),
                                PatchField.absent(),
                                PatchField.absent()))) {
            assertThatThrownBy(() -> KekropJson.writeValueAsString(entry))
                    .as("writing %s", entry)
                    .isInstanceOf(KekropJsonWriteException.class)
                    .satisfies(e -> assertThat(chainMessages(e)).contains("PatchField"));
        }
    }

    @Test
    @DisplayName(
            "writing bytes of a record that holds a PatchField fails as a KekropJsonWriteException")
    void writingBytesFails() {
        Nested nested = new Nested(PatchField.of(new Item("i1", 1)));

        assertThatThrownBy(() -> KekropJson.writeValueAsBytes(nested))
                .isInstanceOf(KekropJsonWriteException.class);
    }

    @Test
    @DisplayName(
            "writing a PatchField itself, in every state, fails as a KekropJsonWriteException naming it")
    void writingPatchFieldItselfFails() {
        for (PatchField<String> field :
                List.of(
                        PatchField.<String>absent(),
                        PatchField.<String>cleared(),
                        PatchField.of("x"))) {
            assertThatThrownBy(() -> KekropJson.writeValueAsString(field))
                    .as("writing %s", field)
                    .isInstanceOf(KekropJsonWriteException.class)
                    .satisfies(e -> assertThat(chainMessages(e)).contains("PatchField"));
        }
    }

    @Test
    @DisplayName("a PatchField held in a list element or a map value is refused on write too")
    void writingPatchFieldInContainerFails() {
        assertThatThrownBy(() -> KekropJson.writeValueAsString(List.of(PatchField.of("x"))))
                .isInstanceOf(KekropJsonWriteException.class);
        assertThatThrownBy(() -> KekropJson.writeValueAsString(Map.of("k", PatchField.cleared())))
                .isInstanceOf(KekropJsonWriteException.class);
    }

    private static String chainMessages(Throwable failure) {
        StringBuilder all = new StringBuilder();
        for (Throwable t = failure; t != null; t = t.getCause()) {
            all.append(t.getMessage()).append('\n');
        }
        return all.toString();
    }
}
