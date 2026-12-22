package org.kekrop.web.core.server;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.kekrop.web.core.config.KekropWebConfig;
import org.kekrop.web.core.json.KekropJson;

/**
 * The oracle for the actual delivered property: a request built by a server configured with a
 * distinctive, non-default upload limit carries that limit (over the real wire, through
 * {@link EndToEndRouteRegistrar#CONFIG_PROBE_PATH}), and two real, concurrently-running {@link KekropWeb}
 * instances configured differently each serve their own — the property a static, JVM-wide anchor could
 * never have delivered ({@code WEB-CORE-REQUEST-10}).
 *
 * <p>Pins {@code WEB-CORE-REQUEST-9}.
 *
 * <p>Pins {@code WEB-CORE-LIFECYCLE-6}: the two-ports clause: two runtimes on different ports coexist, each stamping its requests with its own config.
 */
class KekropWebRequestConfigEndToEndTest {

    private static final long FIRST_SERVER_MAX_FILE_BYTES = 4_242_424L;
    private static final long SECOND_SERVER_MAX_FILE_BYTES = 8_484_848L;

    private KekropWeb first;
    private KekropWeb second;
    private HttpClient client;

    @AfterEach
    void stopServers() {
        if (first != null) {
            first.close();
        }
        if (second != null) {
            second.close();
        }
    }

    @Test
    void aRequestCarriesTheRespondingServersOwnConfiguredLimit() throws Exception {
        first = KekropWeb.start(configWithMaxUploadSizePerFileBytes(FIRST_SERVER_MAX_FILE_BYTES));
        client = HttpClient.newHttpClient();

        long reported = probe(first);

        assertThat(reported)
                .isEqualTo(FIRST_SERVER_MAX_FILE_BYTES)
                .isNotEqualTo(KekropWebConfig.DEFAULT_MAX_UPLOAD_SIZE_PER_FILE_BYTES);
    }

    @Test
    void twoConcurrentlyRunningServersEachServeTheirOwnConfiguredLimitNeverTheOthers()
            throws Exception {
        first = KekropWeb.start(configWithMaxUploadSizePerFileBytes(FIRST_SERVER_MAX_FILE_BYTES));
        second = KekropWeb.start(configWithMaxUploadSizePerFileBytes(SECOND_SERVER_MAX_FILE_BYTES));
        client = HttpClient.newHttpClient();

        long reportedByFirst = probe(first);
        long reportedBySecond = probe(second);

        // The property a static, JVM-wide anchor could not have delivered: nothing is silently
        // swapped
        // between the two coexisting instances - each request carries its own server's own config.
        assertThat(reportedByFirst).isEqualTo(FIRST_SERVER_MAX_FILE_BYTES);
        assertThat(reportedBySecond).isEqualTo(SECOND_SERVER_MAX_FILE_BYTES);
        assertThat(reportedByFirst).isNotEqualTo(reportedBySecond);
    }

    private long probe(@NotNull KekropWeb web) throws Exception {
        HttpResponse<String> response =
                client.send(
                        HttpRequest.newBuilder(
                                        URI.create(
                                                "http://localhost:"
                                                        + web.port()
                                                        + EndToEndRouteRegistrar.CONFIG_PROBE_PATH))
                                .build(),
                        HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(200);
        EndToEndRouteRegistrar.ConfigProbeResult result =
                KekropJson.readValue(
                        response.body(), EndToEndRouteRegistrar.ConfigProbeResult.class);
        return result.maxUploadSizePerFileBytes();
    }

    private static @NotNull KekropWebConfig configWithMaxUploadSizePerFileBytes(
            long maxUploadSizePerFileBytes) {
        return KekropWebConfig.builder()
                .port(0)
                .maxUploadSizePerFileBytes(maxUploadSizePerFileBytes)
                .build();
    }
}
