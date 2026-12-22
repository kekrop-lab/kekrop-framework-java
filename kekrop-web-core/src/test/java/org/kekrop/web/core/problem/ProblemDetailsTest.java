package org.kekrop.web.core.problem;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.kekrop.web.KekropViolation;
import org.kekrop.web.core.json.KekropJson;

/**
 * Oracle for {@link ProblemDetails}: the RFC 7807 shape this framework produces for every error
 * ({@code WEB-CORE-PROBLEM-5}) — {@code status}/{@code title}/
 * {@code detail} plus this framework's own RFC 9457 §3.2 extension members, {@code code} and
 * {@code errors} — and every standard factory this module names
 * (400/404/405/415/500), each carrying its own fixed {@code code}.
 *
 * <p>Pins {@code WEB-CORE-PROBLEM-1}, {@code WEB-CORE-PROBLEM-2}, {@code WEB-CORE-PROBLEM-3},
 * {@code WEB-CORE-PROBLEM-18}.
 */
class ProblemDetailsTest {

    @Test
    void serializesWithExactlyTheRfc7807FieldNamesPlusCode() {
        ProblemDetails problem =
                ProblemDetails.of(
                        400, "Bad Request", "Parameter 'page' is invalid.", "OUT_OF_RANGE");

        String json = KekropJson.writeValueAsString(problem);

        assertThat(json).contains("\"status\":400");
        assertThat(json).contains("\"title\":\"Bad Request\"");
        assertThat(json).contains("\"detail\":\"Parameter 'page' is invalid.\"");
        assertThat(json).contains("\"code\":\"OUT_OF_RANGE\"");
    }

    @Test
    void errorsIsOmittedFromTheSerializedBodyWhenEmpty() {
        ProblemDetails problem = ProblemDetails.of(400, "Bad Request", "bad value", "OUT_OF_RANGE");

        String json = KekropJson.writeValueAsString(problem);

        assertThat(json).doesNotContain("\"errors\"");
    }

    @Test
    void errorsIsPresentInOrderWhenNotEmpty() {
        KekropViolation tooShort = KekropViolation.of("TOO_SHORT", "password");
        KekropViolation common = KekropViolation.of("COMMON", "password");
        ProblemDetails problem =
                ProblemDetails.of(
                        422,
                        "Unprocessable Content",
                        "Password rejected.",
                        "PASSWORD_REJECTED",
                        List.of(tooShort, common));

        assertThat(problem.errors()).containsExactly(tooShort, common);
        String json = KekropJson.writeValueAsString(problem);
        assertThat(json)
                .contains(
                        "\"errors\":[{\"code\":\"TOO_SHORT\",\"field\":\"password\"},"
                                + "{\"code\":\"COMMON\",\"field\":\"password\"}]");
    }

    @Test
    void fieldIsOmittedFromAViolationWhenNull() {
        ProblemDetails problem =
                ProblemDetails.of(
                        422,
                        "Unprocessable Content",
                        "rejected",
                        "REJECTED",
                        List.of(KekropViolation.of("NOT_ATTRIBUTABLE")));

        String json = KekropJson.writeValueAsString(problem);

        assertThat(json).contains("\"errors\":[{\"code\":\"NOT_ATTRIBUTABLE\"}]");
    }

    @Test
    void errorsDefaultsToAnEmptyListWhenNotSupplied() {
        ProblemDetails problem = ProblemDetails.of(400, "Bad Request", "bad value", "OUT_OF_RANGE");

        assertThat(problem.errors()).isEmpty();
    }

    @Test
    void badRequestFactoryProducesA400WithTheFixedMalformedRequestCode() {
        ProblemDetails problem = ProblemDetails.badRequest("bad value");

        assertThat(problem.status()).isEqualTo(400);
        assertThat(problem.title()).isEqualTo("Bad Request");
        assertThat(problem.detail()).isEqualTo("bad value");
        assertThat(problem.code()).isEqualTo("MALFORMED_REQUEST");
        assertThat(problem.errors()).isEmpty();
    }

    @Test
    void notFoundFactoryProducesA404WithTheFixedNotFoundCode() {
        ProblemDetails problem = ProblemDetails.notFound("no such resource");

        assertThat(problem.status()).isEqualTo(404);
        assertThat(problem.code()).isEqualTo("NOT_FOUND");
    }

    @Test
    void methodNotAllowedFactoryProducesA405WithTheFixedMethodNotAllowedCode() {
        ProblemDetails problem = ProblemDetails.methodNotAllowed("only GET is allowed here");

        assertThat(problem.status()).isEqualTo(405);
        assertThat(problem.code()).isEqualTo("METHOD_NOT_ALLOWED");
    }

    @Test
    void unsupportedMediaTypeFactoryProducesA415WithTheFixedUnsupportedMediaTypeCode() {
        ProblemDetails problem = ProblemDetails.unsupportedMediaType("expected application/json");

        assertThat(problem.status()).isEqualTo(415);
        assertThat(problem.code()).isEqualTo("UNSUPPORTED_MEDIA_TYPE");
    }

    @Test
    void
            internalServerErrorFactoryProducesA500WithAFixedGenericDetailAndTheFixedInternalErrorCode() {
        ProblemDetails problem = ProblemDetails.internalServerError();

        assertThat(problem.status()).isEqualTo(500);
        assertThat(problem.title()).isEqualTo("Internal Server Error");
        assertThat(problem.detail()).isEqualTo(ProblemDetails.GENERIC_INTERNAL_SERVER_ERROR_DETAIL);
        assertThat(problem.code()).isEqualTo("INTERNAL_ERROR");
        assertThat(problem.errors()).isEmpty();
    }

    @Test
    void roundTripsWithAnEmptyViolationList() {
        ProblemDetails problem = ProblemDetails.of(400, "Bad Request", "bad value", "OUT_OF_RANGE");

        String json = KekropJson.writeValueAsString(problem);
        ProblemDetails deserialized = KekropJson.readValue(json, ProblemDetails.class);

        assertThat(deserialized).isEqualTo(problem);
        assertThat(deserialized.errors()).isEmpty();
    }

    @Test
    void roundTripsWithANonEmptyViolationList() {
        ProblemDetails problem =
                ProblemDetails.of(
                        422,
                        "Unprocessable Content",
                        "Password rejected.",
                        "PASSWORD_REJECTED",
                        List.of(
                                KekropViolation.of("TOO_SHORT", "password"),
                                KekropViolation.of("COMMON", "password")));

        String json = KekropJson.writeValueAsString(problem);
        ProblemDetails deserialized = KekropJson.readValue(json, ProblemDetails.class);

        assertThat(deserialized).isEqualTo(problem);
    }

    @Test
    void deserializesWithAnAbsentErrorsFieldAsAnEmptyList() {
        ProblemDetails deserialized =
                KekropJson.readValue(
                        "{\"status\":400,\"title\":\"Bad Request\",\"detail\":\"bad value\",\"code\":\"OUT_OF_RANGE\"}",
                        ProblemDetails.class);

        assertThat(deserialized.errors()).isEmpty();
    }

    @Test
    void deserializesWithAnExplicitNullErrorsFieldAsAnEmptyList() {
        ProblemDetails deserialized =
                KekropJson.readValue(
                        "{\"status\":400,\"title\":\"Bad Request\",\"detail\":\"bad value\",\"code\":\"OUT_OF_RANGE\","
                                + "\"errors\":null}",
                        ProblemDetails.class);

        assertThat(deserialized.errors()).isEmpty();
    }

    @Test
    void rejectsAStatusOutsideTheValidHttpRange() {
        assertThatThrownBy(() -> ProblemDetails.of(99, "Bad", "detail", "CODE"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("99");
        assertThatThrownBy(() -> ProblemDetails.of(600, "Bad", "detail", "CODE"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("600");
    }

    @Test
    void rejectsABlankTitle() {
        assertThatThrownBy(() -> ProblemDetails.of(400, "  ", "detail", "CODE"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("title");
    }

    @Test
    void rejectsABlankDetail() {
        assertThatThrownBy(() -> ProblemDetails.of(400, "Bad Request", " ", "CODE"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("detail");
    }

    @Test
    void rejectsABlankCode() {
        assertThatThrownBy(() -> ProblemDetails.of(400, "Bad Request", "detail", " "))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("code");
    }

    @Test
    void rejectsANullTitle() {
        //noinspection DataFlowIssue - intentional null argument for a fail-fast test
        assertThatThrownBy(() -> ProblemDetails.of(400, null, "detail", "CODE"))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("title");
    }

    @Test
    void rejectsANullDetail() {
        //noinspection DataFlowIssue - intentional null argument for a fail-fast test
        assertThatThrownBy(() -> ProblemDetails.of(400, "Bad Request", null, "CODE"))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("detail");
    }

    @Test
    void rejectsANullCode() {
        //noinspection DataFlowIssue - intentional null argument for a fail-fast test
        assertThatThrownBy(() -> ProblemDetails.of(400, "Bad Request", "detail", null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("code");
    }

    @Test
    void rejectsANullErrorsList() {
        //noinspection DataFlowIssue - intentional null argument for a fail-fast test
        assertThatThrownBy(() -> new ProblemDetails(400, "Bad Request", "detail", "CODE", null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("errors");
    }

    @Test
    void copiesTheErrorsListDefensivelyAndRejectsFurtherMutation() {
        List<KekropViolation> mutable = new ArrayList<>();
        mutable.add(KekropViolation.of("TOO_SHORT", "password"));
        ProblemDetails problem =
                new ProblemDetails(422, "Unprocessable Content", "rejected", "REJECTED", mutable);

        mutable.add(KekropViolation.of("COMMON", "password"));
        assertThat(problem.errors()).containsExactly(KekropViolation.of("TOO_SHORT", "password"));
        assertThatThrownBy(
                        () -> problem.errors().add(KekropViolation.of("EQUALS_LOGIN", "password")))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void theStatusBoundariesOneHundredAndFiveNinetyNineAreAccepted() {
        assertThat(ProblemDetails.of(100, "Continue", "d", "C").status()).isEqualTo(100);
        assertThat(ProblemDetails.of(599, "Custom", "d", "C").status()).isEqualTo(599);
    }

    @Test
    void everyNamedFactoryCarriesItsFixedTitle() {
        assertThat(ProblemDetails.badRequest("d").title()).isEqualTo("Bad Request");
        assertThat(ProblemDetails.notFound("d").title()).isEqualTo("Not Found");
        assertThat(ProblemDetails.methodNotAllowed("d").title()).isEqualTo("Method Not Allowed");
        assertThat(ProblemDetails.unsupportedMediaType("d").title())
                .isEqualTo("Unsupported Media Type");
        assertThat(ProblemDetails.internalServerError().detail())
                .isEqualTo("An unexpected error occurred.");
    }

    @Test
    void theGeneralFactoriesTakeTheCodeFromTheCallerAndNoFactoryDerivesOneFromAStatus() {
        assertThat(ProblemDetails.of(418, "Teapot", "short and stout", "MY_CODE").code())
                .isEqualTo("MY_CODE");
        assertThat(
                        ProblemDetails.of(422, "Unprocessable", "d", "OTHER", java.util.List.of())
                                .code())
                .isEqualTo("OTHER");

        java.util.List<java.lang.reflect.Method> factories =
                java.util.Arrays.stream(ProblemDetails.class.getDeclaredMethods())
                        .filter(m ->
                                java.lang.reflect.Modifier.isPublic(m.getModifiers())
                                        && java.lang.reflect.Modifier.isStatic(m.getModifiers())
                                        && m.getReturnType() == ProblemDetails.class)
                        .toList();

        assertThat(factories)
                .extracting(java.lang.reflect.Method::getName)
                .containsExactlyInAnyOrder(
                        "of",
                        "of",
                        "badRequest",
                        "notFound",
                        "methodNotAllowed",
                        "unsupportedMediaType",
                        "internalServerError");
        for (java.lang.reflect.Method factory : factories) {
            if (factory.getName().equals("of")) {
                assertThat(factory.getParameterTypes())
                        .startsWith(int.class, String.class, String.class, String.class);
            } else {
                assertThat(factory.getParameterTypes()).doesNotContain(int.class);
            }
        }
    }

    // Pins WEB-CORE-PROBLEM-18.
    @Test
    void titleForAListedStatusIsItsReasonPhrase() {
        assertThat(ProblemDetails.titleFor(404)).isEqualTo("Not Found");
    }

    // Pins WEB-CORE-PROBLEM-18.
    @Test
    void titleForAFormerlyUnlistedStandardStatusIsItsReasonPhrase() {
        assertThat(ProblemDetails.titleFor(422)).isEqualTo("Unprocessable Entity");
        assertThat(ProblemDetails.titleFor(429)).isEqualTo("Too Many Requests");
        assertThat(ProblemDetails.titleFor(503)).isEqualTo("Service Unavailable");
    }

    // Pins WEB-CORE-PROBLEM-18.
    @Test
    void titleForANonStandardStatusIsError() {
        assertThat(ProblemDetails.titleFor(499)).isEqualTo("Error");
    }

    // Pins WEB-CORE-PROBLEM-18.
    @Test
    void titleForEveryStatusTheGeneratorsPreviouslyTabulatedIsUnchanged() {
        assertThat(ProblemDetails.titleFor(400)).isEqualTo("Bad Request");
        assertThat(ProblemDetails.titleFor(401)).isEqualTo("Unauthorized");
        assertThat(ProblemDetails.titleFor(403)).isEqualTo("Forbidden");
        assertThat(ProblemDetails.titleFor(404)).isEqualTo("Not Found");
        assertThat(ProblemDetails.titleFor(405)).isEqualTo("Method Not Allowed");
        assertThat(ProblemDetails.titleFor(409)).isEqualTo("Conflict");
        assertThat(ProblemDetails.titleFor(413)).isEqualTo("Payload Too Large");
        assertThat(ProblemDetails.titleFor(415)).isEqualTo("Unsupported Media Type");
        assertThat(ProblemDetails.titleFor(500)).isEqualTo("Internal Server Error");
    }
}
