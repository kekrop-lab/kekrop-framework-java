package org.kekrop.web.core.server;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.kekrop.web.core.problem.ProblemDetails;

/**
 * Plain-data coverage for {@link SocketConnectOutcome} — a small sealed record pair, so these tests
 * construct it directly rather than through a live Jetty handshake (see {@link
 * SocketConnectEndToEndTest} for the wire-level oracle also requires).
 *
 * <p>Pins {@code WEB-CORE-SOCKET-1}.
 */
class SocketConnectOutcomeTest {

    @Test
    void withNoInterceptorValuesCarriesAnEmptyMap() {
        SocketConnectOutcome.Accepted accepted =
                SocketConnectOutcome.Accepted.withNoInterceptorValues();

        assertThat(accepted.interceptorValues()).isEmpty();
    }

    @Test
    @SuppressWarnings(
            "DataFlowIssue") // intentional null to a @NotNull parameter, asserting fail-fast
    // rejection
    void acceptedRejectsANullMap() {
        assertThatThrownBy(() -> new SocketConnectOutcome.Accepted(null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void acceptedCopiesTheMapDefensivelyAndRejectsFurtherMutation() {
        Map<Object, Object> mutable = new HashMap<>();
        mutable.put("identity", "alice");
        SocketConnectOutcome.Accepted accepted = new SocketConnectOutcome.Accepted(mutable);

        // A mutation of the CALLER's own map after construction must never reach the outcome -
        // Map.copyOf
        // takes a defensive snapshot, exactly as every other value carrier in this module does.
        mutable.put("identity", "mallory");
        assertThat(accepted.interceptorValues()).containsExactly(Map.entry("identity", "alice"));
        assertThatThrownBy(() -> accepted.interceptorValues().put("role", "admin"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void acceptedRejectsANullKeyOrValueInTheMap() {
        Map<Object, Object> withNullValue = new HashMap<>();
        withNullValue.put("identity", null);
        assertThatThrownBy(() -> new SocketConnectOutcome.Accepted(withNullValue))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void refusedCarriesTheGivenProblem() {
        ProblemDetails problem =
                ProblemDetails.of(401, "Unauthorized", "No token provided.", "UNAUTHORIZED");

        SocketConnectOutcome.Refused refused = new SocketConnectOutcome.Refused(problem);

        assertThat(refused.problem()).isEqualTo(problem);
    }

    @Test
    @SuppressWarnings(
            "DataFlowIssue") // intentional null to a @NotNull parameter, asserting fail-fast
    // rejection
    void refusedRejectsANullProblem() {
        assertThatThrownBy(() -> new SocketConnectOutcome.Refused(null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void theOutcomeIsSealedOverExactlyAcceptedAndRefused() {
        assertThat(SocketConnectOutcome.class.isSealed()).isTrue();
        assertThat(SocketConnectOutcome.class.getPermittedSubclasses())
                .containsExactlyInAnyOrder(
                        SocketConnectOutcome.Accepted.class, SocketConnectOutcome.Refused.class);
    }
}
