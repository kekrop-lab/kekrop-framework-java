package org.kekrop.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.Modifier;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Contract oracle for the If-None-Match (weak) and If-Match (strong) helpers. */
// Pins WEB-RESPONSE-18, WEB-RESPONSE-20
@DisplayName("EntityTags contract")
class EntityTagsTest {

    @Test
    @DisplayName("is a final class")
    void isFinal() {
        assertThat(Modifier.isFinal(EntityTags.class.getModifiers())).isTrue();
    }

    @Test
    @DisplayName("equal strong tags match, different ones do not")
    void strongTags() {
        assertThat(EntityTags.matches("\"a\"", "\"a\"")).isTrue();
        assertThat(EntityTags.matches("\"b\"", "\"a\"")).isFalse();
    }

    @Test
    @DisplayName("equal weak tags match")
    void weakTags() {
        assertThat(EntityTags.matches("W/\"a\"", "W/\"a\"")).isTrue();
    }

    @Test
    @DisplayName("a weak field tag matches a strong current tag and back")
    void weakAgainstStrong() {
        assertThat(EntityTags.matches("W/\"x\"", "\"x\"")).isTrue();
        assertThat(EntityTags.matches("\"x\"", "W/\"x\"")).isTrue();
    }

    @Test
    @DisplayName("a list matches on a member in the middle, with optional whitespace")
    void listMatchInMiddle() {
        assertThat(EntityTags.matches("\"a\" ,  \"x\"\t, \"c\"", "\"x\"")).isTrue();
        assertThat(EntityTags.matches("\"a\",\"b\",\"c\"", "\"x\"")).isFalse();
    }

    @Test
    @DisplayName("a comma inside a quoted tag is part of the tag")
    void commaInsideTag() {
        assertThat(EntityTags.matches("\"a,b\"", "\"a,b\"")).isTrue();
        assertThat(EntityTags.matches("\"a,b\"", "\"b\"")).isFalse();
    }

    @Test
    @DisplayName("* matches any current tag, alone or in a list")
    void star() {
        assertThat(EntityTags.matches("*", "\"x\"")).isTrue();
        assertThat(EntityTags.matches(" * ", "W/\"x\"")).isTrue();
        assertThat(EntityTags.matches("\"a\", *", "\"x\"")).isTrue();
    }

    @Test
    @DisplayName(
            "a malformed member never matches and never throws, a valid one beside it still can")
    void malformedMember() {
        assertThat(EntityTags.matches("garbage, \"x\"", "\"x\"")).isTrue();
        assertThat(EntityTags.matches("\"x\", garbage", "\"x\"")).isTrue();
        assertThat(EntityTags.matches("x, W/, \"unterminated", "\"x\"")).isFalse();
        assertThat(EntityTags.matches("x", "\"x\"")).isFalse();
        assertThat(EntityTags.matches("\"x\"junk", "\"x\"")).isFalse();
    }

    @Test
    @DisplayName("null and blank give false")
    void nullAndBlank() {
        assertThat(EntityTags.matches(null, "\"x\"")).isFalse();
        assertThat(EntityTags.matches("", "\"x\"")).isFalse();
        assertThat(EntityTags.matches("   ", "\"x\"")).isFalse();
    }

    @Test
    @DisplayName("an invalid current tag is refused as in Response.notModified")
    void invalidCurrentTag() {
        assertThatThrownBy(() -> EntityTags.matches("*", "a3f9"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("a3f9");
    }

    // ---- matchesStrong (If-Match, WEB-RESPONSE-20) ----

    @Test
    @DisplayName("matchesStrong: equal strong tags match, different ones do not")
    void strongEqualStrong() {
        assertThat(EntityTags.matchesStrong("\"2\"", "\"2\"")).isTrue();
        assertThat(EntityTags.matchesStrong("\"1\"", "\"2\"")).isFalse();
    }

    @Test
    @DisplayName("matchesStrong: a weak tag on either side or both never matches by name")
    void strongRefusesWeak() {
        assertThat(EntityTags.matchesStrong("W/\"2\"", "\"2\"")).isFalse();
        assertThat(EntityTags.matchesStrong("\"2\"", "W/\"2\"")).isFalse();
        assertThat(EntityTags.matchesStrong("W/\"2\"", "W/\"2\"")).isFalse();
    }

    @Test
    @DisplayName("matchesStrong: * matches any valid current tag, a weak one included")
    void strongStar() {
        assertThat(EntityTags.matchesStrong("*", "\"2\"")).isTrue();
        assertThat(EntityTags.matchesStrong("*", "W/\"2\"")).isTrue();
        assertThat(EntityTags.matchesStrong(" * ", "\"2\"")).isTrue();
    }

    @Test
    @DisplayName("matchesStrong: a list matches on a strong member, with optional whitespace")
    void strongList() {
        assertThat(EntityTags.matchesStrong("\"1\", \"2\"", "\"2\"")).isTrue();
        assertThat(EntityTags.matchesStrong("\"a\" ,  \"2\"	, \"c\"", "\"2\"")).isTrue();
        assertThat(EntityTags.matchesStrong("\"1\",\"3\"", "\"2\"")).isFalse();
    }

    @Test
    @DisplayName(
            "matchesStrong: a weak member in a list is skipped, a strong one beside it still matches")
    void strongListWithWeakMember() {
        assertThat(EntityTags.matchesStrong("W/\"2\", \"2\"", "\"2\"")).isTrue();
        assertThat(EntityTags.matchesStrong("W/\"2\", \"1\"", "\"2\"")).isFalse();
    }

    @Test
    @DisplayName("matchesStrong: a weak current tag matches nothing but *, even in a list")
    void strongWeakCurrentInList() {
        assertThat(EntityTags.matchesStrong("\"2\", W/\"2\"", "W/\"2\"")).isFalse();
        assertThat(EntityTags.matchesStrong("\"2\", *", "W/\"2\"")).isTrue();
    }

    @Test
    @DisplayName("matchesStrong: opaque-tags are compared octet for octet, case included")
    void strongCaseSensitive() {
        assertThat(EntityTags.matchesStrong("\"Ab\"", "\"ab\"")).isFalse();
        assertThat(EntityTags.matchesStrong("\"Ab\"", "\"Ab\"")).isTrue();
    }

    @Test
    @DisplayName("matchesStrong: a comma inside a quoted tag is part of the tag")
    void strongCommaInsideTag() {
        assertThat(EntityTags.matchesStrong("\"a,b\"", "\"a,b\"")).isTrue();
        assertThat(EntityTags.matchesStrong("\"a,b\"", "\"b\"")).isFalse();
    }

    @Test
    @DisplayName(
            "matchesStrong: a malformed member never matches and never throws, a valid one beside it still can")
    void strongMalformedMember() {
        assertThat(EntityTags.matchesStrong("garbage, \"2\"", "\"2\"")).isTrue();
        assertThat(EntityTags.matchesStrong("\"2\", garbage", "\"2\"")).isTrue();
        assertThat(EntityTags.matchesStrong("x, W/, \"unterminated", "\"2\"")).isFalse();
        assertThat(EntityTags.matchesStrong("2", "\"2\"")).isFalse();
        assertThat(EntityTags.matchesStrong("\"2\"junk", "\"2\"")).isFalse();
    }

    @Test
    @DisplayName("matchesStrong: null and blank give false")
    void strongNullAndBlank() {
        assertThat(EntityTags.matchesStrong(null, "\"2\"")).isFalse();
        assertThat(EntityTags.matchesStrong("", "\"2\"")).isFalse();
        assertThat(EntityTags.matchesStrong("   ", "\"2\"")).isFalse();
    }

    @Test
    @DisplayName(
            "matchesStrong: an invalid current tag throws IllegalArgumentException whatever the value is")
    void strongInvalidCurrentTag() {
        assertThatThrownBy(() -> EntityTags.matchesStrong("*", "a3f9"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("a3f9");
        assertThatThrownBy(() -> EntityTags.matchesStrong("\"2\"", "a3f9"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> EntityTags.matchesStrong(null, "a3f9"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> EntityTags.matchesStrong("", "a3f9"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName(
            "matchesStrong: a null current tag throws NullPointerException even when the value is null")
    @SuppressWarnings(
            "DataFlowIssue") // passes null on purpose to break the @NotNull contract and drive the
    // null-current-tag case
    void strongNullCurrentTag() {
        assertThatThrownBy(() -> EntityTags.matchesStrong("*", null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> EntityTags.matchesStrong(null, null))
                .isInstanceOf(NullPointerException.class);
    }
}
