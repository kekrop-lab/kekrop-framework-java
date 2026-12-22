package org.kekrop.web.core.problem;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.kekrop.web.KekropRefusal;

/** The body of a returned refusal: {@code RefusalProblem.body}. Plain unit tests. */
// Pins WEB-CORE-REFUSAL-1
// Pins WEB-CORE-REFUSAL-2
// Pins WEB-CORE-REFUSAL-3
@DisplayName("RefusalProblem.body")
class RefusalProblemTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private record InsufficientFunds(String coin, int available) implements KekropRefusal {
        @Override
        public @NotNull String detail() {
            return "Not enough gold";
        }
    }

    private record FixedDetail(String detailText, String note) implements KekropRefusal {
        @Override
        public @NotNull String detail() {
            return detailText;
        }
    }

    private static List<String> memberNames(byte[] body) throws Exception {
        JsonNode node = MAPPER.readTree(body);
        List<String> names = new ArrayList<>();
        node.fieldNames().forEachRemaining(names::add);
        return names;
    }

    @Test
    @DisplayName(
            "members are status, title, detail, code, then the record components in order, with no errors")
    void membersInOrder() throws Exception {
        byte[] body =
                RefusalProblem.body(new InsufficientFunds("gold", 5), 409, "INSUFFICIENT_FUNDS");

        JsonNode node = MAPPER.readTree(body);
        assertThat(memberNames(body))
                .containsExactly("status", "title", "detail", "code", "coin", "available");
        assertThat(node.get("status").intValue()).isEqualTo(409);
        assertThat(node.get("title").textValue()).isEqualTo("Conflict");
        assertThat(node.get("detail").textValue()).isEqualTo("Not enough gold");
        assertThat(node.get("code").textValue()).isEqualTo("INSUFFICIENT_FUNDS");
        assertThat(node.get("coin").textValue()).isEqualTo("gold");
        assertThat(node.get("available").intValue()).isEqualTo(5);
        assertThat(node.has("errors")).isFalse();
    }

    @Test
    @DisplayName("the title is the one WEB-CORE-PROBLEM-18 gives for the status")
    void titleComesFromTheStatus() throws Exception {
        byte[] body = RefusalProblem.body(new InsufficientFunds("gold", 5), 499, "X");

        assertThat(MAPPER.readTree(body).get("title").textValue())
                .isEqualTo(ProblemDetails.titleFor(499));
    }

    @Test
    @DisplayName("a null component is omitted from the body")
    void nullComponentIsOmitted() throws Exception {
        byte[] body =
                RefusalProblem.body(new InsufficientFunds(null, 5), 409, "INSUFFICIENT_FUNDS");

        assertThat(memberNames(body))
                .containsExactly("status", "title", "detail", "code", "available");
    }

    @ParameterizedTest(name = "status {0} is refused")
    @ValueSource(ints = {399, 500, 200})
    @DisplayName("a status outside 400..499 is refused with IllegalArgumentException")
    void statusOutsideRangeIsRefused(int status) {
        assertThatThrownBy(
                        () -> RefusalProblem.body(new InsufficientFunds("gold", 5), status, "CODE"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest(name = "status {0} is accepted")
    @ValueSource(ints = {400, 499})
    @DisplayName("the boundary statuses 400 and 499 are accepted")
    void boundaryStatusesAreAccepted(int status) throws Exception {
        byte[] body = RefusalProblem.body(new InsufficientFunds("gold", 5), status, "CODE");

        assertThat(MAPPER.readTree(body).get("status").intValue()).isEqualTo(status);
    }

    @ParameterizedTest(name = "code \"{0}\" is refused")
    @ValueSource(strings = {"", "   "})
    @DisplayName("a blank code is refused with IllegalArgumentException")
    void blankCodeIsRefused(String code) {
        assertThatThrownBy(() -> RefusalProblem.body(new InsufficientFunds("gold", 5), 409, code))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("a detail() returning null throws")
    void nullDetailThrows() {
        assertThatThrownBy(() -> RefusalProblem.body(new FixedDetail(null, "n"), 409, "CODE"))
                .isInstanceOf(RuntimeException.class);
    }

    @Test
    @DisplayName("a detail() returning a blank string throws")
    void blankDetailThrows() {
        assertThatThrownBy(() -> RefusalProblem.body(new FixedDetail("  ", "n"), 409, "CODE"))
                .isInstanceOf(RuntimeException.class);
    }
}
