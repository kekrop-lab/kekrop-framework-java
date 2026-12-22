package org.kekrop.web.core.server;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.kekrop.web.core.config.KekropWebConfig;
import org.kekrop.web.core.json.KekropJson;

/**
 * The end-to-end oracle for (the "requested capability" gap left open,
 * {@code WEB-CORE-DISPATCH-10}): the access log line
 * ({@code RequestDispatchHandler.AccessLoggingCallback#logAccessLine}) must carry the SAME resolved
 * client address {@link KekropWebRequest#remoteAddress()}/a generated {@code @ClientIp} binding would
 * see, at BASIC level, and even for a request answered directly with no {@link KekropWebRequest} ever
 * built.
 *
 * <p>Three scenarios, matching the three cases: the default configuration (a spoofed
 * {@code X-Forwarded-For} is ignored, the socket peer address is logged); a trusted proxy (the
 * resolved, forwarded address is logged); and a directly-answered status ({@code 404}) that never
 * reaches {@code buildRequest} at all.
 *
 * <p>Pins {@code WEB-CORE-DISPATCH-10}.
 */
class RequestDispatchHandlerAccessLogClientAddressEndToEndTest {

    private static final @NotNull String SPOOFED_ADDRESS = "203.0.113.99";
    private static final @NotNull String GENUINE_CLIENT_ADDRESS = "198.51.100.7";
    private static final @NotNull String UNMATCHED_PATH = "/no-such-route-for-task-539";

    private @Nullable KekropWeb web;
    private final @NotNull HttpClient client = HttpClient.newHttpClient();

    @AfterEach
    void stopServer() {
        if (web != null) {
            web.close();
        }
    }

    @Test
    void defaultConfigLogsTheSocketPeerAddressAndIgnoresASpoofedForwardedForHeader()
            throws Exception {
        CapturingLog log = new CapturingLog();
        web = KekropWeb.start(configWithTrustedProxies(List.of()));

        HttpResponse<String> response =
                client.send(
                        HttpRequest.newBuilder(probeUri())
                                .header("X-Forwarded-For", SPOOFED_ADDRESS)
                                .build(),
                        HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(200);
        EndToEndRouteRegistrar.ClientAddressProbeResult probe =
                KekropJson.readValue(
                        response.body(), EndToEndRouteRegistrar.ClientAddressProbeResult.class);
        String socketPeerAddress = probe.remoteAddress();
        assertThat(socketPeerAddress)
                .as(
                        "no trusted-proxies entry configured - the spoofed header must be ignored entirely")
                .isNotEqualTo(SPOOFED_ADDRESS);

        String line = findAccessLineFor(log, EndToEndRouteRegistrar.CLIENT_ADDRESS_PROBE_PATH, 200);
        assertThat(line)
                .as("the existing 'VERB path -> status (x ms)' prefix stays unchanged")
                .startsWith("GET " + EndToEndRouteRegistrar.CLIENT_ADDRESS_PROBE_PATH + " -> 200");
        assertThat(line)
                .as(
                        "the access log line carries the SAME resolved address @ClientIp would see - the "
                                + "socket peer, never the spoofed forwarded-for value")
                .contains("[client: " + socketPeerAddress + "]")
                .doesNotContain(SPOOFED_ADDRESS);
    }

    @Test
    void trustedProxyLogsTheResolvedForwardedAddress() throws Exception {
        // Trusts the loopback address regardless of which family the JDK's own HttpClient happens
        // to
        // connect from when the target is "localhost" - IPv4 or IPv6 (the identical setup
        // TrustedProxyHeaderCombiningEndToEndTest already establishes for the @ClientIp side).
        CapturingLog log = new CapturingLog();
        web = KekropWeb.start(configWithTrustedProxies(List.of("127.0.0.1", "::1")));

        HttpResponse<String> response =
                client.send(
                        HttpRequest.newBuilder(probeUri())
                                .header("X-Forwarded-For", SPOOFED_ADDRESS)
                                .header("X-Forwarded-For", GENUINE_CLIENT_ADDRESS)
                                .build(),
                        HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(200);
        EndToEndRouteRegistrar.ClientAddressProbeResult probe =
                KekropJson.readValue(
                        response.body(), EndToEndRouteRegistrar.ClientAddressProbeResult.class);
        assertThat(probe.remoteAddress()).isEqualTo(GENUINE_CLIENT_ADDRESS);

        String line = findAccessLineFor(log, EndToEndRouteRegistrar.CLIENT_ADDRESS_PROBE_PATH, 200);
        assertThat(line)
                .as(
                        "the access log carries the trusted-proxy-RESOLVED address, the identical value the "
                                + "probe route itself just read off KekropWebRequest#remoteAddress()")
                .contains("[client: " + GENUINE_CLIENT_ADDRESS + "]")
                .doesNotContain(SPOOFED_ADDRESS);
    }

    @Test
    void aDirectlyAnsweredStatusStillLogsAnAddress() throws Exception {
        CapturingLog log = new CapturingLog();
        web = KekropWeb.start(configWithTrustedProxies(List.of()));

        HttpResponse<String> response =
                client.send(
                        HttpRequest.newBuilder(
                                        URI.create(
                                                "http://localhost:" + web.port() + UNMATCHED_PATH))
                                .build(),
                        HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode())
                .as("no route was ever registered for this path")
                .isEqualTo(404);

        String line = findAccessLineFor(log, UNMATCHED_PATH, 404);
        assertThat(line)
                .as(
                        "a request answered directly - never reaching buildRequest/KekropWebRequest at all - "
                                + "still logs a real, non-blank client address, never a missing or placeholder field")
                .containsPattern("\\[client: \\S+]");
    }

    private @NotNull URI probeUri() {
        return URI.create(
                "http://localhost:" + port() + EndToEndRouteRegistrar.CLIENT_ADDRESS_PROBE_PATH);
    }

    private int port() {
        return java.util.Objects.requireNonNull(web, "web must be started first").port();
    }

    private static @NotNull KekropWebConfig configWithTrustedProxies(
            @NotNull List<String> trustedProxies) {
        return KekropWebConfig.builder().port(0).trustedProxies(trustedProxies).build();
    }

    /**
     * Finds the one access-log line this test's own request produced, identified by the exact path and
     * status this scenario expects - never merely "the last line", since {@code KekropWeb.start} itself
     * writes an unrelated startup line to the same log first.
     */
    private static @NotNull String findAccessLineFor(
            @NotNull CapturingLog log, @NotNull String path, int status) {
        // The access-log line is appended by the server thread, possibly after the client has the
        // response: wait (bounded) for it instead of reading the list once.
        try {
            Await.until(
                    () ->
                            log.infos.stream()
                                    .anyMatch(line ->
                                            line.contains(path) && line.contains(" -> " + status)),
                    5_000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AssertionError("interrupted while waiting for the access-log line", e);
        }
        return log.infos.stream()
                .filter(line -> line.contains(path) && line.contains(" -> " + status))
                .findFirst()
                .orElseThrow(() ->
                        new AssertionError(
                                "no access-log line found for path '"
                                        + path
                                        + "' and status "
                                        + status
                                        + " among: "
                                        + log.infos));
    }

    private static @NotNull KekropWebConfig configWith(
            boolean enabled, KekropWebConfig.AccessLogLevel level) {
        return KekropWebConfig.builder()
                .port(0)
                .accessLogEnabled(enabled)
                .accessLogLevel(level)
                .build();
    }

    @Test
    void theLineHasTheDocumentedShapeAtBasicLevelAndCarriesNoDetailedTokens() throws Exception {
        CapturingLog log = new CapturingLog();
        web = KekropWeb.start(configWith(true, KekropWebConfig.AccessLogLevel.BASIC));

        client.send(
                HttpRequest.newBuilder(
                                URI.create(
                                        "http://localhost:"
                                                + port()
                                                + EndToEndRouteRegistrar.GREETING_PATH))
                        .header("Referer", "http://r.example/")
                        .header("User-Agent", "probe/1.0")
                        .build(),
                HttpResponse.BodyHandlers.ofString());

        String line = findAccessLineFor(log, EndToEndRouteRegistrar.GREETING_PATH, 200);
        assertThat(line)
                .matches(
                        "GET "
                                + EndToEndRouteRegistrar.GREETING_PATH
                                + " -> 200 \\(\\d+\\.\\d{3} ms\\) \\[client: \\S+]");
    }

    @Test
    void detailedLevelAppendsRefererAndUserAgentEachOnlyWhenTheRequestCarriedIt() throws Exception {
        CapturingLog log = new CapturingLog();
        web = KekropWeb.start(configWith(true, KekropWebConfig.AccessLogLevel.DETAILED));

        client.send(
                HttpRequest.newBuilder(
                                URI.create(
                                        "http://localhost:"
                                                + port()
                                                + EndToEndRouteRegistrar.GREETING_PATH))
                        .header("Referer", "http://r.example/")
                        .header("User-Agent", "probe/1.0")
                        .build(),
                HttpResponse.BodyHandlers.ofString());
        String both = findAccessLineFor(log, EndToEndRouteRegistrar.GREETING_PATH, 200);
        assertThat(both)
                .matches(
                        ".* -> 200 \\(\\d+\\.\\d{3} ms\\) \\[client: \\S+] \\[Referer: http://r\\.example/] \\[User-Agent: probe/1\\.0]");

        log.infos.clear();
        client.send(
                HttpRequest.newBuilder(
                                URI.create(
                                        "http://localhost:"
                                                + port()
                                                + EndToEndRouteRegistrar.GREETING_PATH))
                        .header("User-Agent", "probe/2.0")
                        .build(),
                HttpResponse.BodyHandlers.ofString());
        String onlyAgent = findAccessLineFor(log, EndToEndRouteRegistrar.GREETING_PATH, 200);
        assertThat(onlyAgent).doesNotContain("[Referer:").endsWith("[User-Agent: probe/2.0]");
    }

    @Test
    void nothingIsLoggedForARequestWhenTheAccessLogIsDisabled() throws Exception {
        CapturingLog log = new CapturingLog();
        web = KekropWeb.start(configWith(false, KekropWebConfig.AccessLogLevel.BASIC));

        client.send(
                HttpRequest.newBuilder(
                                URI.create(
                                        "http://localhost:"
                                                + port()
                                                + EndToEndRouteRegistrar.GREETING_PATH))
                        .build(),
                HttpResponse.BodyHandlers.ofString());
        client.send(
                HttpRequest.newBuilder(URI.create("http://localhost:" + port() + "/no-such-route"))
                        .build(),
                HttpResponse.BodyHandlers.ofString());
        Thread.sleep(300);

        assertThat(log.infos).noneMatch(line -> line.contains(" -> "));
    }

    @Test
    void aFailedWriteAppendsTheCauseToTheLine() throws Exception {
        CapturingLog log = new CapturingLog();
        web = KekropWeb.start(configWith(true, KekropWebConfig.AccessLogLevel.BASIC));

        try (java.net.Socket socket = new java.net.Socket("localhost", port())) {
            socket.getOutputStream()
                    .write(
                            ("GET "
                                            + EndToEndRouteRegistrar.BIG_DOWNLOAD_PATH
                                            + " HTTP/1.1\r\nHost: localhost\r\n\r\n")
                                    .getBytes(java.nio.charset.StandardCharsets.US_ASCII));
            socket.getOutputStream().flush();
            socket.getInputStream().readNBytes(2000);
            socket.setSoLinger(true, 0);
        }

        Await.until(
                () ->
                        log.infos.stream()
                                .anyMatch(line ->
                                        line.contains(EndToEndRouteRegistrar.BIG_DOWNLOAD_PATH)
                                                && line.contains("[write failed: ")),
                20_000);
        assertThat(log.infos)
                .anyMatch(line ->
                        line.startsWith(
                                        "GET "
                                                + EndToEndRouteRegistrar.BIG_DOWNLOAD_PATH
                                                + " -> 200")
                                && line.contains("[client: ")
                                && line.contains("[write failed: "));
    }
}
