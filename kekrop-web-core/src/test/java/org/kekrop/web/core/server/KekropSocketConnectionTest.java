package org.kekrop.web.core.server;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * {@link KekropSocketConnection} holds no Jetty type at all (its own Javadoc, mirroring {@code WEB-CORE-REQUEST-2}),
 * so this suite exercises it directly against a plain capturing
 * lambda, exactly the way {@code KekropWebRequestTest}/{@code KekropWebResponseTest} exercise their own
 * HTTP-half siblings.
 *
 * <p>Pins {@code WEB-CORE-SOCKET-7}, {@code WEB-CORE-SOCKET-18}, {@code WEB-CORE-SOCKET-21},
 * {@code WEB-CORE-SOCKET-27}.
 */
class KekropSocketConnectionTest {

    @Test
    void addressReturnsTheValueItWasConstructedWith() {
        KekropSocketConnection connection = new KekropSocketConnection("/game/42", body -> {});

        assertThat(connection.address()).isEqualTo("/game/42");
    }

    @Test
    void sendPassesTheBodyThroughToTheUnderlyingSender() {
        List<Object> sent = new ArrayList<>();
        KekropSocketConnection connection = new KekropSocketConnection("/game/42", sent::add);

        connection.send("hello");

        assertThat(sent).containsExactly("hello");
    }

    // === server close =======================================================================

    // Three bytes each in UTF-8, so 41 of them are exactly the 123 bytes a reason may take.
    private static final String LONGEST_REASON = "€".repeat(41);

    @ParameterizedTest
    @ValueSource(ints = {1000, 3000, 4999})
    void closeAcceptsTheCodeAndALaterSendDoesNothing(int statusCode) {
        List<Object> sent = new ArrayList<>();
        KekropSocketConnection connection = new KekropSocketConnection("/game/42", sent::add);

        connection.close(statusCode, "bye");
        connection.send("after-close");

        assertThat(sent).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(ints = {999, 1001, 2999, 5000})
    void closeRefusesTheCodeAndLeavesTheConnectionUntouched(int statusCode) {
        List<Object> sent = new ArrayList<>();
        KekropSocketConnection connection = new KekropSocketConnection("/game/42", sent::add);

        assertThatThrownBy(() -> connection.close(statusCode, "bye"))
                .isInstanceOf(IllegalArgumentException.class);
        connection.send("still-open");

        assertThat(sent).containsExactly("still-open");
    }

    @Test
    void closeAcceptsAnEmptyReason() {
        KekropSocketConnection connection = new KekropSocketConnection("/game/42", body -> {});

        assertThatCode(() -> connection.close(1000, "")).doesNotThrowAnyException();
    }

    @Test
    void closeAcceptsAReasonOf123BytesInUtf8() {
        List<Object> sent = new ArrayList<>();
        KekropSocketConnection connection = new KekropSocketConnection("/game/42", sent::add);
        assertThat(LONGEST_REASON.getBytes(StandardCharsets.UTF_8)).hasSize(123);

        connection.close(1000, LONGEST_REASON);
        connection.send("after-close");

        assertThat(sent).isEmpty();
    }

    @Test
    void closeRefusesAReasonOf124BytesEvenThoughItHasFarFewerCharacters() {
        List<Object> sent = new ArrayList<>();
        KekropSocketConnection connection = new KekropSocketConnection("/game/42", sent::add);
        String reason = LONGEST_REASON + "a";
        assertThat(reason.getBytes(StandardCharsets.UTF_8)).hasSize(124);

        assertThatThrownBy(() -> connection.close(1000, reason))
                .isInstanceOf(IllegalArgumentException.class);
        connection.send("still-open");

        assertThat(sent).containsExactly("still-open");
    }

    @Test
    @SuppressWarnings(
            "DataFlowIssue") // intentional null to a @NotNull parameter, asserting fail-fast
    // rejection
    void closeRejectsANullReason() {
        KekropSocketConnection connection = new KekropSocketConnection("/game/42", body -> {});

        assertThatThrownBy(() -> connection.close(1000, null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void aSecondCloseDoesNothing() {
        List<Object> sent = new ArrayList<>();
        KekropSocketConnection connection = new KekropSocketConnection("/game/42", sent::add);
        connection.close(4000, "first");

        assertThatCode(() -> connection.close(4001, "second")).doesNotThrowAnyException();
        connection.send("after-close");

        assertThat(sent).isEmpty();
    }

    @Test
    void theArgumentsAreStillCheckedOnAConnectionThatIsAlreadyClosing() {
        KekropSocketConnection connection = new KekropSocketConnection("/game/42", body -> {});
        connection.close(1000, "");

        assertThatThrownBy(() -> connection.close(999, ""))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> connection.close(1000, LONGEST_REASON + "a"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    // === keyed attachment slot ==============================================================

    @Test
    void keyedAttachmentIsNullForAKeyNothingWasEverAttachedUnder() {
        KekropSocketConnection connection = new KekropSocketConnection("/game/42", body -> {});

        assertThat(connection.attachment(new Object())).isNull();
    }

    @Test
    void twoWritersUsingDifferentKeysBothSurvive() {
        KekropSocketConnection connection = new KekropSocketConnection("/game/42", body -> {});
        Object writerAKey = new Object();
        Object writerBKey = new Object();

        connection.attach(writerAKey, "fromWriterA");
        connection.attach(writerBKey, "fromWriterB");

        assertThat(connection.attachment(writerAKey)).isEqualTo("fromWriterA");
        assertThat(connection.attachment(writerBKey)).isEqualTo("fromWriterB");
    }

    @Test
    void readingWithAnUnknownKeyReturnsNothingRatherThanAnotherWritersValue() {
        KekropSocketConnection connection = new KekropSocketConnection("/game/42", body -> {});
        connection.attach(new Object(), "someWritersValue");

        assertThat(connection.attachment(new Object())).isNull();
    }

    @Test
    void keyedAttachingNullClearsThatKeysPreviousValueOnly() {
        KekropSocketConnection connection = new KekropSocketConnection("/game/42", body -> {});
        Object key = new Object();
        Object otherKey = new Object();
        connection.attach(key, "value");
        connection.attach(otherKey, "otherValue");

        connection.attach(key, null);

        assertThat(connection.attachment(key)).isNull();
        assertThat(connection.attachment(otherKey)).isEqualTo("otherValue");
    }

    @Test
    @SuppressWarnings(
            "DataFlowIssue") // intentional null to a @NotNull parameter, asserting fail-fast
    // rejection
    void attachRejectsANullKey() {
        KekropSocketConnection connection = new KekropSocketConnection("/game/42", body -> {});

        assertThatThrownBy(() -> connection.attach(null, "value"))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @SuppressWarnings(
            "DataFlowIssue") // intentional null to a @NotNull parameter, asserting fail-fast
    // rejection
    void keyedAttachmentRejectsANullKey() {
        KekropSocketConnection connection = new KekropSocketConnection("/game/42", body -> {});

        assertThatThrownBy(() -> connection.attachment(null))
                .isInstanceOf(NullPointerException.class);
    }

    /**
     * Directly demonstrates the class Javadoc's guarantee, rather than merely asserting {@link
     * KekropSocketConnection#FRAMEWORK_BINDINGS_KEY}'s spelling: nothing a consumer could plausibly reach
     * for — a fresh {@code Object}, the constant's own name as a string, even a second attempt at the
     * exact source expression that built it — ever retrieves the framework's own value, because the
     * reserved key overrides neither {@code equals} nor {@code hashCode}, so only the one singleton
     * reference this class holds is ever treated as equal to it.
     */
    @Test
    void aConsumersOwnKeyNeverCollidesWithTheFrameworksReservedBindingsKey() {
        KekropSocketConnection connection = new KekropSocketConnection("/game/42", body -> {});
        Object frameworkValue = new Object();
        connection.attach(KekropSocketConnection.FRAMEWORK_BINDINGS_KEY, frameworkValue);

        assertThat(connection.attachment(new Object())).isNull();
        assertThat(connection.attachment("FRAMEWORK_BINDINGS_KEY")).isNull();
        assertThat(connection.attachment("KekropSocketConnection.FRAMEWORK_BINDINGS_KEY")).isNull();

        assertThat(connection.attachment(KekropSocketConnection.FRAMEWORK_BINDINGS_KEY))
                .isSameAs(frameworkValue);
    }

    /**
     * The same guarantee, for the second reserved key (the future interceptor writer).
     */
    @Test
    void aConsumersOwnKeyNeverCollidesWithTheFrameworksReservedInterceptorKey() {
        KekropSocketConnection connection = new KekropSocketConnection("/game/42", body -> {});
        Object frameworkValue = new Object();
        connection.attach(KekropSocketConnection.FRAMEWORK_INTERCEPTOR_KEY, frameworkValue);

        assertThat(connection.attachment(new Object())).isNull();
        assertThat(connection.attachment("FRAMEWORK_INTERCEPTOR_KEY")).isNull();

        assertThat(connection.attachment(KekropSocketConnection.FRAMEWORK_INTERCEPTOR_KEY))
                .isSameAs(frameworkValue);
    }

    /**
     * The two framework writers — the connect-time bindings and, later, the
     * interceptor results — must survive each other exactly as any other two-writer pair does (the
     * writer-isolation contract): one framework key must never collide with the other.
     */
    @Test
    void theTwoFrameworkKeysNeverCollideWithEachOther() {
        KekropSocketConnection connection = new KekropSocketConnection("/game/42", body -> {});

        connection.attach(KekropSocketConnection.FRAMEWORK_BINDINGS_KEY, "bindings");
        connection.attach(KekropSocketConnection.FRAMEWORK_INTERCEPTOR_KEY, "interceptorResults");

        assertThat(connection.attachment(KekropSocketConnection.FRAMEWORK_BINDINGS_KEY))
                .isEqualTo("bindings");
        assertThat(connection.attachment(KekropSocketConnection.FRAMEWORK_INTERCEPTOR_KEY))
                .isEqualTo("interceptorResults");
    }
}
