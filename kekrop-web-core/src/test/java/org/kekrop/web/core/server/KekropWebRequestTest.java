package org.kekrop.web.core.server;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;
import org.kekrop.web.core.config.KekropWebConfig;
import org.kekrop.web.core.route.HttpVerb;

/**
 * Happy-path coverage for {@link KekropWebRequest} — a plain data carrier, so these tests construct it
 * directly with hand-built plain values rather than a live Jetty request (see the class's own Javadoc
 * for why it holds no Jetty type at all).
 *
 * <p>Pins {@code WEB-CORE-REQUEST-1}.
 */
class KekropWebRequestTest {

    /**
     * A per-file upload limit distinct from {@link KekropWebConfig#DEFAULT_MAX_UPLOAD_SIZE_PER_FILE_BYTES}
     * in both directions, so {@link #configReturnsTheServersOwnLiveConfig()} cannot pass by accident
     * against the framework's own default (the oracle requirement).
     */
    private static final long DISTINCTIVE_MAX_FILE_BYTES = 4_242_424L;

    @Test
    void exposesVerbPathAndPathVariables() {
        KekropWebRequest request =
                newRequest(
                        HttpVerb.GET,
                        "/users/42",
                        Map.of("id", "42"),
                        Map.of(),
                        Map.of(),
                        Map.of());

        assertThat(request.verb()).isEqualTo(HttpVerb.GET);
        assertThat(request.path()).isEqualTo("/users/42");
        assertThat(request.pathVariables()).containsExactly(Map.entry("id", "42"));
    }

    @Test
    void queryParamReturnsFirstValueAndQueryParamsReturnsAll() {
        KekropWebRequest request =
                newRequest(
                        HttpVerb.GET,
                        "/search",
                        Map.of(),
                        Map.of("tag", List.of("java", "web")),
                        Map.of(),
                        Map.of());

        assertThat(request.queryParam("tag")).isEqualTo("java");
        assertThat(request.queryParams("tag")).containsExactly("java", "web");
        assertThat(request.queryParam("missing")).isNull();
        assertThat(request.queryParams("missing")).isEmpty();
    }

    @Test
    void headerLookupIsCaseInsensitive() {
        KekropWebRequest request =
                newRequest(
                        HttpVerb.POST,
                        "/items",
                        Map.of(),
                        Map.of(),
                        Map.of("content-type", List.of("application/json")),
                        Map.of());

        assertThat(request.header("Content-Type")).isEqualTo("application/json");
        assertThat(request.header("CONTENT-TYPE")).isEqualTo("application/json");
        assertThat(request.contentType()).isEqualTo("application/json");
        assertThat(request.headers("content-type")).containsExactly("application/json");
        assertThat(request.header("x-missing")).isNull();
    }

    @Test
    void cookieLookupIsExactMatch() {
        KekropWebRequest request =
                newRequest(
                        HttpVerb.GET,
                        "/",
                        Map.of(),
                        Map.of(),
                        Map.of(),
                        Map.of("session", "abc123"));

        assertThat(request.cookie("session")).isEqualTo("abc123");
        assertThat(request.cookie("Session")).isNull();
    }

    @Test
    void exposesBodyStreamAndRemoteAddress() throws Exception {
        try (InputStream body = new ByteArrayInputStream("hello".getBytes())) {
            KekropWebRequest request =
                    new KekropWebRequest(
                            HttpVerb.POST,
                            "/echo",
                            "/echo",
                            Map.of(),
                            Map.of(),
                            Map.of(),
                            Map.of(),
                            body,
                            "127.0.0.1",
                            defaultConfig(),
                            null);

            // request.body() exposes the SAME stream already owned by the outer try block above;
            // wrapping this read too costs nothing (ByteArrayInputStream#close is a documented
            // no-op,
            // idempotent per the Closeable contract) and keeps every InputStream read here
            // consistent.
            try (InputStream exposedBody = request.body()) {
                assertThat(exposedBody.readAllBytes()).isEqualTo("hello".getBytes());
            }
            assertThat(request.remoteAddress()).isEqualTo("127.0.0.1");
        }
    }

    /**
     * Oracle for {@code scheme()} ({@code WEB-CORE-PROXY-11}) — {@code null} unless a trusted proxy declared one, plain data carried straight through.
     */
    @Test
    void schemeIsNullByDefaultAndCarriesWhateverWasResolved() {
        KekropWebRequest withoutScheme =
                new KekropWebRequest(
                        HttpVerb.GET,
                        "/",
                        "/",
                        Map.of(),
                        Map.of(),
                        Map.of(),
                        Map.of(),
                        InputStream.nullInputStream(),
                        "127.0.0.1",
                        defaultConfig(),
                        null);
        KekropWebRequest withScheme =
                new KekropWebRequest(
                        HttpVerb.GET,
                        "/",
                        "/",
                        Map.of(),
                        Map.of(),
                        Map.of(),
                        Map.of(),
                        InputStream.nullInputStream(),
                        "127.0.0.1",
                        defaultConfig(),
                        "https");

        assertThat(withoutScheme.scheme()).isNull();
        assertThat(withScheme.scheme()).isEqualTo("https");
    }

    @Test
    void configReturnsTheServersOwnLiveConfig() {
        KekropWebConfig distinctiveConfig =
                configWithMaxUploadSizePerFileBytes(DISTINCTIVE_MAX_FILE_BYTES);
        KekropWebRequest request =
                new KekropWebRequest(
                        HttpVerb.POST,
                        "/upload",
                        "/upload",
                        Map.of(),
                        Map.of(),
                        Map.of(),
                        Map.of(),
                        InputStream.nullInputStream(),
                        "127.0.0.1",
                        distinctiveConfig,
                        null);

        assertThat(request.config().maxUploadSizePerFileBytes())
                .isEqualTo(DISTINCTIVE_MAX_FILE_BYTES)
                .isNotEqualTo(KekropWebConfig.DEFAULT_MAX_UPLOAD_SIZE_PER_FILE_BYTES);
    }

    private static @NotNull KekropWebRequest newRequest(
            @NotNull HttpVerb verb,
            @NotNull String path,
            @NotNull Map<String, String> pathVariables,
            @NotNull Map<String, List<String>> queryParams,
            @NotNull Map<String, List<String>> headers,
            @NotNull Map<String, String> cookies) {
        return new KekropWebRequest(
                verb,
                path,
                path,
                pathVariables,
                queryParams,
                headers,
                cookies,
                InputStream.nullInputStream(),
                "127.0.0.1",
                defaultConfig(),
                null);
    }

    private static @NotNull KekropWebConfig defaultConfig() {
        return configWithMaxUploadSizePerFileBytes(
                KekropWebConfig.DEFAULT_MAX_UPLOAD_SIZE_PER_FILE_BYTES);
    }

    private static @NotNull KekropWebConfig configWithMaxUploadSizePerFileBytes(
            long maxUploadSizePerFileBytes) {
        return KekropWebConfig.builder()
                .port(0)
                .maxUploadSizePerFileBytes(maxUploadSizePerFileBytes)
                .build();
    }

    @Test
    @SuppressWarnings("DataFlowIssue")
    void aNullNameIsANullPointerExceptionOnEveryLookup() {
        KekropWebRequest request =
                newRequest(HttpVerb.GET, "/", Map.of(), Map.of(), Map.of(), Map.of());

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> request.queryParam(null))
                .isInstanceOf(NullPointerException.class);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> request.queryParams(null))
                .isInstanceOf(NullPointerException.class);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> request.header(null))
                .isInstanceOf(NullPointerException.class);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> request.headers(null))
                .isInstanceOf(NullPointerException.class);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> request.cookie(null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void queryParameterNamesAreMatchedExactly() {
        KekropWebRequest request =
                newRequest(
                        HttpVerb.GET,
                        "/",
                        Map.of(),
                        Map.of("Tag", List.of("a")),
                        Map.of(),
                        Map.of());

        assertThat(request.queryParam("Tag")).isEqualTo("a");
        assertThat(request.queryParam("tag")).isNull();
    }
}
