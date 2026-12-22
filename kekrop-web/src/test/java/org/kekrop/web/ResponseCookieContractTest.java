package org.kekrop.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.Modifier;
import java.time.Duration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Bucket-A contract oracle for {@link ResponseCookie}: secure-by-default builder (HttpOnly + Secure +
 * SameSite=Lax), relaxed only by an explicit call.
 *
 * <p>Pins {@code WEB-RESPONSE-7}, {@code WEB-RESPONSE-14} (path) and {@code WEB-RESPONSE-15} (maxAge).
 */
@DisplayName("ResponseCookie contract")
class ResponseCookieContractTest {

    @Test
    @DisplayName("is final (non-extensible)")
    void isFinal() {
        assertThat(Modifier.isFinal(ResponseCookie.class.getModifiers())).isTrue();
    }

    @Test
    @DisplayName("defaults to HttpOnly + Secure + SameSite=Lax")
    void defaultsAreSecure() {
        ResponseCookie cookie = ResponseCookie.builder("session", "abc").build();

        assertThat(cookie.name()).isEqualTo("session");
        assertThat(cookie.value()).isEqualTo("abc");
        assertThat(cookie.httpOnly()).isTrue();
        assertThat(cookie.secure()).isTrue();
        assertThat(cookie.sameSite()).isEqualTo(SameSite.LAX);
    }

    @Test
    @DisplayName("each attribute can be explicitly relaxed")
    void attributesCanBeRelaxed() {
        ResponseCookie cookie =
                ResponseCookie.builder("session", "abc")
                        .httpOnly(false)
                        .secure(false)
                        .sameSite(SameSite.NONE)
                        .build();

        assertThat(cookie.httpOnly()).isFalse();
        assertThat(cookie.secure()).isFalse();
        assertThat(cookie.sameSite()).isEqualTo(SameSite.NONE);
    }

    @Test
    @DisplayName("builder(...) rejects a null name or value")
    @SuppressWarnings(
            "DataFlowIssue") // intentional null to a @NotNull parameter, asserting fail-fast
    // rejection
    void builderRejectsNulls() {
        assertThatThrownBy(() -> ResponseCookie.builder(null, "v"))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> ResponseCookie.builder("n", null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("sameSite(...) rejects null")
    @SuppressWarnings(
            "DataFlowIssue") // intentional null to a @NotNull parameter, asserting fail-fast
    // rejection
    void sameSiteRejectsNull() {
        var builder = ResponseCookie.builder("session", "abc");

        assertThatThrownBy(() -> builder.sameSite(null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("path and maxAge are absent by default (WEB-RESPONSE-14, WEB-RESPONSE-15)")
    void pathAndMaxAgeAbsentByDefault() {
        ResponseCookie cookie = ResponseCookie.builder("session", "abc").build();

        assertThat(cookie.path()).isNull();
        assertThat(cookie.maxAge()).isNull();
    }

    @Test
    @DisplayName("path is stored verbatim without validation (WEB-RESPONSE-14)")
    void pathRoundTripsVerbatim() {
        assertThat(ResponseCookie.builder("n", "v").path("/auth").build().path())
                .isEqualTo("/auth");
        assertThat(ResponseCookie.builder("n", "v").path("/a b;c").build().path())
                .isEqualTo("/a b;c");
    }

    @Test
    @DisplayName("path(...) rejects null (WEB-RESPONSE-14)")
    @SuppressWarnings(
            "DataFlowIssue") // intentional null to a @NotNull parameter, asserting fail-fast
    // rejection
    void pathRejectsNull() {
        var builder = ResponseCookie.builder("n", "v");

        assertThatThrownBy(() -> builder.path(null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("maxAge round-trips and Duration.ZERO is accepted (WEB-RESPONSE-15)")
    void maxAgeRoundTripsAndZeroAccepted() {
        assertThat(ResponseCookie.builder("n", "v").maxAge(Duration.ofDays(7)).build().maxAge())
                .isEqualTo(Duration.ofDays(7));
        assertThat(ResponseCookie.builder("n", "v").maxAge(Duration.ZERO).build().maxAge())
                .isEqualTo(Duration.ZERO);
    }

    @Test
    @DisplayName("maxAge(...) rejects a negative duration at the call (WEB-RESPONSE-15)")
    void maxAgeRejectsNegative() {
        var builder = ResponseCookie.builder("n", "v");

        assertThatThrownBy(() -> builder.maxAge(Duration.ofSeconds(-1)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("maxAge(...) rejects a fractional-second duration at the call (WEB-RESPONSE-15)")
    void maxAgeRejectsFractionalSeconds() {
        var builder = ResponseCookie.builder("n", "v");

        assertThatThrownBy(() -> builder.maxAge(Duration.ofMillis(500)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> builder.maxAge(Duration.ofSeconds(5, 1)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("maxAge(...) rejects null (WEB-RESPONSE-15)")
    @SuppressWarnings(
            "DataFlowIssue") // intentional null to a @NotNull parameter, asserting fail-fast
    // rejection
    void maxAgeRejectsNull() {
        var builder = ResponseCookie.builder("n", "v");

        assertThatThrownBy(() -> builder.maxAge(null)).isInstanceOf(NullPointerException.class);
    }
}
