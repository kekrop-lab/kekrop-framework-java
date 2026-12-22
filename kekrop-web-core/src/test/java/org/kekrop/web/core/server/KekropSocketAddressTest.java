package org.kekrop.web.core.server;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Exercises {@link KekropSocketAddress#send(Object)} — the runtime primitive behind {@code @ToAddress}
 * and an unsolicited, out-of-band send ({@code KekropWeb.address(...).send(event)}) — directly
 * against a {@link SocketConnectionRegistry} and plain {@link
 * KekropSocketConnection}s, with no Jetty type or live connection involved.
 *
 * <p>Pins {@code WEB-CORE-SOCKET-6}.
 */
class KekropSocketAddressTest {

    @Test
    void addressReturnsTheValueItWasConstructedWith() {
        KekropSocketAddress address =
                new KekropSocketAddress("/game/42", new SocketConnectionRegistry());

        assertThat(address.address()).isEqualTo("/game/42");
    }

    @Test
    void sendReachesEveryConnectionCurrentlyRegisteredAtThisAddress() {
        SocketConnectionRegistry registry = new SocketConnectionRegistry();
        List<Object> receivedByFirst = new ArrayList<>();
        List<Object> receivedBySecond = new ArrayList<>();
        registry.add("/game/42", new KekropSocketConnection("/game/42", receivedByFirst::add));
        registry.add("/game/42", new KekropSocketConnection("/game/42", receivedBySecond::add));

        new KekropSocketAddress("/game/42", registry).send("moved");

        assertThat(receivedByFirst).containsExactly("moved");
        assertThat(receivedBySecond).containsExactly("moved");
    }

    @Test
    void sendNeverReachesAConnectionRegisteredAtADifferentAddress() {
        SocketConnectionRegistry registry = new SocketConnectionRegistry();
        List<Object> receivedElsewhere = new ArrayList<>();
        registry.add("/game/43", new KekropSocketConnection("/game/43", receivedElsewhere::add));

        new KekropSocketAddress("/game/42", registry).send("moved");

        assertThat(receivedElsewhere).isEmpty();
    }

    @Test
    void sendingToAnAddressWithNoOpenConnectionsIsANoOp() {
        KekropSocketAddress address =
                new KekropSocketAddress("/game/42", new SocketConnectionRegistry());

        address.send("moved");
        // No exception, nothing to assert beyond "did not throw" - there is nobody to fail to
        // reach.
    }

    @Test
    void sendReadsTheConnectionSetFreshAtCallTimeNotWhenTheHandleWasObtained() {
        SocketConnectionRegistry registry = new SocketConnectionRegistry();
        KekropSocketAddress handle = new KekropSocketAddress("/game/42", registry);
        List<Object> late = new ArrayList<>();
        registry.add("/game/42", new KekropSocketConnection("/game/42", late::add));

        handle.send("after-the-handle");

        assertThat(late).containsExactly("after-the-handle");
    }

    @Test
    @SuppressWarnings("DataFlowIssue")
    void aNullBodyIsANullPointerException() {
        KekropSocketAddress address =
                new KekropSocketAddress("/game/42", new SocketConnectionRegistry());

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> address.send(null))
                .isInstanceOf(NullPointerException.class);
    }
}
