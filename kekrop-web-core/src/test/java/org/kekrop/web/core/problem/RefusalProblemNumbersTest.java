package org.kekrop.web.core.problem;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.web.KekropRefusal;

/** Record components of a refusal are written exactly as the module's mapping writes a DTO member. */
// Pins WEB-CORE-REFUSAL-1
@DisplayName("RefusalProblem.body numbers")
class RefusalProblemNumbersTest {

    private record Priced(BigDecimal price, long big) implements KekropRefusal {
        @Override
        public @NotNull String detail() {
            return "Too expensive";
        }
    }

    @Test
    @DisplayName("a BigDecimal component keeps its scale and a large long keeps its precision")
    void numbersAreWrittenExactly() {
        byte[] body =
                RefusalProblem.body(
                        new Priced(new BigDecimal("19.90"), 9007199254740993L), 409, "PRICE");

        String json = new String(body, StandardCharsets.UTF_8);
        assertThat(json).contains("\"price\":19.90").contains("\"big\":9007199254740993");
        assertThat(json)
                .startsWith(
                        "{\"status\":409,\"title\":\"Conflict\",\"detail\":\"Too expensive\","
                                + "\"code\":\"PRICE\",");
    }
}
