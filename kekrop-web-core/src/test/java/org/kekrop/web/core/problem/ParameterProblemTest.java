package org.kekrop.web.core.problem;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.web.KekropBadRequestException;
import org.kekrop.web.KekropViolation;
import org.kekrop.web.ParameterSource;
import org.kekrop.web.core.json.KekropJson;
import org.kekrop.web.core.json.KekropJsonParseException;
import org.kekrop.web.core.parse.KekropMissingValueException;
import org.kekrop.web.core.parse.KekropValueParseException;
import org.kekrop.web.core.parse.ValueParsers;

/**
 * The {@code INVALID_PARAMETER} primitives: serialization of the new
 * {@code in}/{@code allowed} members, the unchanged old shape, and the problem factory.
 *
 * <p>Pins {@code WEB-CORE-PROBLEM-10}, {@code WEB-CORE-JSON-3}.
 *
 * <p>Pins {@code WEB-CORE-PROBLEM-8}, {@code WEB-CORE-PROBLEM-9}, {@code WEB-CORE-PROBLEM-11}.
 */
@DisplayName("ParameterProblem and the in/allowed serialization")
class ParameterProblemTest {

    enum Status {
        ACTIVE,
        BLOCKED,
        DELETED
    }

    @Test
    @DisplayName("an entry with in and allowed serializes both, lowercase in")
    void serializesInAndAllowed() {
        ProblemDetails problem =
                ParameterProblem.invalidParameter(
                        List.of(
                                KekropViolation.of(
                                        "UNKNOWN_VALUE",
                                        "status",
                                        ParameterSource.QUERY,
                                        List.of("ACTIVE", "BLOCKED"))));

        assertThat(KekropJson.writeValueAsString(problem))
                .contains(
                        "\"errors\":[{\"code\":\"UNKNOWN_VALUE\",\"field\":\"status\",\"in\":\"query\","
                                + "\"allowed\":[\"ACTIVE\",\"BLOCKED\"]}]");
    }

    @Test
    @DisplayName("absent in/allowed are omitted — the old body stays byte-for-byte identical")
    void oldShapeIsUnchanged() {
        ProblemDetails problem =
                ProblemDetails.of(
                        422,
                        "Unprocessable Entity",
                        "d",
                        "INVALID_QUERY",
                        List.of(
                                KekropViolation.of("OUT_OF_RANGE", "page"),
                                KekropViolation.of("X")));

        assertThat(KekropJson.writeValueAsString(problem))
                .isEqualTo(
                        "{\"status\":422,\"title\":\"Unprocessable Entity\",\"detail\":\"d\",\"code\":\"INVALID_QUERY\","
                                + "\"errors\":[{\"code\":\"OUT_OF_RANGE\",\"field\":\"page\"},{\"code\":\"X\"}]}");
    }

    @Test
    @DisplayName("an entry with only in omits allowed")
    void onlyInOmitsAllowed() {
        ProblemDetails problem =
                ParameterProblem.invalidParameter(
                        List.of(ParameterProblem.required("token", ParameterSource.HEADER)));

        assertThat(KekropJson.writeValueAsString(problem))
                .contains(
                        "\"errors\":[{\"code\":\"REQUIRED\",\"field\":\"token\",\"in\":\"header\"}]")
                .doesNotContain("allowed");
    }

    @Test
    @DisplayName("in/allowed round-trip through JSON")
    void roundTrips() {
        ProblemDetails problem =
                ParameterProblem.invalidParameter(
                        List.of(
                                KekropViolation.of(
                                        "UNKNOWN_VALUE",
                                        "status",
                                        ParameterSource.COOKIE,
                                        List.of("A", "B")),
                                KekropViolation.of("OUT_OF_RANGE", "page")));

        ProblemDetails back =
                KekropJson.readValue(KekropJson.writeValueAsString(problem), ProblemDetails.class);

        assertThat(back).isEqualTo(problem);
    }

    private static String bodyWithIn(String inLiteral) {
        return "{\"status\":422,\"title\":\"t\",\"detail\":\"d\",\"code\":\"INVALID_PARAMETER\","
                + "\"errors\":[{\"code\":\"REQUIRED\",\"field\":\"f\",\"in\":"
                + inLiteral
                + "}]}";
    }

    @Test
    @DisplayName("an unknown or non-string in is rejected as KekropJsonParseException")
    void unknownInIsRejected() {
        assertThatThrownBy(() -> KekropJson.readValue(bodyWithIn("\"path\""), ProblemDetails.class))
                .isInstanceOf(KekropJsonParseException.class);
        assertThatThrownBy(
                        () -> KekropJson.readValue(bodyWithIn("\"QUERY\""), ProblemDetails.class))
                .isInstanceOf(KekropJsonParseException.class);
        assertThatThrownBy(() -> KekropJson.readValue(bodyWithIn("5"), ProblemDetails.class))
                .isInstanceOf(KekropJsonParseException.class);
    }

    @Test
    @DisplayName("an explicit null in reads back as an absent source")
    void nullInReadsAsAbsent() {
        ProblemDetails back = KekropJson.readValue(bodyWithIn("null"), ProblemDetails.class);

        assertThat(back.errors()).containsExactly(KekropViolation.of("REQUIRED", "f"));
    }

    @Test
    @DisplayName(
            "invalidParameter builds the 422 INVALID_PARAMETER problem with every violation in order")
    void invalidParameterShape() {
        KekropViolation first = ParameterProblem.required("a", ParameterSource.QUERY);
        KekropViolation second = ParameterProblem.outOfRange("size", ParameterSource.QUERY);

        ProblemDetails problem = ParameterProblem.invalidParameter(List.of(first, second));

        assertThat(problem.status()).isEqualTo(422);
        assertThat(problem.title()).isEqualTo("Unprocessable Entity");
        assertThat(problem.code()).isEqualTo("INVALID_PARAMETER");
        assertThat(problem.detail()).isEqualTo(ParameterProblem.DETAIL);
        assertThat(problem.errors()).containsExactly(first, second);
    }

    @Test
    @DisplayName("invalidParameter rejects an empty list")
    void invalidParameterRejectsEmpty() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> ParameterProblem.invalidParameter(List.of()));
    }

    @Test
    @DisplayName("the violation codes are the contract's five names")
    void codes() {
        assertThat(ParameterProblem.VIOLATION_CODE_REQUIRED).isEqualTo("REQUIRED");
        assertThat(ParameterProblem.VIOLATION_CODE_INVALID_VALUE).isEqualTo("INVALID_VALUE");
        assertThat(ParameterProblem.VIOLATION_CODE_UNKNOWN_VALUE).isEqualTo("UNKNOWN_VALUE");
        assertThat(ParameterProblem.VIOLATION_CODE_OUT_OF_RANGE).isEqualTo("OUT_OF_RANGE");
        assertThat(ParameterProblem.VIOLATION_CODE_UNKNOWN_MEMBER).isEqualTo("UNKNOWN_MEMBER");
    }

    @Test
    @DisplayName(
            "an enum parse failure becomes UNKNOWN_VALUE listing the constants in declaration order")
    void unknownEnumViolation() {
        KekropValueParseException failure =
                catchThrowableOfType(
                        KekropValueParseException.class,
                        () -> ValueParsers.parseEnum("status", "abc", Status.class));

        KekropViolation violation =
                ParameterProblem.fromParseFailure(failure, ParameterSource.QUERY);

        assertThat(violation)
                .isEqualTo(
                        KekropViolation.of(
                                "UNKNOWN_VALUE",
                                "status",
                                ParameterSource.QUERY,
                                List.of("ACTIVE", "BLOCKED", "DELETED")));
    }

    @Test
    @DisplayName("a numeric parse failure becomes INVALID_VALUE with no allowed values")
    void invalidNumericViolation() {
        KekropValueParseException failure =
                catchThrowableOfType(
                        KekropValueParseException.class, () -> ValueParsers.parseInt("n", "x"));

        KekropViolation violation =
                ParameterProblem.fromParseFailure(failure, ParameterSource.HEADER);

        assertThat(violation)
                .isEqualTo(KekropViolation.of("INVALID_VALUE", "n", ParameterSource.HEADER));
    }

    @Test
    @DisplayName(
            "fromBindingFailure: a missing value becomes REQUIRED under the given source's wire name")
    void bindingFailureRequired() {
        KekropViolation violation =
                ParameterProblem.fromBindingFailure(
                        new KekropMissingValueException("token", "header"), "header");

        assertThat(violation)
                .isEqualTo(KekropViolation.of("REQUIRED", "token", ParameterSource.HEADER));
    }

    @Test
    @DisplayName(
            "fromBindingFailure: parse failures keep their reason, and an enum keeps its allowed values")
    void bindingFailureParse() {
        KekropValueParseException unknown =
                catchThrowableOfType(
                        KekropValueParseException.class,
                        () -> ValueParsers.parseEnum("status", "abc", Status.class));
        KekropValueParseException invalid =
                catchThrowableOfType(
                        KekropValueParseException.class, () -> ValueParsers.parseInt("n", "x"));

        assertThat(ParameterProblem.fromBindingFailure(unknown, "query"))
                .isEqualTo(
                        KekropViolation.of(
                                "UNKNOWN_VALUE",
                                "status",
                                ParameterSource.QUERY,
                                List.of("ACTIVE", "BLOCKED", "DELETED")));
        assertThat(ParameterProblem.fromBindingFailure(invalid, "cookie"))
                .isEqualTo(KekropViolation.of("INVALID_VALUE", "n", ParameterSource.COOKIE));
    }

    @Test
    @DisplayName("fromBindingFailure: a null source (a path group) yields an entry with no in")
    void bindingFailureWithoutSource() {
        KekropValueParseException invalid =
                catchThrowableOfType(
                        KekropValueParseException.class, () -> ValueParsers.parseInt("id", "x"));

        assertThat(ParameterProblem.fromBindingFailure(invalid, null))
                .isEqualTo(KekropViolation.of("INVALID_VALUE", "id"));
    }

    @Test
    @DisplayName(
            "fromBindingFailure: an unknown source name and a foreign bad-request are refused, not converted")
    void bindingFailureRefusals() {
        KekropMissingValueException missing = new KekropMissingValueException("a", "query");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> ParameterProblem.fromBindingFailure(missing, "path"));

        KekropBadRequestException foreign = new KekropBadRequestException("domain failure");
        assertThatThrownBy(() -> ParameterProblem.fromBindingFailure(foreign, "query"))
                .isSameAs(foreign);
    }

    @Test
    @DisplayName("unresolvablePath is the router's own 404 problem")
    void unresolvablePathIsTheStandardNotFound() {
        ProblemDetails problem = ParameterProblem.unresolvablePath("/items/abc");

        assertThat(problem).isEqualTo(ProblemDetails.notFound("No route matches '/items/abc'."));
        assertThat(problem.status()).isEqualTo(404);
        assertThat(problem.code()).isEqualTo("NOT_FOUND");
        assertThat(problem.errors()).isEmpty();
    }

    @Test
    @DisplayName(
            "KekropMissingValueException keeps the earlier message and stays a plain bad request")
    void missingValueException() {
        KekropMissingValueException e = new KekropMissingValueException("size", "query");

        assertThat(e)
                .hasMessage("Missing required query parameter 'size'")
                .isInstanceOf(KekropBadRequestException.class);
        assertThat(e.parameterName()).isEqualTo("size");
    }

    @Test
    @DisplayName("every source reads back from its lower-case wire name")
    void everySourceReadsBack() {
        for (ParameterSource source : ParameterSource.values()) {
            ProblemDetails back =
                    KekropJson.readValue(
                            bodyWithIn("\"" + source.wireName() + "\""), ProblemDetails.class);

            assertThat(back.errors()).containsExactly(KekropViolation.of("REQUIRED", "f", source));
        }
    }

    @Test
    @DisplayName("the constants, the fixed detail and the shared out-of-range code")
    void constants() {
        assertThat(ParameterProblem.CODE_INVALID_PARAMETER).isEqualTo("INVALID_PARAMETER");
        assertThat(ParameterProblem.DETAIL)
                .isEqualTo("One or more request parameters are missing or invalid.");
        assertThat(ParameterProblem.VIOLATION_CODE_OUT_OF_RANGE)
                .isSameAs(PageQueryValidator.VIOLATION_CODE_OUT_OF_RANGE);
    }

    @Test
    @DisplayName("required and outOfRange build the violation with the field and a non-null source")
    @SuppressWarnings("DataFlowIssue")
    void violationBuilders() {
        assertThat(ParameterProblem.required("a", ParameterSource.QUERY))
                .isEqualTo(KekropViolation.of("REQUIRED", "a", ParameterSource.QUERY));
        assertThat(ParameterProblem.outOfRange("size", ParameterSource.HEADER))
                .isEqualTo(KekropViolation.of("OUT_OF_RANGE", "size", ParameterSource.HEADER));
        assertThatThrownBy(() -> ParameterProblem.required("a", null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> ParameterProblem.outOfRange("a", null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("fromParseFailure rejects a null failure or a null source")
    @SuppressWarnings("DataFlowIssue")
    void fromParseFailureRejectsNulls() {
        KekropValueParseException failure = new KekropValueParseException("n", "int", "x");

        assertThatThrownBy(() -> ParameterProblem.fromParseFailure(null, ParameterSource.QUERY))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> ParameterProblem.fromParseFailure(failure, null))
                .isInstanceOf(NullPointerException.class);
    }
}
