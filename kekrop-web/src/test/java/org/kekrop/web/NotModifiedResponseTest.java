package org.kekrop.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Contract oracle for {@code Response.notModified}. */
// Pins WEB-RESPONSE-17
@DisplayName("Response.notModified contract")
class NotModifiedResponseTest {

    @Test
    @DisplayName("a strong tag gives a bodiless outcome carrying the ETag header")
    void strongTag() {
        Response<String> response = Response.notModified("\"a3f9\"");

        assertThat(response.notModified()).isTrue();
        assertThat(response.body()).isNull();
        assertThat(response.headers()).containsEntry("ETag", List.of("\"a3f9\""));
        assertThat(response.cookies()).isEmpty();
    }

    @Test
    @DisplayName("a weak tag is accepted as is")
    void weakTag() {
        Response<String> response = Response.notModified("W/\"a3f9\"");

        assertThat(response.headers()).containsEntry("ETag", List.of("W/\"a3f9\""));
    }

    @Test
    @DisplayName("an empty opaque tag is a valid entity-tag")
    void emptyOpaqueTag() {
        Response<String> response = Response.notModified("\"\"");

        assertThat(response.notModified()).isTrue();
    }

    @Test
    @DisplayName("header and cookie chain keep the outcome and the ETag")
    void chainKeepsOutcome() {
        ResponseCookie cookie = ResponseCookie.builder("sid", "1").build();

        Response<String> response =
                Response.<String>notModified("\"a3f9\"")
                        .header("Cache-Control", "max-age=60")
                        .cookie(cookie);

        assertThat(response.notModified()).isTrue();
        assertThat(response.body()).isNull();
        assertThat(response.headers())
                .containsEntry("ETag", List.of("\"a3f9\""))
                .containsEntry("Cache-Control", List.of("max-age=60"));
        assertThat(response.cookies()).containsExactly(cookie);
    }

    @Test
    @DisplayName("an ordinary response is not the not-modified outcome")
    void ordinaryResponseIsNot() {
        assertThat(Response.of("x").notModified()).isFalse();
    }

    @Test
    @DisplayName("an entity-tag without quotes is refused, naming the value")
    void refusesUnquoted() {
        assertThatThrownBy(() -> Response.notModified("a3f9"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("a3f9");
    }

    @Test
    @DisplayName("W/ alone is refused, naming the value")
    void refusesWeakPrefixAlone() {
        assertThatThrownBy(() -> Response.notModified("W/"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("W/");
    }

    @Test
    @DisplayName("a quote inside the tag is refused, naming the value")
    void refusesInnerQuote() {
        assertThatThrownBy(() -> Response.notModified("\"a\"b\""))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("\"a\"b\"");
    }
}
