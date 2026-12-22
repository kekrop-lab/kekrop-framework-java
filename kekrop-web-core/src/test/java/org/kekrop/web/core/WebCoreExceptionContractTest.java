package org.kekrop.web.core;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Constructor;
import java.lang.reflect.Modifier;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.web.ErrorCode;
import org.kekrop.web.KekropBadRequestException;
import org.kekrop.web.KekropWebException;
import org.kekrop.web.StatusCode;
import org.kekrop.web.core.document.ApiDocumentMergeException;
import org.kekrop.web.core.json.KekropJsonParseException;
import org.kekrop.web.core.json.KekropJsonWriteException;
import org.kekrop.web.core.multipart.KekropMultipartParseException;
import org.kekrop.web.core.multipart.KekropPayloadTooLargeException;
import org.kekrop.web.core.multipart.KekropUnsupportedMediaTypeException;
import org.kekrop.web.core.parse.KekropMissingValueException;
import org.kekrop.web.core.parse.KekropValueParseException;
import org.kekrop.web.core.route.DuplicatePathVariableException;
import org.kekrop.web.core.route.DuplicateRouteException;
import org.kekrop.web.core.route.DuplicateSocketAddressException;

/**
 * Contract oracle for the exception hierarchy of {@code kekrop-web-core}.
 *
 * <p>Pins {@code WEB-CORE-EXCEPTION-1}, {@code WEB-CORE-EXCEPTION-3}, {@code WEB-CORE-EXCEPTION-4},
 * {@code WEB-CORE-EXCEPTION-5}, {@code WEB-CORE-PARSE-6}.
 *
 * <p>Pins {@code WEB-CORE-PARSE-5}.
 */
@DisplayName("kekrop-web-core exception hierarchy")
class WebCoreExceptionContractTest {

    private static String errorCodeOf(Class<?> type) {
        ClassFiles.Applied applied =
                ClassFiles.find(ClassFiles.annotationsOnType(type), ErrorCode.class);
        return applied == null ? null : (String) applied.values().get("value");
    }

    @Test
    @DisplayName(
            "KekropWebCoreException is a non-final unchecked exception unrelated to KekropWebException")
    void coreExceptionShape() throws NoSuchMethodException {
        assertThat(RuntimeException.class).isAssignableFrom(KekropWebCoreException.class);
        assertThat(KekropWebCoreException.class.getSuperclass()).isEqualTo(RuntimeException.class);
        assertThat(Modifier.isFinal(KekropWebCoreException.class.getModifiers())).isFalse();
        assertThat(KekropWebException.class)
                .matches(base -> !base.isAssignableFrom(KekropWebCoreException.class));
        assertThat(
                        Modifier.isPublic(
                                KekropWebCoreException.class
                                        .getConstructor(String.class)
                                        .getModifiers()))
                .isTrue();
        assertThat(KekropWebCoreException.class.getConstructors()).hasSize(2);
        assertThat(new KekropWebCoreException("m", null).getCause()).isNull();
        assertThat(new KekropWebCoreException("m").getMessage()).isEqualTo("m");
    }

    @Test
    @DisplayName(
            "registration and merge failures extend KekropWebCoreException directly, are final and have no public constructor")
    void registrationAndMergeFailures() {
        for (Class<?> type :
                List.of(
                        DuplicateRouteException.class,
                        DuplicatePathVariableException.class,
                        DuplicateSocketAddressException.class,
                        ApiDocumentMergeException.class)) {
            assertThat(type.getSuperclass())
                    .as("superclass of %s", type.getSimpleName())
                    .isEqualTo(KekropWebCoreException.class);
            assertThat(Modifier.isFinal(type.getModifiers()))
                    .as("final: %s", type.getSimpleName())
                    .isTrue();
            for (Constructor<?> constructor : type.getDeclaredConstructors()) {
                assertThat(
                                Modifier.isPublic(constructor.getModifiers())
                                        || Modifier.isProtected(constructor.getModifiers()))
                        .as("package-private constructor of %s", type.getSimpleName())
                        .isFalse();
                assertThat(Modifier.isPrivate(constructor.getModifiers()))
                        .as("package-private constructor of %s", type.getSimpleName())
                        .isFalse();
            }
            assertThat(KekropWebException.class.isAssignableFrom(type)).isFalse();
        }
    }

    @Test
    @DisplayName(
            "value, JSON and multipart parse failures are final bad requests carrying MALFORMED_REQUEST")
    void parseFailuresCarryMalformedRequest() {
        for (Class<?> type :
                List.of(
                        KekropValueParseException.class,
                        KekropJsonParseException.class,
                        KekropMultipartParseException.class)) {
            assertThat(type.getSuperclass())
                    .as("superclass of %s", type.getSimpleName())
                    .isEqualTo(KekropBadRequestException.class);
            assertThat(Modifier.isFinal(type.getModifiers()))
                    .as("final: %s", type.getSimpleName())
                    .isTrue();
            assertThat(errorCodeOf(type))
                    .as("@ErrorCode of %s", type.getSimpleName())
                    .isEqualTo("MALFORMED_REQUEST");
        }
    }

    @Test
    @DisplayName(
            "KekropMissingValueException is a final bad request with no @ErrorCode of its own and the documented message")
    void missingValueException() {
        assertThat(KekropMissingValueException.class.getSuperclass())
                .isEqualTo(KekropBadRequestException.class);
        assertThat(Modifier.isFinal(KekropMissingValueException.class.getModifiers())).isTrue();
        assertThat(
                        ClassFiles.find(
                                ClassFiles.annotationsOnType(KekropMissingValueException.class),
                                ErrorCode.class))
                .isNull();

        KekropMissingValueException exception = new KekropMissingValueException("token", "header");

        assertThat(exception).hasMessage("Missing required header parameter 'token'");
        assertThat(exception.parameterName()).isEqualTo("token");
    }

    @Test
    @DisplayName(
            "KekropJsonWriteException is a final plain RuntimeException, never a KekropWebException")
    void jsonWriteExceptionFallsThroughTo500() {
        assertThat(KekropJsonWriteException.class.getSuperclass())
                .isEqualTo(RuntimeException.class);
        assertThat(Modifier.isFinal(KekropJsonWriteException.class.getModifiers())).isTrue();
        assertThat(KekropWebException.class)
                .matches(base -> !base.isAssignableFrom(KekropJsonWriteException.class));
        for (Class<?> type : List.of(KekropJsonWriteException.class)) {
            assertThat(ClassFiles.find(ClassFiles.annotationsOnType(type), StatusCode.class))
                    .isNull();
        }
    }

    @Test
    @DisplayName("413 and 415 are final KekropWebExceptions declaring their own status and code")
    void payloadTooLargeAndUnsupportedMediaType() throws NoSuchMethodException {
        Map<Class<? extends KekropWebException>, Object[]> expected =
                Map.of(
                        KekropPayloadTooLargeException.class,
                                new Object[] {413, "CONTENT_TOO_LARGE"},
                        KekropUnsupportedMediaTypeException.class,
                                new Object[] {415, "UNSUPPORTED_MEDIA_TYPE"});

        expected.forEach((type, statusAndCode) -> {
            List<ClassFiles.Applied> applied = ClassFiles.annotationsOnType(type);

            assertThat(Modifier.isFinal(type.getModifiers()))
                    .as("final: %s", type.getSimpleName())
                    .isTrue();
            assertThat(type.getSuperclass()).isEqualTo(KekropWebException.class);
            assertThat(ClassFiles.find(applied, StatusCode.class).values())
                    .containsOnly(Map.entry("value", statusAndCode[0]));
            assertThat(ClassFiles.find(applied, ErrorCode.class).values())
                    .containsOnly(Map.entry("value", statusAndCode[1]));
            assertThat(type.getConstructors())
                    .extracting(c -> List.of(c.getParameterTypes()))
                    .containsExactlyInAnyOrder(
                            List.of(String.class), List.of(String.class, Throwable.class));
        });
    }
}
