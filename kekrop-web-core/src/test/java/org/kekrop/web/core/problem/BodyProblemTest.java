package org.kekrop.web.core.problem;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.web.KekropViolation;
import org.kekrop.web.core.json.KekropJson;

/**
 * The {@code INVALID_BODY} problem: the {@code 422} factory and the serialization of a body violation.
 *
 * <p>Pins {@code WEB-CORE-PROBLEM-19}, {@code WEB-CORE-PROBLEM-20}, {@code WEB-CORE-PROBLEM-6}.
 */
@DisplayName("BodyProblem")
class BodyProblemTest {

    private static KekropViolation missing(String path) {
        return KekropViolation.of(ParameterProblem.VIOLATION_CODE_REQUIRED, path);
    }

    @Test
    @DisplayName("the problem code is INVALID_BODY")
    void codeIsInvalidBody() {
        assertThat(BodyProblem.CODE_INVALID_BODY).isEqualTo("INVALID_BODY");
    }

    @Test
    @DisplayName(
            "invalidBody builds a 422 INVALID_BODY problem with the fixed detail and violations in order")
    void invalidBodyShape() {
        KekropViolation first = missing("name");
        KekropViolation second = missing("address.city");
        KekropViolation third = missing("items.2.name");

        ProblemDetails problem = BodyProblem.invalidBody(List.of(first, second, third));

        assertThat(problem.status()).isEqualTo(422);
        assertThat(problem.title()).isEqualTo(ProblemDetails.titleFor(422));
        assertThat(problem.code()).isEqualTo("INVALID_BODY");
        assertThat(problem.detail()).isEqualTo(BodyProblem.DETAIL).isNotBlank();
        assertThat(problem.errors()).containsExactly(first, second, third);
    }

    @Test
    @DisplayName("the fixed detail carries no per-member information")
    void detailIsFixed() {
        ProblemDetails a = BodyProblem.invalidBody(List.of(missing("a")));
        ProblemDetails b = BodyProblem.invalidBody(List.of(missing("b"), missing("c")));

        assertThat(a.detail()).isEqualTo(b.detail());
    }

    @Test
    @DisplayName("invalidBody rejects an empty list")
    void emptyListIsRefused() {
        assertThatIllegalArgumentException().isThrownBy(() -> BodyProblem.invalidBody(List.of()));
    }

    @Test
    @DisplayName("invalidBody rejects a null list")
    @SuppressWarnings(
            "DataFlowIssue") // intentional null: the test asserts the factory's fail-fast rejection
    void nullListIsRefused() {
        assertThatNullPointerException().isThrownBy(() -> BodyProblem.invalidBody(null));
    }

    @Test
    @DisplayName("a body violation serializes code and field only, with no in and no allowed")
    void serializesCodeAndFieldOnly() {
        ProblemDetails problem =
                BodyProblem.invalidBody(List.of(missing("address.city"), missing("items.2.name")));

        String json = KekropJson.writeValueAsString(problem);

        assertThat(json)
                .contains("\"code\":\"INVALID_BODY\"")
                .contains(
                        "\"errors\":[{\"code\":\"REQUIRED\",\"field\":\"address.city\"},"
                                + "{\"code\":\"REQUIRED\",\"field\":\"items.2.name\"}]")
                .doesNotContain("\"in\"")
                .doesNotContain("allowed");
    }

    @Test
    @DisplayName("a body problem round-trips through JSON")
    void roundTrips() {
        ProblemDetails problem =
                BodyProblem.invalidBody(List.of(missing("name"), missing("items.0.name")));

        ProblemDetails back =
                KekropJson.readValue(KekropJson.writeValueAsString(problem), ProblemDetails.class);

        assertThat(back).isEqualTo(problem);
    }
}
