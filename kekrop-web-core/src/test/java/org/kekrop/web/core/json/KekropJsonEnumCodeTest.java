package org.kekrop.web.core.json;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.enum_.code.Code;

/**
 * An enum constant travels through {@link KekropJson} as its {@link Code}, or as its Java name when it
 * has none; an enum without any {@code @Code} behaves exactly as before; a broken enum fails fast.
 *
 * <p>Pins {@code WEB-CORE-JSON-1}, {@code WEB-CORE-JSON-2}, {@code WEB-CORE-JSON-12},
 * {@code WEB-CORE-JSON-13}.
 */
@DisplayName("KekropJson enum code")
class KekropJsonEnumCodeTest {

    public enum Skill {
        @Code("sleightOfHand")
        SLEIGHT_OF_HAND,
        @Code("skill.athletics")
        ATHLETICS,
        ARCANA
    }

    public enum Plain {
        ALPHA,
        BETA
    }

    public enum DuplicateCode {
        @Code("same")
        FIRST,
        @Code("same")
        SECOND
    }

    public enum NameClash {
        @Code("OTHER")
        ONE,
        OTHER
    }

    public enum BlankCode {
        @Code(" ")
        ONE,
        TWO
    }

    public static final class FieldDto {
        public Skill skill;
        public List<Skill> skills;
    }

    public record RecordDto(Skill skill, List<Skill> skills) {}

    public static final class PlainDto {
        public Plain plain;
        public List<Plain> plains;
    }

    public static final class DuplicateDto {
        public DuplicateCode value;
    }

    @Test
    @DisplayName(
            "a field and a List element are written as the codes and the unannotated constant's name")
    void writesFieldAndListByCode() {
        FieldDto dto = new FieldDto();
        dto.skill = Skill.SLEIGHT_OF_HAND;
        dto.skills = List.of(Skill.ATHLETICS, Skill.ARCANA, Skill.SLEIGHT_OF_HAND);

        String json = KekropJson.writeValueAsString(dto);

        assertThat(json).contains("\"skill\":\"sleightOfHand\"");
        assertThat(json).contains("\"skills\":[\"skill.athletics\",\"ARCANA\",\"sleightOfHand\"]");
        assertThat(json).doesNotContain("SLEIGHT_OF_HAND").doesNotContain("ATHLETICS");
    }

    @Test
    @DisplayName("a field and a List element are read back from the codes and the unannotated name")
    void readsFieldAndListByCode() {
        String json = "{\"skill\":\"skill.athletics\",\"skills\":[\"sleightOfHand\",\"ARCANA\"]}";

        FieldDto dto = KekropJson.readValue(json, FieldDto.class);

        assertThat(dto.skill).isEqualTo(Skill.ATHLETICS);
        assertThat(dto.skills).containsExactly(Skill.SLEIGHT_OF_HAND, Skill.ARCANA);
    }

    @Test
    @DisplayName("a record component round-trips by code")
    void recordComponentRoundTrips() {
        RecordDto dto =
                new RecordDto(Skill.ATHLETICS, List.of(Skill.SLEIGHT_OF_HAND, Skill.ARCANA));

        String json = KekropJson.writeValueAsString(dto);
        RecordDto back = KekropJson.readValue(json, RecordDto.class);

        assertThat(json).contains("\"skill\":\"skill.athletics\"");
        assertThat(json).contains("\"skills\":[\"sleightOfHand\",\"ARCANA\"]");
        assertThat(back).isEqualTo(dto);
    }

    @Test
    @DisplayName("a top-level enum body round-trips by code")
    void topLevelBodyRoundTrips() {
        String json = KekropJson.writeValueAsString(Skill.SLEIGHT_OF_HAND);
        Skill back = KekropJson.readValue(json, Skill.class);

        assertThat(json).isEqualTo("\"sleightOfHand\"");
        assertThat(back).isEqualTo(Skill.SLEIGHT_OF_HAND);
    }

    @Test
    @DisplayName("the Java name of a constant whose code differs is refused as a parse failure")
    void javaNameOfCodedConstantIsRefused() {
        assertThatThrownBy(() ->
                        KekropJson.readValue("{\"skill\":\"SLEIGHT_OF_HAND\"}", FieldDto.class))
                .isInstanceOf(KekropJsonParseException.class);
        assertThatThrownBy(() -> KekropJson.readValue("\"ATHLETICS\"", Skill.class))
                .isInstanceOf(KekropJsonParseException.class);
        assertThatThrownBy(() ->
                        KekropJson.readValue("{\"skills\":[\"SLEIGHT_OF_HAND\"]}", FieldDto.class))
                .isInstanceOf(KekropJsonParseException.class);
    }

    @Test
    @DisplayName("an unknown string and a wrong-case code are refused as a parse failure")
    void unknownAndWrongCaseAreRefused() {
        assertThat(KekropJson.readValue("{\"skill\":\"sleightOfHand\"}", FieldDto.class).skill)
                .isEqualTo(Skill.SLEIGHT_OF_HAND);
        assertThatThrownBy(() -> KekropJson.readValue("{\"skill\":\"nope\"}", FieldDto.class))
                .isInstanceOf(KekropJsonParseException.class);
        assertThatThrownBy(
                        () -> KekropJson.readValue("{\"skill\":\"SleightOfHand\"}", FieldDto.class))
                .isInstanceOf(KekropJsonParseException.class);
        assertThatThrownBy(() ->
                        KekropJson.readValue(
                                "{\"skills\":[\"sleightOfHand\",\"nope\"]}", FieldDto.class))
                .isInstanceOf(KekropJsonParseException.class);
    }

    @Test
    @DisplayName("an enum without any @Code round-trips by name exactly as before")
    void enumWithoutCodeRoundTripsByName() {
        PlainDto dto = new PlainDto();
        dto.plain = Plain.BETA;
        dto.plains = List.of(Plain.ALPHA, Plain.BETA);

        String json = KekropJson.writeValueAsString(dto);
        PlainDto back = KekropJson.readValue(json, PlainDto.class);

        assertThat(json).contains("\"plain\":\"BETA\"").contains("\"plains\":[\"ALPHA\",\"BETA\"]");
        assertThat(back.plain).isEqualTo(Plain.BETA);
        assertThat(back.plains).containsExactly(Plain.ALPHA, Plain.BETA);
        assertThatThrownBy(() -> KekropJson.readValue("{\"plain\":\"gamma\"}", PlainDto.class))
                .isInstanceOf(KekropJsonParseException.class);
    }

    @Test
    @DisplayName(
            "an enum with a duplicate code fails on write with an unwrapped unchecked exception naming enum, constants and code")
    void duplicateCodeFailsOnWrite() {
        DuplicateDto dto = new DuplicateDto();
        dto.value = DuplicateCode.FIRST;
        assertThat(dto.value).isSameAs(DuplicateCode.FIRST);

        assertThatThrownBy(() -> KekropJson.writeValueAsString(dto))
                .satisfies(e -> assertServerDefect(e, "DuplicateCode", "FIRST", "SECOND", "same"));
    }

    @Test
    @DisplayName(
            "an enum with a duplicate code fails on read with an unwrapped unchecked exception naming enum, constants and code")
    void duplicateCodeFailsOnRead() {
        assertThat(DuplicateCode.values())
                .containsExactly(DuplicateCode.FIRST, DuplicateCode.SECOND);

        assertThatThrownBy(() -> KekropJson.readValue("{\"value\":\"FIRST\"}", DuplicateDto.class))
                .satisfies(e -> assertServerDefect(e, "DuplicateCode", "FIRST", "SECOND", "same"));
    }

    @Test
    @DisplayName(
            "a code equal to another unannotated constant's name fails on write and read as a server defect")
    void codeEqualToAnotherConstantsNameFailsFast() {
        assertThatThrownBy(() -> KekropJson.writeValueAsString(NameClash.ONE))
                .satisfies(e -> assertServerDefect(e, "NameClash", "ONE", "OTHER", "OTHER"));
        assertThatThrownBy(() -> KekropJson.readValue("\"OTHER\"", NameClash.class))
                .satisfies(e -> assertServerDefect(e, "NameClash", "ONE", "OTHER", "OTHER"));
    }

    @Test
    @DisplayName(
            "a blank code fails on write and read as a server defect naming the enum and the constant")
    void blankCodeFailsFast() {
        assertThatThrownBy(() -> KekropJson.writeValueAsString(BlankCode.ONE))
                .satisfies(e -> assertServerDefect(e, "BlankCode", "ONE"));
        assertThatThrownBy(() -> KekropJson.readValue("\"TWO\"", BlankCode.class))
                .satisfies(e -> assertServerDefect(e, "BlankCode", "ONE"));
    }

    /**
     * A broken enum is the server's own defect: the exception is unchecked, is neither of the client/server
     * JSON exceptions nor a Jackson wrapper, and its own message (not a cause's) carries every name.
     */
    private static void assertServerDefect(Throwable thrown, String... namesInMessage) {
        assertThat(thrown)
                .isInstanceOf(RuntimeException.class)
                .isNotInstanceOf(KekropJsonParseException.class)
                .isNotInstanceOf(KekropJsonWriteException.class)
                .isNotInstanceOf(com.fasterxml.jackson.core.JsonProcessingException.class);
        assertThat(thrown.getMessage()).contains(namesInMessage);
    }
}
