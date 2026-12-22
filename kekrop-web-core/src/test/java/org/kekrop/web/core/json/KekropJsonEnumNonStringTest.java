package org.kekrop.web.core.json;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.enum_.code.Code;

/**
 * Only a JSON string binds an enum, coded or not: a number (integer or decimal, never by ordinal), a boolean, an
 * object and an array each fail as a {@link KekropJsonParseException}; binding by string is unchanged.
 *
 * <p>Pins {@code WEB-CORE-JSON-21}.
 */
@DisplayName("KekropJson enum from a non-string value")
class KekropJsonEnumNonStringTest {

    public enum Coded {
        @Code("first.code")
        FIRST,
        @Code("second")
        SECOND,
        THIRD
    }

    public enum Uncoded {
        LOW,
        MID,
        HIGH
    }

    public record CodedDto(Coded value) {}

    public record UncodedDto(Uncoded value) {}

    public record CodedListDto(List<Coded> values) {}

    private static final List<String> NON_STRINGS = List.of("0", "1", "1.5", "true", "{}", "[]");

    @Test
    @DisplayName("a non-string value read directly into a coded enum is a parse failure")
    void codedEnumDirectReadRefusesNonString() {
        for (String json : NON_STRINGS) {
            assertThatThrownBy(() -> KekropJson.readValue(json, Coded.class))
                    .as("coded enum from %s", json)
                    .isInstanceOf(KekropJsonParseException.class);
        }
    }

    @Test
    @DisplayName("a non-string value read directly into an uncoded enum is a parse failure")
    void uncodedEnumDirectReadRefusesNonString() {
        for (String json : NON_STRINGS) {
            assertThatThrownBy(() -> KekropJson.readValue(json, Uncoded.class))
                    .as("uncoded enum from %s", json)
                    .isInstanceOf(KekropJsonParseException.class);
        }
    }

    @Test
    @DisplayName("a non-string value in a record field of a coded enum is a parse failure")
    void codedEnumRecordFieldRefusesNonString() {
        for (String json : NON_STRINGS) {
            assertThatThrownBy(
                            () -> KekropJson.readValue("{\"value\":" + json + "}", CodedDto.class))
                    .as("coded record field from %s", json)
                    .isInstanceOf(KekropJsonParseException.class);
        }
    }

    @Test
    @DisplayName("a non-string value in a record field of an uncoded enum is a parse failure")
    void uncodedEnumRecordFieldRefusesNonString() {
        for (String json : NON_STRINGS) {
            assertThatThrownBy(() ->
                            KekropJson.readValue("{\"value\":" + json + "}", UncodedDto.class))
                    .as("uncoded record field from %s", json)
                    .isInstanceOf(KekropJsonParseException.class);
        }
    }

    @Test
    @DisplayName("a non-string element of a List of a coded enum is a parse failure")
    void codedEnumListElementRefusesNonString() {
        for (String json : NON_STRINGS) {
            assertThatThrownBy(() ->
                            KekropJson.readValue(
                                    "{\"values\":[\"second\"," + json + "]}", CodedListDto.class))
                    .as("coded list element from %s", json)
                    .isInstanceOf(KekropJsonParseException.class);
        }
    }

    @Test
    @DisplayName("a non-string value read from bytes by canonical type is a parse failure")
    void canonicalTypeReadRefusesNonString() {
        for (String json : NON_STRINGS) {
            assertThatThrownBy(() ->
                            KekropJson.readValue(
                                    json.getBytes(StandardCharsets.UTF_8), Coded.class.getName()))
                    .as("canonical coded enum from %s", json)
                    .isInstanceOf(KekropJsonParseException.class);
        }
    }

    @Test
    @DisplayName("a string code and a string name still bind a coded and an uncoded enum")
    void stringBindingIsUnchanged() {
        assertThat(KekropJson.readValue("\"first.code\"", Coded.class)).isEqualTo(Coded.FIRST);
        assertThat(KekropJson.readValue("\"THIRD\"", Coded.class)).isEqualTo(Coded.THIRD);
        assertThat(KekropJson.readValue("\"MID\"", Uncoded.class)).isEqualTo(Uncoded.MID);
        assertThat(KekropJson.readValue("{\"value\":\"second\"}", CodedDto.class).value())
                .isEqualTo(Coded.SECOND);
        assertThat(KekropJson.readValue("{\"value\":\"HIGH\"}", UncodedDto.class).value())
                .isEqualTo(Uncoded.HIGH);
    }
}
