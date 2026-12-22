package org.kekrop.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import java.io.IOException;
import java.io.InputStream;
import java.io.Serial;
import java.io.UncheckedIOException;
import java.lang.annotation.RetentionPolicy;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Bucket-A contract oracle for {@link KekropWebException} and the six ready-made exceptions it roots
 * ({@code WEB-ERROR-11}): each carries
 * its own {@link StatusCode @StatusCode} and {@link ErrorCode @ErrorCode}, extends the common unchecked
 * base, and offers the ordinary message/message+cause constructor pair with an empty {@code errors()}
 * by default — {@link KekropTooManyRequestsException} alone widens that pair with a mandatory
 * {@code retryAfter} argument and a header the pair itself attaches (see {@link
 * #eachOffersMessageAndCauseConstructors()}), never weakening the contract for the other five.
 *
 * <p><b>Presence, not value.</b> {@code @StatusCode}/{@code @ErrorCode} are {@link
 * RetentionPolicy#CLASS}-retained (by design — the runtime never reads them, {@code kekrop-web-handler}
 * does), so a plain-{@code String} substring search over the raw {@code .class} bytes (the same
 * technique {@code kekrop-database}'s {@code TableSuperclassContractTest} uses for its own {@code
 * @KekropTrigger} check) can confirm each annotation's <em>presence</em> on each class, but not the
 * specific value it carries — an annotation member's literal value sits in the constant pool as raw
 * binary, not as a matchable text pattern. Confirming each class's own mapped status/code <em>value</em>
 * needs a real bytecode reader (ASM's {@code AnnotationProbe}), which is {@code kekrop-web-handler}'s
 * own dependency, not this module's — that end-to-end check belongs to its build-time test suite.
 *
 * <p>Pins {@code WEB-ERROR-6}.
 */
@DisplayName("KekropWebException and the ready-made exceptions, shared contract")
class ReadyMadeExceptionsContractTest {

    /**
     * The {@code @StatusCode} type's own JVM descriptor, matched against raw {@code .class} bytes —
     * see the class-level documentation for why.
     */
    private static final String STATUS_CODE_DESCRIPTOR = "Lorg/kekrop/web/StatusCode;";

    /**
     * The {@code @ErrorCode} type's own JVM descriptor, matched against raw {@code .class} bytes — see
     * the class-level documentation for why.
     */
    private static final String ERROR_CODE_DESCRIPTOR = "Lorg/kekrop/web/ErrorCode;";

    private static final List<Class<? extends KekropWebException>> READY_MADE =
            List.of(
                    KekropNotFoundException.class,
                    KekropBadRequestException.class,
                    KekropUnauthorizedException.class,
                    KekropForbiddenException.class,
                    KekropConflictException.class,
                    KekropTooManyRequestsException.class);

    /**
     * {@link KekropTooManyRequestsException}'s own {@code retryAfter} constructor argument is mandatory
     * and must be strictly positive; used wherever the generic contract oracle below needs a message-only
     * instance of it.
     */
    private static final int RETRY_AFTER_SECONDS = 30;

    @Test
    @DisplayName(
            "KekropWebException is an abstract unchecked exception with no @StatusCode of its own")
    void baseIsAbstractAndUnmapped() {
        assertThat(Modifier.isAbstract(KekropWebException.class.getModifiers())).isTrue();
        assertThat(RuntimeException.class).isAssignableFrom(KekropWebException.class);
        assertThat(readRawClassBytes(KekropWebException.class))
                .as("KekropWebException must not carry @StatusCode of its own")
                .doesNotContain(STATUS_CODE_DESCRIPTOR);
    }

    @Test
    @DisplayName("each ready-made exception extends KekropWebException and carries @StatusCode")
    void eachExtendsBaseAndCarriesStatusCode() {
        for (Class<? extends KekropWebException> exceptionClass : READY_MADE) {
            assertThat(KekropWebException.class)
                    .as("%s superclass", exceptionClass.getSimpleName())
                    .isAssignableFrom(exceptionClass);
            assertThat(readRawClassBytes(exceptionClass))
                    .as("@StatusCode on %s", exceptionClass.getSimpleName())
                    .contains(STATUS_CODE_DESCRIPTOR);
        }
    }

    @Test
    @DisplayName("each ready-made exception carries @ErrorCode")
    void eachCarriesErrorCode() {
        for (Class<? extends KekropWebException> exceptionClass : READY_MADE) {
            assertThat(readRawClassBytes(exceptionClass))
                    .as("@ErrorCode on %s", exceptionClass.getSimpleName())
                    .contains(ERROR_CODE_DESCRIPTOR);
        }
    }

    @Test
    @DisplayName("each ready-made exception defaults errors() to an empty, immutable list")
    void eachDefaultsToEmptyErrors() {
        for (Class<? extends KekropWebException> exceptionClass : READY_MADE) {
            KekropWebException instance = newInstance(exceptionClass, "message");
            assertThat(instance.errors())
                    .as("%s errors()", exceptionClass.getSimpleName())
                    .isEmpty();
            assertThatExceptionOfType(UnsupportedOperationException.class)
                    .as("%s errors() must be immutable", exceptionClass.getSimpleName())
                    .isThrownBy(() -> instance.errors().add(KekropViolation.of("X")));
        }
    }

    private static KekropWebException newInstance(
            Class<? extends KekropWebException> exceptionClass, String message) {
        try {
            // KekropTooManyRequestsException alone has no message-only constructor -- retryAfter is
            // mandatory (see the class-level Javadoc) -- so it needs its own reflective lookup
            // here.
            if (exceptionClass == KekropTooManyRequestsException.class) {
                return exceptionClass
                        .getConstructor(String.class, int.class)
                        .newInstance(message, RETRY_AFTER_SECONDS);
            }
            return exceptionClass.getConstructor(String.class).newInstance(message);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(
                    "Could not construct " + exceptionClass.getSimpleName(), e);
        }
    }

    @Test
    @DisplayName("the message+errors constructor exposes a defensive copy through errors()")
    @SuppressWarnings("DataFlowIssue") // the point of the second assertion IS that mutating the
    // immutable errors() view throws — not an accidental modification
    void messageAndErrorsConstructorCopiesDefensively() {
        List<KekropViolation> source = new ArrayList<>();
        source.add(KekropViolation.of("TOO_SHORT", "password"));

        TestException instance = new TestException("invalid", source);
        source.add(KekropViolation.of("COMMON", "password"));

        assertThat(instance.errors()).containsExactly(KekropViolation.of("TOO_SHORT", "password"));
        assertThatExceptionOfType(UnsupportedOperationException.class)
                .isThrownBy(() -> instance.errors().add(KekropViolation.of("X")));
    }

    /**
     * A minimal, test-only concrete subclass — {@link KekropWebException} is abstract and carries no
     * {@code @StatusCode}/{@code @ErrorCode} of its own, so exercising its message+errors constructor
     * directly needs some concrete subclass; this one is not part of the module's public surface.
     */
    private static final class TestException extends KekropWebException {

        @Serial private static final long serialVersionUID = 1L;

        TestException(String message, List<KekropViolation> errors) {
            super(message, errors);
        }
    }

    @Test
    @DisplayName("each ready-made exception offers a message and a message+cause constructor")
    void eachOffersMessageAndCauseConstructors() {
        Throwable cause = new IllegalStateException("root cause");

        KekropNotFoundException notFound = new KekropNotFoundException("no such widget");
        assertThat(notFound.getMessage()).isEqualTo("no such widget");
        assertThat(notFound.getCause()).isNull();

        KekropBadRequestException badRequest = new KekropBadRequestException("bad input", cause);
        assertThat(badRequest.getMessage()).isEqualTo("bad input");
        assertThat(badRequest.getCause()).isSameAs(cause);

        KekropUnauthorizedException unauthorized = new KekropUnauthorizedException("no identity");
        assertThat(unauthorized.getMessage()).isEqualTo("no identity");

        KekropForbiddenException forbidden = new KekropForbiddenException("not allowed");
        assertThat(forbidden.getMessage()).isEqualTo("not allowed");

        KekropConflictException conflict = new KekropConflictException("already exists");
        assertThat(conflict.getMessage()).isEqualTo("already exists");

        // KekropTooManyRequestsException widens the pair with a mandatory retryAfter argument and a
        // pre-attached Retry-After header -- verified here rather than weakened away.
        KekropTooManyRequestsException tooManyRequests =
                new KekropTooManyRequestsException("slow down", RETRY_AFTER_SECONDS);
        assertThat(tooManyRequests.getMessage()).isEqualTo("slow down");
        assertThat(tooManyRequests.getCause()).isNull();
        assertThat(tooManyRequests.headers())
                .containsEntry("Retry-After", List.of(Integer.toString(RETRY_AFTER_SECONDS)));

        KekropTooManyRequestsException tooManyRequestsWithCause =
                new KekropTooManyRequestsException("slow down", cause, RETRY_AFTER_SECONDS);
        assertThat(tooManyRequestsWithCause.getMessage()).isEqualTo("slow down");
        assertThat(tooManyRequestsWithCause.getCause()).isSameAs(cause);
        assertThat(tooManyRequestsWithCause.headers())
                .containsEntry("Retry-After", List.of(Integer.toString(RETRY_AFTER_SECONDS)));
    }

    /**
     * Reads a class's own compiled {@code .class} bytes off the test classpath, decoded as ISO-8859-1
     * (a lossless byte-to-char mapping, since the search target is pure ASCII) so the result can be
     * searched with a plain {@code String} substring check. Used only to probe for a
     * {@link RetentionPolicy#CLASS}-retained annotation's presence, which reflection cannot see.
     */
    private static String readRawClassBytes(Class<?> type) {
        String resourceName = type.getSimpleName() + ".class";
        try (InputStream in = type.getResourceAsStream(resourceName)) {
            if (in == null) {
                throw new IllegalStateException(
                        "Could not locate class-file resource: " + resourceName);
            }
            return new String(in.readAllBytes(), StandardCharsets.ISO_8859_1);
        } catch (IOException e) {
            throw new UncheckedIOException(
                    "Failed to read class-file resource: " + resourceName, e);
        }
    }

    /** A concrete subclass with the two protected single-source constructors of the base. */
    private static final class PlainException extends KekropWebException {

        @Serial private static final long serialVersionUID = 1L;

        PlainException(String message) {
            super(message);
        }

        PlainException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    @Test
    @DisplayName(
            "KekropWebException declares exactly the three protected constructors and neither annotation")
    void baseDeclaresThreeProtectedConstructorsAndNoMapping() {
        assertThat(KekropWebException.class.getDeclaredConstructors())
                .extracting(c -> List.of(c.getParameterTypes()))
                .containsExactlyInAnyOrder(
                        List.of(String.class),
                        List.of(String.class, Throwable.class),
                        List.of(String.class, List.class));
        for (var constructor : KekropWebException.class.getDeclaredConstructors()) {
            assertThat(Modifier.isProtected(constructor.getModifiers()))
                    .as("protected: %s", constructor)
                    .isTrue();
        }
        assertThat(
                        ClassFileAnnotations.find(
                                ClassFileAnnotations.onType(KekropWebException.class),
                                StatusCode.class))
                .isNull();
        assertThat(
                        ClassFileAnnotations.find(
                                ClassFileAnnotations.onType(KekropWebException.class),
                                ErrorCode.class))
                .isNull();
    }

    @Test
    @DisplayName("the message and message+cause constructors leave errors() empty and immutable")
    void singleSourceConstructorsLeaveErrorsEmptyAndImmutable() {
        Throwable cause = new IllegalStateException("root cause");

        PlainException withMessage = new PlainException("m");
        PlainException withCause = new PlainException("m", cause);

        assertThat(withMessage.errors()).isEmpty();
        assertThat(withCause.errors()).isEmpty();
        assertThat(withCause.getCause()).isSameAs(cause);
        assertThat(withMessage.errors()).isUnmodifiable();
    }
}
