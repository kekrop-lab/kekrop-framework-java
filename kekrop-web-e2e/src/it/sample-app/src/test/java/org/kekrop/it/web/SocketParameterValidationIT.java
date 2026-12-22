package org.kekrop.it.web;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.net.http.WebSocketHandshakeException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import com.fasterxml.jackson.databind.JsonNode;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.kekrop.web.core.config.KekropWebConfig;
import org.kekrop.web.core.json.KekropJson;
import org.kekrop.web.core.server.KekropWeb;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

/**
 * The bound-value validation contract on the socket half, end to end: the connect-time bindings —
 * the HTTP request BEFORE the upgrade — answer exactly like an HTTP
 * route, against a real generated socket dispatcher and a real started server with a real JDK {@link
 * WebSocket} client. An unknown enum constant, a missing mandatory value, every violation of one handshake
 * at once, {@code PageQuery}'s range check (used directly on {@link PagedSocket}, and through an
 * extension on {@link ValidationSocket}), and a path value that will not convert (the standard {@code 404},
 * ahead of the connect-time interceptor) are each a refused HANDSHAKE — an HTTP status on the upgrade
 * response, never a connection that opens and is closed. {@link ValidationSocket#OPENED} proves a refused
 * handshake never reached {@code @OnOpen}.
 */
class SocketParameterValidationIT {

    private KekropWeb web;
    private final @NotNull HttpClient client = HttpClient.newHttpClient();

    @BeforeEach
    void startServer() {
        KekropWebConfig config = KekropWebConfig.builder().port(0).build();
        web = KekropWeb.start(config);
    }

    @AfterEach
    void stopServer() {
        web.close();
    }

    private @NotNull URI wsUri(@NotNull String pathAndQuery) {
        return URI.create("ws://localhost:" + web.port() + pathAndQuery);
    }

    /** Opens {@code pathAndQuery}, with an {@code X-Tenant} header when {@code tenant} is non-null. */
    private @NotNull WebSocket open(@NotNull String pathAndQuery, @Nullable String tenant,
                                     @NotNull RecordingListener listener) throws Exception {
        WebSocket.Builder builder = client.newWebSocketBuilder();
        if (tenant != null) {
            builder.header("X-Tenant", tenant);
        }
        return builder.buildAsync(wsUri(pathAndQuery), listener).get(5, TimeUnit.SECONDS);
    }

    /** Attempts the handshake and returns the refusal — failing the test when the upgrade succeeded. */
    private @NotNull HttpResponse<?> refusedHandshake(@NotNull String pathAndQuery, @Nullable String tenant,
                                                       @NotNull RecordingListener listener) {
        Throwable thrown = catchThrowable(() -> open(pathAndQuery, tenant, listener));
        assertThat(thrown).as("the handshake must be refused, never upgraded")
                .isInstanceOf(ExecutionException.class).hasCauseInstanceOf(WebSocketHandshakeException.class);
        HttpResponse<?> response = ((WebSocketHandshakeException) thrown.getCause()).getResponse();
        assertThat(listener.hasNoFurtherMessageWithin(Duration.ofMillis(200)))
                .as("a refused handshake never opens a connection at all").isTrue();
        return response;
    }

    private static void close(@NotNull WebSocket socket) throws Exception {
        socket.sendClose(WebSocket.NORMAL_CLOSURE, "test done").get(5, TimeUnit.SECONDS);
    }

    /** Every {@code errors[]} entry as {@code code|field|in|allowed}, {@code allowed} as {@code -} when absent. */
    private static @NotNull List<String> renderedErrors(@NotNull HttpResponse<?> response) throws Exception {
        List<String> rendered = new ArrayList<>();
        for (JsonNode error : ProblemBodies.errors((String) response.body())) {
            JsonNode allowed = error.path("allowed");
            rendered.add(error.path("code").asText() + "|" + error.path("field").asText() + "|"
                    + error.path("in").asText() + "|" + (allowed.isMissingNode() ? "-" : allowed.toString()));
        }
        return rendered;
    }

    private static void assertInvalidParameter(@NotNull HttpResponse<?> response) throws Exception {
        assertThat(response.statusCode()).isEqualTo(422);
        assertThat(ProblemBodies.code((String) response.body())).isEqualTo("INVALID_PARAMETER");
    }

    // Pins WEB-E2E-SAMPLE-5.
    @Test
    void aValidHandshakeUpgradesAndBindsEveryConnectTimeValue() throws Exception {
        RecordingListener listener = new RecordingListener();
        WebSocket socket = open("/validation-socket?term=cats&status=BLOCKED&level=3&page=2&size=10", "acme", listener);
        try {
            assertThat(KekropJson.readValue(listener.nextMessage(), ValidationWelcome.class).summary())
                    .isEqualTo("cats:BLOCKED:3:2:10:acme");
        } finally {
            close(socket);
        }
    }

    // Pins WEB-E2E-SAMPLE-5, WEB-HANDLER-CONNECT-10.
    @Test
    void anUnknownEnumConstantOnConnectIsARefusedHandshakeWithA422UnknownValueListingTheAllowedConstants()
            throws Exception {
        int before = ValidationSocket.OPENED.get();

        HttpResponse<?> refusal = refusedHandshake("/validation-socket?term=cats&status=abc", "acme",
                new RecordingListener());

        assertInvalidParameter(refusal);
        assertThat(renderedErrors(refusal))
                .containsExactly("UNKNOWN_VALUE|status|query|[\"ACTIVE\",\"BLOCKED\",\"DELETED\"]");
        assertThat(ValidationSocket.OPENED.get()).as("@OnOpen was never reached").isEqualTo(before);
    }

    // Pins WEB-E2E-SAMPLE-5.
    @Test
    void aMissingMandatoryQueryValueAndAMissingMandatoryHeaderAreRequiredViolations() throws Exception {
        HttpResponse<?> missingQuery = refusedHandshake("/validation-socket", "acme", new RecordingListener());
        assertInvalidParameter(missingQuery);
        assertThat(renderedErrors(missingQuery)).containsExactly("REQUIRED|term|query|-");

        HttpResponse<?> missingHeader = refusedHandshake("/validation-socket?term=cats", null, new RecordingListener());
        assertInvalidParameter(missingHeader);
        assertThat(renderedErrors(missingHeader)).containsExactly("REQUIRED|X-Tenant|header|-");
    }

    // Pins WEB-E2E-SAMPLE-5.
    @Test
    void everyViolationOfOneHandshakeIsReportedAtOnceAcrossQueryAndHeader() throws Exception {
        // No term, no X-Tenant, a bad enum, a bad int, a negative page and a page size over the maximum.
        HttpResponse<?> refusal = refusedHandshake("/validation-socket?status=abc&level=x&page=-1&size=101", null,
                new RecordingListener());

        assertInvalidParameter(refusal);
        assertThat(renderedErrors(refusal)).containsExactlyInAnyOrder(
                "REQUIRED|term|query|-",
                "UNKNOWN_VALUE|status|query|[\"ACTIVE\",\"BLOCKED\",\"DELETED\"]",
                "INVALID_VALUE|level|query|-",
                "OUT_OF_RANGE|page|query|-",
                "OUT_OF_RANGE|size|query|-",
                "REQUIRED|X-Tenant|header|-");
    }

    // Pins WEB-E2E-SAMPLE-5.
    @Test
    void pageQueryUsedDirectlyOnASocketIsRangeCheckedOnConnect() throws Exception {
        HttpResponse<?> refusal = refusedHandshake("/paged-socket?page=-1&size=0", null, new RecordingListener());
        assertInvalidParameter(refusal);
        assertThat(renderedErrors(refusal)).containsExactlyInAnyOrder("OUT_OF_RANGE|page|query|-",
                "OUT_OF_RANGE|size|query|-");

        HttpResponse<?> notANumber = refusedHandshake("/paged-socket?size=abc", null, new RecordingListener());
        assertInvalidParameter(notANumber);
        assertThat(renderedErrors(notANumber)).containsExactly("INVALID_VALUE|size|query|-");

        RecordingListener listener = new RecordingListener();
        WebSocket socket = open("/paged-socket?page=1&size=5", null, listener);
        try {
            assertThat(KekropJson.readValue(listener.nextMessage(), ValidationWelcome.class).summary())
                    .isEqualTo("1:5");
        } finally {
            close(socket);
        }
    }

    // Pins WEB-E2E-SAMPLE-5.
    @Test
    void aPathValueThatWillNotConvertIsTheStandardNotFoundAheadOfTheConnectTimeInterceptor() throws Exception {
        // /game/{id} binds a long id and is guarded by SecuredInterceptor: no Authorization header would
        // be a 401, but the path is checked first, so an unconvertible id is the standard 404.
        HttpResponse<?> refusal = refusedHandshake("/game/abc", null, new RecordingListener());

        assertThat(refusal.statusCode()).isEqualTo(404);
        assertThat(ProblemBodies.code((String) refusal.body())).isEqualTo("NOT_FOUND");
        assertThat(ProblemBodies.hasErrors((String) refusal.body())).isFalse();
    }

    /** Collects every complete text message a connection receives, in order, for a test to poll. */
    private static final class RecordingListener implements WebSocket.Listener {

        private final @NotNull BlockingQueue<String> messages = new LinkedBlockingQueue<>();

        @Override
        public @NotNull CompletionStage<?> onText(@NotNull WebSocket webSocket, @NotNull CharSequence data, boolean last) {
            if (last) {
                messages.add(data.toString());
            }
            webSocket.request(1);
            return null;
        }

        @NotNull String nextMessage() throws InterruptedException {
            String message = messages.poll(5, TimeUnit.SECONDS);
            if (message == null) {
                throw new AssertionError("No socket message received within 5 seconds.");
            }
            return message;
        }

        boolean hasNoFurtherMessageWithin(@NotNull Duration duration) {
            try {
                return messages.poll(duration.toMillis(), TimeUnit.MILLISECONDS) == null;
            } catch (InterruptedException e) {
                throw new AssertionError("Interrupted while waiting for no further message.", e);
            }
        }
    }
}
