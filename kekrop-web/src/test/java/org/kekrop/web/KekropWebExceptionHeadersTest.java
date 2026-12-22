package org.kekrop.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import java.io.Serial;
import java.lang.reflect.Modifier;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Bucket-A contract oracle for {@link KekropWebException#header(String, String)}/{@link
 * KekropWebException#headers()} and for the new {@link
 * KekropTooManyRequestsException}: header attachment, its fail-fast validation (CR/LF injection, an
 * invalid header-name token), the append-not-replace multi-value rule, and the default empty
 * {@code headers()} every existing exception keeps.
 *
 * <p>Pins {@code WEB-ERROR-7}, {@code WEB-ERROR-8}, {@code WEB-ERROR-12}.
 */
@DisplayName("KekropWebException response headers, and KekropTooManyRequestsException")
class KekropWebExceptionHeadersTest {

    @Test
    @DisplayName("an exception with no attached header reports an empty headers() map")
    void defaultsToEmptyHeaders() {
        KekropWebException exception = new TestException("no headers here");
        assertThat(exception.headers()).isEmpty();
    }

    @Test
    @DisplayName(
            "header(...) attaches a value, returned back through headers(), and returns this for "
                    + "fluent chaining")
    void headerAttachesAndReturnsSelf() {
        TestException exception = new TestException("message");
        KekropWebException chained = exception.header("X-Retry-Token", "abc123");

        assertThat(chained).isSameAs(exception);
        assertThat(exception.headers())
                .containsExactly(Map.entry("X-Retry-Token", List.of("abc123")));
    }

    @Test
    @DisplayName(
            "a second value under an already-used name APPENDS, mirroring Response#header(...)")
    void repeatedNameAppendsRatherThanReplaces() {
        TestException exception = new TestException("message");
        exception.header("Set-Cookie", "a=1").header("Set-Cookie", "b=2");

        assertThat(exception.headers())
                .containsExactly(Map.entry("Set-Cookie", List.of("a=1", "b=2")));
    }

    @Test
    @DisplayName("headers() is an immutable snapshot — mutating it throws")
    @SuppressWarnings(
            "ThrowableNotThrown") // constructing exception without throwing it IS the point --
    // this test exercises header()/headers() on the instance, never exception-throwing semantics
    void headersIsImmutable() {
        TestException exception = new TestException("message");
        exception.header("X-Foo", "bar");

        assertThatExceptionOfType(UnsupportedOperationException.class)
                .isThrownBy(() -> exception.headers().put("X-Bar", List.of("baz")));
        assertThatExceptionOfType(UnsupportedOperationException.class)
                .isThrownBy(() -> exception.headers().get("X-Foo").add("mutated"));
    }

    @Test
    @DisplayName("a value carrying CR or LF is rejected -- header injection")
    void rejectsCrLfInValue() {
        TestException exception = new TestException("message");

        assertThatExceptionOfType(IllegalArgumentException.class)
                .isThrownBy(() -> exception.header("X-Foo", "bar\r\nSet-Cookie: evil=1"))
                .withMessageContaining("CR or LF");
        assertThatExceptionOfType(IllegalArgumentException.class)
                .isThrownBy(() -> exception.header("X-Foo", "line1\nline2"))
                .withMessageContaining("CR or LF");
        assertThat(exception.headers())
                .as("a rejected attach attempt must not leave a partial header")
                .isEmpty();
    }

    @Test
    @DisplayName("a header name outside the RFC 7230 token grammar is rejected")
    @SuppressWarnings(
            "ThrowableNotThrown") // constructing exception without throwing it IS the point --
    // this test exercises header()'s own validation on the instance, never exception-throwing
    // semantics
    void rejectsInvalidHeaderNameCharacters() {
        TestException exception = new TestException("message");

        assertThatExceptionOfType(IllegalArgumentException.class)
                .isThrownBy(() -> exception.header("X Foo", "bar"))
                .withMessageContaining("not a");
        assertThatExceptionOfType(IllegalArgumentException.class)
                .isThrownBy(() -> exception.header("", "bar"))
                .withMessageContaining("not a");
        assertThatExceptionOfType(IllegalArgumentException.class)
                .isThrownBy(() -> exception.header("X-Foo\r", "bar"))
                .withMessageContaining("not a");
    }

    @Test
    @DisplayName("header(...) rejects a null name or value")
    @SuppressWarnings({"DataFlowIssue", "ThrowableNotThrown"}) // DataFlowIssue: null is passed
    // intentionally to a @NotNull parameter to assert the fail-fast rejection (INFRA-SUPPRESS-9,
    // "fail-fast null-rejection" precedent). ThrowableNotThrown: constructing the exception without
    // throwing it IS the point -- this test exercises header()'s own null-rejection on the
    // instance.
    void rejectsNullArguments() {
        TestException exception = new TestException("message");

        assertThatNullPointerException().isThrownBy(() -> exception.header(null, "value"));
        assertThatNullPointerException().isThrownBy(() -> exception.header("X-Foo", null));
    }

    @Test
    @DisplayName(
            "KekropTooManyRequestsException sets 429 + Retry-After from retryAfter, in seconds")
    void tooManyRequestsSetsRetryAfterHeader() {
        KekropTooManyRequestsException exception =
                new KekropTooManyRequestsException("slow down", 30);

        assertThat(exception.getMessage()).isEqualTo("slow down");
        assertThat(exception.headers()).containsExactly(Map.entry("Retry-After", List.of("30")));
    }

    @Test
    @DisplayName("KekropTooManyRequestsException's message+cause constructor also sets Retry-After")
    void tooManyRequestsMessageCauseConstructorSetsRetryAfterHeader() {
        Throwable cause = new IllegalStateException("upstream throttled");
        KekropTooManyRequestsException exception =
                new KekropTooManyRequestsException("slow down", cause, 5);

        assertThat(exception.getCause()).isSameAs(cause);
        assertThat(exception.headers()).containsExactly(Map.entry("Retry-After", List.of("5")));
    }

    @Test
    @DisplayName("KekropTooManyRequestsException rejects a non-positive retryAfter")
    @SuppressWarnings(
            "ThrowableNotThrown") // constructing the exception to trigger its own constructor
    // validation IS the point of this probe -- a private-helper indirection would only move the
    // same
    // finding onto the helper's own call sites, so this mirrors the sibling never-thrown-by-design
    // tests
    // above instead.
    void tooManyRequestsRejectsNonPositiveRetryAfter() {
        assertThatExceptionOfType(IllegalArgumentException.class)
                .isThrownBy(() -> new KekropTooManyRequestsException("slow down", 0))
                .withMessageContaining("strictly positive");
        assertThatExceptionOfType(IllegalArgumentException.class)
                .isThrownBy(() -> new KekropTooManyRequestsException("slow down", -1))
                .withMessageContaining("strictly positive");
    }

    /**
     * A minimal, test-only concrete subclass — {@link KekropWebException} is abstract, so exercising
     * {@link KekropWebException#header(String, String)}/{@link KekropWebException#headers()} directly
     * needs some concrete subclass; this one is not part of the module's public surface (the identical
     * shape {@code ReadyMadeExceptionsContractTest}'s own {@code TestException} already uses).
     */
    private static final class TestException extends KekropWebException {

        @Serial private static final long serialVersionUID = 1L;

        TestException(String message) {
            super(message);
        }
    }

    @Test
    @DisplayName("header(...) and headers() are final, and names are keyed exactly as given")
    void headerMethodsAreFinalAndNamesAreKeyedAsGiven() throws NoSuchMethodException {
        assertThat(
                        Modifier.isFinal(
                                KekropWebException.class
                                        .getMethod("header", String.class, String.class)
                                        .getModifiers()))
                .isTrue();
        assertThat(Modifier.isFinal(KekropWebException.class.getMethod("headers").getModifiers()))
                .isTrue();

        TestException exception = new TestException("message");
        exception.header("x-trace", "a").header("X-Trace", "b");

        assertThat(exception.headers()).containsOnlyKeys("x-trace", "X-Trace");
        assertThat(exception.headers().get("x-trace")).containsExactly("a");
        assertThat(exception.headers().get("X-Trace")).containsExactly("b");
    }

    @Test
    @DisplayName(
            "a separator in a header name is refused, every RFC 7230 token character is accepted and a "
                    + "refused header is not recorded")
    void tokenGrammarIsEnforcedAtAttachment() {
        TestException exception = new TestException("message");

        for (String separator :
                List.of(":", "(", ")", "/", "@", ",", ";", "=", "[", "]", "{", "}", "\"", "\\")) {
            assertThatExceptionOfType(IllegalArgumentException.class)
                    .as("name containing separator %s", separator)
                    .isThrownBy(() -> exception.header("X" + separator + "Foo", "bar"));
        }
        assertThat(exception.headers()).isEmpty();

        String allTokenCharacters = "AZaz09!#$%&'*+-.^_`|~";
        exception.header(allTokenCharacters, "value");

        assertThat(exception.headers()).containsOnlyKeys(allTokenCharacters);
    }

    @Test
    @DisplayName(
            "KekropTooManyRequestsException is final and maps to 429 with code TOO_MANY_REQUESTS")
    void tooManyRequestsIsFinalAndMapsTo429() {
        List<ClassFileAnnotations.Applied> applied =
                ClassFileAnnotations.onType(KekropTooManyRequestsException.class);

        assertThat(Modifier.isFinal(KekropTooManyRequestsException.class.getModifiers())).isTrue();
        assertThat(ClassFileAnnotations.find(applied, StatusCode.class)).isNotNull();
        assertThat(ClassFileAnnotations.find(applied, StatusCode.class).values())
                .containsOnly(Map.entry("value", 429));
        assertThat(ClassFileAnnotations.find(applied, ErrorCode.class)).isNotNull();
        assertThat(ClassFileAnnotations.find(applied, ErrorCode.class).values())
                .containsOnly(Map.entry("value", "TOO_MANY_REQUESTS"));
        assertThat(KekropTooManyRequestsException.class.getDeclaredConstructors())
                .extracting(c -> List.of(c.getParameterTypes()))
                .containsExactlyInAnyOrder(
                        List.of(String.class, int.class),
                        List.of(String.class, Throwable.class, int.class));
    }
}
