package org.kekrop.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.Modifier;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Bucket-A contract oracle for {@link Response}: body/headers/cookies only (never a status), final
 * and non-extensible, immutable (each mutator-looking method returns a new instance).
 *
 * <p>Pins {@code WEB-RESPONSE-4}, {@code WEB-RESPONSE-5}, {@code WEB-RESPONSE-6}.
 */
@DisplayName("Response<T> contract")
class ResponseContractTest {

    @Test
    @DisplayName("is final (non-extensible)")
    void isFinal() {
        assertThat(Modifier.isFinal(Response.class.getModifiers())).isTrue();
    }

    @Test
    @DisplayName("carries no status member anywhere on its public surface")
    void carriesNoStatusMember() {
        for (var method : Response.class.getMethods()) {
            assertThat(method.getName()).doesNotContainIgnoringCase("status");
        }
    }

    @Test
    @DisplayName("of(body) carries the body and no headers or cookies")
    void ofCarriesBodyOnly() {
        Response<String> response = Response.of("hello");

        assertThat(response.body()).isEqualTo("hello");
        assertThat(response.headers()).isEmpty();
        assertThat(response.cookies()).isEmpty();
    }

    @Test
    @DisplayName("of(null) is a legitimate body for a @Nullable-typed response")
    void ofNullIsLegitimate() {
        Response<String> response = Response.of(null);

        assertThat(response.body()).isNull();
    }

    @Test
    @DisplayName("header(...) returns a new instance, leaving the original untouched")
    void headerIsImmutable() {
        Response<String> original = Response.of("hello");
        Response<String> withHeader = original.header("X-Trace", "abc");

        assertThat(original.headers()).isEmpty();
        assertThat(withHeader.headers()).containsEntry("X-Trace", List.of("abc"));
        assertThat(withHeader.body()).isEqualTo("hello");
    }

    @Test
    @DisplayName("header(...) appends rather than replaces a repeated name")
    void headerAppendsRepeatedName() {
        Response<String> response =
                Response.of("hello").header("X-Trace", "a").header("X-Trace", "b");

        assertThat(response.headers()).containsEntry("X-Trace", List.of("a", "b"));
    }

    @Test
    @DisplayName("header(...) rejects a null name or value")
    @SuppressWarnings(
            "DataFlowIssue") // intentional null to a @NotNull parameter, asserting fail-fast
    // rejection
    void headerRejectsNulls() {
        Response<String> response = Response.of("hello");

        assertThatThrownBy(() -> response.header(null, "v"))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> response.header("n", null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("cookie(...) returns a new instance, leaving the original untouched")
    void cookieIsImmutable() {
        Response<String> original = Response.of("hello");
        ResponseCookie cookie = ResponseCookie.builder("session", "abc").build();
        Response<String> withCookie = original.cookie(cookie);

        assertThat(original.cookies()).isEmpty();
        assertThat(withCookie.cookies()).containsExactly(cookie);
    }

    @Test
    @DisplayName("headers() and cookies() are immutable views")
    void accessorsAreImmutable() {
        Response<String> response = Response.of("hello").header("X-Trace", "a");

        assertThatThrownBy(() -> response.headers().put("X-Other", List.of("b")))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> response.cookies().add(ResponseCookie.builder("s", "v").build()))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("headers() type is Map<String, List<String>>")
    void headersTypeShape() {
        Response<String> response = Response.of("hello").header("X-Trace", "a");
        Map<String, List<String>> headers = response.headers();

        assertThat(headers.get("X-Trace")).isInstanceOf(List.class);
    }

    @Test
    @DisplayName("has no public constructor, so it is created only through of(...)")
    void hasNoPublicConstructor() {
        assertThat(Response.class.getConstructors()).isEmpty();
    }

    @Test
    @DisplayName("header(...) keeps the body and the cookies of the receiver")
    void headerKeepsBodyAndCookies() {
        ResponseCookie cookie = ResponseCookie.builder("session", "abc").build();
        Response<String> original = Response.of("hello").cookie(cookie);

        Response<String> withHeader = original.header("X-Trace", "abc");

        assertThat(withHeader).isNotSameAs(original);
        assertThat(withHeader.body()).isEqualTo("hello");
        assertThat(withHeader.cookies()).containsExactly(cookie);
        assertThat(original.headers()).isEmpty();
    }

    @Test
    @DisplayName("cookie(...) keeps the body and the headers of the receiver and appends in order")
    void cookieKeepsBodyAndHeaders() {
        ResponseCookie first = ResponseCookie.builder("first", "1").build();
        ResponseCookie second = ResponseCookie.builder("second", "2").build();
        Response<String> original = Response.of("hello").header("X-Trace", "abc").cookie(first);

        Response<String> withSecond = original.cookie(second);

        assertThat(withSecond).isNotSameAs(original);
        assertThat(withSecond.body()).isEqualTo("hello");
        assertThat(withSecond.headers()).containsEntry("X-Trace", List.of("abc"));
        assertThat(withSecond.cookies()).containsExactly(first, second);
        assertThat(original.cookies()).containsExactly(first);
    }

    @Test
    @DisplayName("cookie(...) rejects a null cookie")
    @SuppressWarnings(
            "DataFlowIssue") // intentional null to a @NotNull parameter, asserting fail-fast
    // rejection
    void cookieRejectsNull() {
        Response<String> response = Response.of("hello");

        assertThatThrownBy(() -> response.cookie(null)).isInstanceOf(NullPointerException.class);
    }
}
