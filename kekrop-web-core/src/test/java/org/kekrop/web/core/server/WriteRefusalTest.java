package org.kekrop.web.core.server;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.web.KekropRefusal;
import org.kekrop.web.core.problem.ProblemDetails;
import org.kekrop.web.core.problem.RefusalProblem;

/** {@code KekropWebResponse.writeRefusal} on a plain response and on a capturing one. */
// Pins WEB-CORE-REFUSAL-5
// Pins WEB-CORE-CAPTURE-1
// Pins WEB-CORE-CAPTURE-2
// Pins WEB-CORE-CAPTURE-3
@DisplayName("KekropWebResponse.writeRefusal")
class WriteRefusalTest {

    private record InsufficientFunds(String coin, int available) implements KekropRefusal {
        @Override
        public @NotNull String detail() {
            return "Not enough gold";
        }
    }

    private record Broken(String note) implements KekropRefusal {
        @Override
        @SuppressWarnings(
                "DataFlowIssue") // returns null on purpose to break the @NotNull contract and drive
        // the null-detail case
        public @NotNull String detail() {
            return null;
        }
    }

    @Test
    @DisplayName(
            "on a real response it sets the status, the problem Content-Type and the body bytes of RefusalProblem.body")
    void realResponse() {
        AtomicInteger status = new AtomicInteger(-1);
        Map<String, String> headers = new LinkedHashMap<>();
        AtomicReference<byte[]> body = new AtomicReference<>();
        KekropWebResponse response =
                new KekropWebResponse(status::set, headers::put, c -> {}, body::set, s -> {});
        InsufficientFunds refusal = new InsufficientFunds("gold", 5);

        response.writeRefusal(refusal, 409, "INSUFFICIENT_FUNDS");

        assertThat(status.get()).isEqualTo(409);
        assertThat(headers).containsOnlyKeys("Content-Type");
        assertThat(headers.get("Content-Type"))
                .isEqualTo("application/problem+json; charset=UTF-8");
        assertThat(body.get()).isEqualTo(RefusalProblem.body(refusal, 409, "INSUFFICIENT_FUNDS"));
    }

    @Test
    @DisplayName(
            "on a real response a refusal whose body cannot be built records nothing and a fallback write works")
    void realResponseThrowingDetailRecordsNothing() {
        AtomicInteger status = new AtomicInteger(-1);
        Map<String, String> headers = new LinkedHashMap<>();
        AtomicReference<byte[]> body = new AtomicReference<>();
        KekropWebResponse response =
                new KekropWebResponse(status::set, headers::put, c -> {}, body::set, s -> {});

        assertThatThrownBy(() -> response.writeRefusal(new Broken("n"), 409, "CODE"))
                .isInstanceOf(RuntimeException.class);

        assertThat(status.get()).isEqualTo(-1);
        assertThat(headers).isEmpty();
        assertThat(body.get()).isNull();
        response.writeProblem(ProblemDetails.internalServerError());
        assertThat(status.get()).isEqualTo(500);
    }

    @Test
    @DisplayName(
            "on a capture it records the status, the problem Content-Type and the body of RefusalProblem.body")
    void captureRecordsTheRefusal() {
        ResponseCapture capture = new ResponseCapture();
        InsufficientFunds refusal = new InsufficientFunds("gold", 5);

        capture.response().writeRefusal(refusal, 409, "INSUFFICIENT_FUNDS");

        assertThat(capture.status()).isEqualTo(409);
        assertThat(capture.headers()).containsOnlyKeys("Content-Type");
        assertThat(capture.headers().get("Content-Type"))
                .containsExactly("application/problem+json; charset=UTF-8");
        assertThat(capture.body())
                .isEqualTo(
                        new String(
                                RefusalProblem.body(refusal, 409, "INSUFFICIENT_FUNDS"),
                                StandardCharsets.UTF_8));
    }

    @Test
    @DisplayName(
            "on a capture a refusal whose body cannot be built records nothing and a fallback write still works")
    void captureThrowingDetailRecordsNothing() {
        ResponseCapture capture = new ResponseCapture();

        assertThatThrownBy(() -> capture.response().writeRefusal(new Broken("n"), 409, "CODE"))
                .isInstanceOf(RuntimeException.class);

        assertThat(capture.status()).isEqualTo(200);
        assertThat(capture.headers()).isEmpty();
        assertThat(capture.body()).isNull();
        capture.response().writeProblem(ProblemDetails.internalServerError());
        assertThat(capture.status()).isEqualTo(500);
        assertThat(capture.headers().get("Content-Type")).hasSize(1);
    }

    @Test
    @DisplayName("a second write after a refusal fails fast")
    void secondWriteFails() {
        ResponseCapture capture = new ResponseCapture();
        capture.response().writeRefusal(new InsufficientFunds("gold", 5), 409, "CODE");

        assertThatThrownBy(() -> capture.response().writeEmpty())
                .isInstanceOf(IllegalStateException.class);
    }
}
