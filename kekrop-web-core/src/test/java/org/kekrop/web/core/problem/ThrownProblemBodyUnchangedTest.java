package org.kekrop.web.core.problem;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.web.KekropViolation;
import org.kekrop.web.core.json.KekropJson;

/** The body of a thrown exception stays the {@code ProblemDetails} shape, whatever refusals add. */
// Pins WEB-CORE-PROBLEM-1
@DisplayName("Thrown-exception problem body stays unchanged")
class ThrownProblemBodyUnchangedTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static List<String> names(JsonNode node) {
        List<String> names = new ArrayList<>();
        node.fieldNames().forEachRemaining(names::add);
        return names;
    }

    @Test
    @DisplayName("without violations the members are exactly status, title, detail, code")
    void noErrorsMember() throws Exception {
        byte[] body = KekropJson.writeValueAsBytes(ProblemDetails.notFound("gone"));

        assertThat(names(MAPPER.readTree(body)))
                .containsExactly("status", "title", "detail", "code");
    }

    @Test
    @DisplayName("with violations the members are exactly status, title, detail, code, errors")
    void withErrorsMember() throws Exception {
        ProblemDetails problem =
                ProblemDetails.of(
                        422,
                        "Unprocessable Entity",
                        "bad",
                        "INVALID_BODY",
                        List.of(KekropViolation.of("REQUIRED")));

        byte[] body = KekropJson.writeValueAsBytes(problem);

        assertThat(names(MAPPER.readTree(body)))
                .containsExactly("status", "title", "detail", "code", "errors");
    }
}
