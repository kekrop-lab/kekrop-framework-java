package org.kekrop.web.core.server;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.kekrop.web.core.config.KekropWebConfig;
import org.kekrop.web.core.json.KekropJson;

/**
 * The HTTP end-to-end oracle for a DUPLICATED forwarded-header instance ( review, {@code
 * WEB-CORE-PROXY-7}'s own "a repeated header instance is
 * combined" bullet) — proven over a genuine wire request, not merely that {@link
 * org.kekrop.web.core.proxy.TrustedProxyResolver} would combine the right STRING if handed one; the
 * point is that {@link RequestDispatchHandler} actually hands it one, built from every real {@code
 * X-Forwarded-For} field instance the request carried, never just the first. {@link
 * KekropSocketOriginEndToEndTest}'s own {@code aDuplicatedForwardedProtoHeaderIsCombinedNeverJustTheFirstInstance}
 * is the identical oracle for the WebSocket half.
 */
class TrustedProxyHeaderCombiningEndToEndTest {

    private static final @NotNull String SPOOFED_ADDRESS = "203.0.113.99";
    private static final @NotNull String GENUINE_CLIENT_ADDRESS = "198.51.100.7";

    private KekropWeb web;
    private final @NotNull HttpClient client = HttpClient.newHttpClient();

    @AfterEach
    void stopServer() {
        if (web != null) {
            web.close();
        }
    }

    @Test
    void aDuplicatedXForwardedForHeaderIsCombinedNeverJustTheFirstInstance() throws Exception {
        // Trusts the loopback address regardless of which family the JDK's own HttpClient happens
        // to
        // connect from when the target is "localhost" - IPv4 or IPv6.
        startServer(List.of("127.0.0.1", "::1"));

        // Two SEPARATE X-Forwarded-For field instances, not one comma-joined value: the first entry
        // (SPOOFED_ADDRESS) simulates a client trying to forge its own address; the second
        // (GENUINE_CLIENT_ADDRESS) is what the directly-connecting (trusted) proxy itself appended.
        // A
        // single-instance HttpFields#get(String) read would see ONLY the first instance - a single
        // value,
        // with no trusted hop of its own to skip - and resolve the client address to the SPOOFED
        // one
        // unchanged. Combining via getCSV flattens both instances into one list; the resolver's own
        // right-to-left walk then correctly returns the GENUINE address instead.
        HttpResponse<String> response =
                client.send(
                        HttpRequest.newBuilder(
                                        URI.create(
                                                "http://localhost:"
                                                        + web.port()
                                                        + EndToEndRouteRegistrar
                                                                .CLIENT_ADDRESS_PROBE_PATH))
                                .header("X-Forwarded-For", SPOOFED_ADDRESS)
                                .header("X-Forwarded-For", GENUINE_CLIENT_ADDRESS)
                                .build(),
                        HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(200);
        EndToEndRouteRegistrar.ClientAddressProbeResult result =
                KekropJson.readValue(
                        response.body(), EndToEndRouteRegistrar.ClientAddressProbeResult.class);
        assertThat(result.remoteAddress()).isEqualTo(GENUINE_CLIENT_ADDRESS);
    }

    private void startServer(@NotNull List<String> trustedProxies) {
        KekropWebConfig config =
                KekropWebConfig.builder().port(0).trustedProxies(trustedProxies).build();
        web = KekropWeb.start(config);
    }
}
