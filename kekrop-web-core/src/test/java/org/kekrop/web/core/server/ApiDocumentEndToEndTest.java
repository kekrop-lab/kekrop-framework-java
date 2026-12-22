package org.kekrop.web.core.server;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.URI;
import java.net.URL;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.web.core.config.KekropWebConfig;
import org.kekrop.web.core.document.ApiDocumentAssembler;
import org.kekrop.web.core.problem.ProblemDetails;
import org.kekrop.web.core.route.DuplicateRouteException;
import org.kekrop.web.core.route.HttpVerb;
import org.kekrop.web.core.route.RouteTable;

/**
 * The oracle for (optionally serving the generated OpenAPI document over HTTP,
 * {@code WEB-CORE-DOCUMENT-11}) and its AsyncAPI sibling: off-by-default with
 * no trace of either route when off, the SAME route-table duplicate check a consumer route already
 * gets, each merge running exactly once at {@code KekropWeb#prepare} time rather than per request, and
 * a merge failure at startup logged and answered as a plain {@code 500} rather than aborting the server
 * or vanishing into a silent {@code 404} — one flag gates both documents, proven directly rather than
 * merely asserted by checking both paths against the identical flag value in the off/on cases below.
 *
 * <p>Pins {@code WEB-CORE-DOCUMENT-6}, {@code WEB-CORE-DOCUMENT-12}, {@code WEB-CORE-DOCUMENT-13},
 * {@code WEB-CORE-DOCUMENT-21}, {@code WEB-CORE-CONFIG-14}.
 */
class ApiDocumentEndToEndTest {

    private static final String OPENAPI_RESOURCES_ROOT_NAME = "META-INF/kekrop/openapi";
    private static final String ASYNCAPI_RESOURCES_ROOT_NAME = "META-INF/kekrop/asyncapi";
    private static final String ROUTE_REGISTRAR_SERVICE_NAME =
            "META-INF/services/" + KekropWebRouteRegistrar.class.getName();

    private @Nullable KekropWeb web;

    @AfterEach
    void stopServer() {
        // A couple of tests below (the duplicate-route-collision case) never get past prepare() -
        // web
        // stays null for the whole test, and there is nothing to stop.
        if (web != null) {
            web.close();
        }
    }

    private static byte @NotNull [] openApiBytes(@NotNull ClassLoader loader) {
        return ApiDocumentAssembler.assembleOpenApi(
                loader,
                KekropWebConfig.DEFAULT_API_DOCUMENT_TITLE,
                KekropWebConfig.DEFAULT_API_DOCUMENT_VERSION);
    }

    private static byte @NotNull [] asyncApiBytes(@NotNull ClassLoader loader) {
        return ApiDocumentAssembler.assembleAsyncApi(
                loader,
                KekropWebConfig.DEFAULT_API_DOCUMENT_TITLE,
                KekropWebConfig.DEFAULT_API_DOCUMENT_VERSION);
    }

    private static @NotNull KekropWebConfig configWith(boolean apiDocumentServedOverHttp) {
        return configWith(
                apiDocumentServedOverHttp,
                KekropWebConfig.DEFAULT_API_DOCUMENT_TITLE,
                KekropWebConfig.DEFAULT_API_DOCUMENT_VERSION);
    }

    private static @NotNull KekropWebConfig configWith(
            boolean apiDocumentServedOverHttp, @NotNull String title, @NotNull String version) {
        return KekropWebConfig.builder()
                .port(0)
                .apiDocumentServedOverHttp(apiDocumentServedOverHttp)
                .apiDocumentTitle(title)
                .apiDocumentVersion(version)
                .build();
    }

    // KekropWeb.prepare(...) below always throws before ever completing construction (the caller
    // asserts on the thrown exception) - the try body is never reached in this test, but a
    // genuinely-returned instance would still be closed here rather than leaked.
    @SuppressWarnings({"try", "EmptyTryBlock"})
    private static void prepareAndDiscard(@NotNull ClassLoader loader) throws Exception {
        try (KekropWeb ignored = KekropWeb.prepare(configWith(true), loader)) {
            // Never reached: prepare() above always throws before returning, in this test.
        }
    }

    private @NotNull URI uri(@NotNull String path) {
        return URI.create(
                "http://localhost:"
                        + Objects.requireNonNull(
                                        web,
                                        "uri() must only be called after web has been prepared")
                                .port()
                        + path);
    }

    // ------------------------------------------------------------------------------------------------
    // Off by default: no trace of the route at all (an ordinary 404, never a 403).
    // ------------------------------------------------------------------------------------------------

    @Test
    void offTheDocumentPathDoesNotExistAtAllAndIsAnOrdinary404NeverA403() throws Exception {
        web = KekropWeb.start(configWith(false));

        try (HttpClient client = HttpClient.newHttpClient()) {
            for (String path :
                    List.of(KekropWeb.OPENAPI_DOCUMENT_PATH, KekropWeb.ASYNCAPI_DOCUMENT_PATH)) {
                HttpResponse<String> response =
                        client.send(
                                HttpRequest.newBuilder(uri(path)).build(),
                                HttpResponse.BodyHandlers.ofString());

                assertThat(response.statusCode()).isEqualTo(404);
                assertThat(response.headers().firstValue("Content-Type"))
                        .hasValue("application/problem+json; charset=UTF-8");
                assertThat(response.body()).contains("\"status\":404");
            }
        }
    }

    // ------------------------------------------------------------------------------------------------
    // On, through the real public start(config) path (no test-only classloader), against this
    // module's
    // own real test classpath - which carries no fragments (kekrop-web-handler is not a dependency
    // of
    // this module), so the merge produces the valid empty document ApiDocumentAssembler itself
    // documents.
    // ------------------------------------------------------------------------------------------------

    @Test
    void onServesTheMergedDocumentThroughTheRealPublicStartPath() throws Exception {
        web = KekropWeb.start(configWith(true));

        try (HttpClient client = HttpClient.newHttpClient()) {
            HttpResponse<byte[]> openApiResponse =
                    client.send(
                            HttpRequest.newBuilder(uri(KekropWeb.OPENAPI_DOCUMENT_PATH)).build(),
                            HttpResponse.BodyHandlers.ofByteArray());
            assertThat(openApiResponse.statusCode()).isEqualTo(200);
            assertThat(openApiResponse.headers().firstValue("Content-Type"))
                    .hasValue("application/json; charset=UTF-8");
            assertThat(openApiResponse.body())
                    .isEqualTo(openApiBytes(Thread.currentThread().getContextClassLoader()));

            HttpResponse<byte[]> asyncApiResponse =
                    client.send(
                            HttpRequest.newBuilder(uri(KekropWeb.ASYNCAPI_DOCUMENT_PATH)).build(),
                            HttpResponse.BodyHandlers.ofByteArray());
            assertThat(asyncApiResponse.statusCode()).isEqualTo(200);
            assertThat(asyncApiResponse.headers().firstValue("Content-Type"))
                    .hasValue("application/json; charset=UTF-8");
            assertThat(asyncApiResponse.body())
                    .isEqualTo(asyncApiBytes(Thread.currentThread().getContextClassLoader()));
        }
    }

    // WEB-CORE-DOCUMENT-6 / WEB-CORE-DOCUMENT-21 / WEB-CORE-CONFIG-14: the served documents lead
    // with the spec
    // version and the info, taken from the configuration; unset settings serve API / unversioned.
    @Test
    void theServedDocumentsCarryTheSpecVersionAndTheDefaultInfoWhenTheSettingsAreUnset()
            throws Exception {
        web = KekropWeb.start(configWith(true));

        try (HttpClient client = HttpClient.newHttpClient()) {
            String openApi =
                    client.send(
                                    HttpRequest.newBuilder(uri(KekropWeb.OPENAPI_DOCUMENT_PATH))
                                            .build(),
                                    HttpResponse.BodyHandlers.ofString())
                            .body();
            String asyncApi =
                    client.send(
                                    HttpRequest.newBuilder(uri(KekropWeb.ASYNCAPI_DOCUMENT_PATH))
                                            .build(),
                                    HttpResponse.BodyHandlers.ofString())
                            .body();

            assertThat(openApi)
                    .startsWith(
                            "{\"openapi\":\"3.1.1\",\"info\":{\"title\":\"API\",\"version\":\"unversioned\"},\"paths\":");
            assertThat(asyncApi)
                    .startsWith(
                            "{\"asyncapi\":\"3.1.0\",\"info\":{\"title\":\"API\",\"version\":\"unversioned\"},\"channels\":");
        }
    }

    @Test
    void theServedDocumentsCarryTheConfiguredTitleAndVersionIdenticallyInBoth() throws Exception {
        web = KekropWeb.start(configWith(true, "Shop API", "3.4.5"));

        try (HttpClient client = HttpClient.newHttpClient()) {
            String openApi =
                    client.send(
                                    HttpRequest.newBuilder(uri(KekropWeb.OPENAPI_DOCUMENT_PATH))
                                            .build(),
                                    HttpResponse.BodyHandlers.ofString())
                            .body();
            String asyncApi =
                    client.send(
                                    HttpRequest.newBuilder(uri(KekropWeb.ASYNCAPI_DOCUMENT_PATH))
                                            .build(),
                                    HttpResponse.BodyHandlers.ofString())
                            .body();

            String info = "\"info\":{\"title\":\"Shop API\",\"version\":\"3.4.5\"";
            assertThat(openApi).startsWith("{\"openapi\":\"3.1.1\"," + info);
            assertThat(asyncApi).startsWith("{\"asyncapi\":\"3.1.0\"," + info);
        }
    }

    // ------------------------------------------------------------------------------------------------
    // The merge runs exactly once, at prepare time - never re-derived per request.
    // ------------------------------------------------------------------------------------------------

    @Test
    void
            theMergedDocumentIsAssembledExactlyOnceAtPrepareTimeAndTheIdenticalBytesAreServedOnEveryRequest(
                    @TempDir Path tempDir) throws Exception {
        URL fragmentsRoot =
                writeFragment(
                        tempDir,
                        "UserController.get.json",
                        "{\"paths\": {\"/users\": {\"get\": {\"operationId\": \"list-users\"}}}}");
        byte[] expected =
                openApiBytes(
                        new OverrideClassLoader(
                                getClass().getClassLoader(),
                                Map.of(OPENAPI_RESOURCES_ROOT_NAME, fragmentsRoot)));

        OverrideClassLoader loader =
                new OverrideClassLoader(
                        getClass().getClassLoader(),
                        Map.of(OPENAPI_RESOURCES_ROOT_NAME, fragmentsRoot));
        web = KekropWeb.prepare(configWith(true), loader);
        web.open();

        try (HttpClient client = HttpClient.newHttpClient()) {
            for (int i = 0; i < 3; i++) {
                HttpResponse<byte[]> response =
                        client.send(
                                HttpRequest.newBuilder(uri(KekropWeb.OPENAPI_DOCUMENT_PATH))
                                        .build(),
                                HttpResponse.BodyHandlers.ofByteArray());
                assertThat(response.statusCode()).isEqualTo(200);
                assertThat(response.body()).isEqualTo(expected);
            }
        }
        assertThat(loader.hitCount(OPENAPI_RESOURCES_ROOT_NAME))
                .as(
                        "the classpath scan behind the merge must run exactly once, at prepare() time, "
                                + "never once per request")
                .isEqualTo(1);
    }

    // ------------------------------------------------------------------------------------------------
    // A merge failure at startup: logged, does not abort prepare()/open(), and every request
    // answers a
    // plain 500 leaking nothing internal - never a silent 404, and never taking the server down.
    // ------------------------------------------------------------------------------------------------

    @Test
    void aMergeFailureAtStartupIsLoggedAndAnswersAPlain500OnEveryRequestWithoutAbortingStartup(
            @TempDir Path tempDir) throws Exception {
        URL brokenFragmentsRoot =
                writeFragment(tempDir, "broken.json", "{{{ this is not valid JSON");
        OverrideClassLoader loader =
                new OverrideClassLoader(
                        getClass().getClassLoader(),
                        Map.of(OPENAPI_RESOURCES_ROOT_NAME, brokenFragmentsRoot));
        CapturingLog log = new CapturingLog();

        assertThatCode(
                        () -> {
                            web = KekropWeb.prepare(configWith(true), loader);
                            web.open();
                        })
                .as(
                        "a broken document must not take the whole server down - it is merely a convenience")
                .doesNotThrowAnyException();

        assertThat(log.warnings)
                .as("the failure must be logged in full, exactly once, at startup")
                .hasSize(1);
        assertThat(log.warnings.getFirst()).contains(KekropWeb.OPENAPI_DOCUMENT_PATH);

        try (HttpClient client = HttpClient.newHttpClient()) {
            for (int i = 0; i < 2; i++) {
                HttpResponse<String> response =
                        client.send(
                                HttpRequest.newBuilder(uri(KekropWeb.OPENAPI_DOCUMENT_PATH))
                                        .build(),
                                HttpResponse.BodyHandlers.ofString());
                assertThat(response.statusCode())
                        .as(
                                "silently serving nothing (a 404) is exactly as wrong as taking the server down")
                        .isEqualTo(500);
                assertThat(response.headers().firstValue("Content-Type"))
                        .hasValue("application/problem+json; charset=UTF-8");
                assertThat(response.body())
                        .contains(ProblemDetails.GENERIC_INTERNAL_SERVER_ERROR_DETAIL);
                assertThat(response.body())
                        .as(
                                "nothing internal about the broken fragment may leak into the response (WEB-CORE-DISPATCH-4)")
                        .doesNotContain("this is not valid JSON")
                        .doesNotContainIgnoringCase("ApiDocumentMergeException");
            }
        }
    }

    // ------------------------------------------------------------------------------------------------
    // The AsyncAPI merge runs exactly once too, at prepare time - the sibling of the
    // OpenAPI once-only test above, mirrored rather than re-derived.
    // ------------------------------------------------------------------------------------------------

    @Test
    void
            theMergedAsyncApiDocumentIsAssembledExactlyOnceAtPrepareTimeAndTheIdenticalBytesAreServedOnEveryRequest(
                    @TempDir Path tempDir) throws Exception {
        URL fragmentsRoot =
                writeAsyncApiFragment(
                        tempDir,
                        "ChatSocket.json",
                        "{\"channels\": {\"com.example.ChatSocket\": {\"address\": \"/chat\"}}, "
                                + "\"operations\": {\"com.example.ChatSocket:send\": {\"action\": \"send\", "
                                + "\"channel\": {\"$ref\": \"#/channels/com.example.ChatSocket\"}}}}");
        byte[] expected =
                asyncApiBytes(
                        new OverrideClassLoader(
                                getClass().getClassLoader(),
                                Map.of(ASYNCAPI_RESOURCES_ROOT_NAME, fragmentsRoot)));

        OverrideClassLoader loader =
                new OverrideClassLoader(
                        getClass().getClassLoader(),
                        Map.of(ASYNCAPI_RESOURCES_ROOT_NAME, fragmentsRoot));
        web = KekropWeb.prepare(configWith(true), loader);
        web.open();

        try (HttpClient client = HttpClient.newHttpClient()) {
            for (int i = 0; i < 3; i++) {
                HttpResponse<byte[]> response =
                        client.send(
                                HttpRequest.newBuilder(uri(KekropWeb.ASYNCAPI_DOCUMENT_PATH))
                                        .build(),
                                HttpResponse.BodyHandlers.ofByteArray());
                assertThat(response.statusCode()).isEqualTo(200);
                assertThat(response.body()).isEqualTo(expected);
                assertThat(new String(response.body(), java.nio.charset.StandardCharsets.UTF_8))
                        .contains("\"address\":\"/chat\"", "\"action\":\"send\"");
            }
        }
        assertThat(loader.hitCount(ASYNCAPI_RESOURCES_ROOT_NAME))
                .as(
                        "the classpath scan behind the AsyncAPI merge must run exactly once, at prepare() time, "
                                + "never once per request")
                .isEqualTo(1);
    }

    // ------------------------------------------------------------------------------------------------
    // A broken AsyncAPI fragment fails independently of the OpenAPI route - the sibling of
    // the merge-failure test above.
    // ------------------------------------------------------------------------------------------------

    @Test
    void
            anAsyncApiMergeFailureAtStartupIsLoggedAndAnswersAPlain500OnEveryRequestWithoutAbortingStartup(
                    @TempDir Path tempDir) throws Exception {
        URL brokenFragmentsRoot =
                writeAsyncApiFragment(tempDir, "broken.json", "{{{ this is not valid JSON");
        OverrideClassLoader loader =
                new OverrideClassLoader(
                        getClass().getClassLoader(),
                        Map.of(ASYNCAPI_RESOURCES_ROOT_NAME, brokenFragmentsRoot));
        CapturingLog log = new CapturingLog();

        assertThatCode(
                        () -> {
                            web = KekropWeb.prepare(configWith(true), loader);
                            web.open();
                        })
                .as(
                        "a broken document must not take the whole server down - it is merely a convenience")
                .doesNotThrowAnyException();

        assertThat(log.warnings)
                .as("the failure must be logged in full, exactly once, at startup")
                .hasSize(1);
        assertThat(log.warnings.getFirst()).contains(KekropWeb.ASYNCAPI_DOCUMENT_PATH);

        try (HttpClient client = HttpClient.newHttpClient()) {
            HttpResponse<String> response =
                    client.send(
                            HttpRequest.newBuilder(uri(KekropWeb.ASYNCAPI_DOCUMENT_PATH)).build(),
                            HttpResponse.BodyHandlers.ofString());
            assertThat(response.statusCode())
                    .as(
                            "silently serving nothing (a 404) is exactly as wrong as taking the server down")
                    .isEqualTo(500);
            assertThat(response.headers().firstValue("Content-Type"))
                    .hasValue("application/problem+json; charset=UTF-8");
            assertThat(response.body())
                    .contains(ProblemDetails.GENERIC_INTERNAL_SERVER_ERROR_DETAIL);
            assertThat(response.body())
                    .as(
                            "nothing internal about the broken fragment may leak into the response (WEB-CORE-DISPATCH-4)")
                    .doesNotContain("this is not valid JSON")
                    .doesNotContainIgnoringCase("ApiDocumentMergeException");

            // The independence claim (KekropWeb's own class Javadoc: "the two documents fail
            // independently")
            // is proven directly here, not merely inferred from reading two separate try/catch
            // blocks: the
            // SAME broken-AsyncAPI-fragment run must still answer the OpenAPI route normally. This
            // loader
            // overrides only ASYNCAPI_RESOURCES_ROOT_NAME and delegates every other resource lookup
            // (including the OpenAPI fragment root) to the real test classpath, which carries no
            // OpenAPI
            // fragments - so assembleOpenApi's own documented empty-document bytes is the expected
            // body.
            HttpResponse<byte[]> openApiResponse =
                    client.send(
                            HttpRequest.newBuilder(uri(KekropWeb.OPENAPI_DOCUMENT_PATH)).build(),
                            HttpResponse.BodyHandlers.ofByteArray());
            assertThat(openApiResponse.statusCode())
                    .as("a broken AsyncAPI fragment must not disable the OpenAPI route")
                    .isEqualTo(200);
            assertThat(openApiResponse.body()).isEqualTo(openApiBytes(loader));
        }
    }

    // ------------------------------------------------------------------------------------------------
    // A consumer declaring the identical path gets the ordinary route-table build error, never a
    // silent shadow in either direction.
    // ------------------------------------------------------------------------------------------------

    @Test
    void
            aConsumerRegisteringTheIdenticalPathGetsTheOrdinaryDuplicateRouteExceptionNeverASilentShadow(
                    @TempDir Path tempDir) throws IOException {
        Path serviceFile = tempDir.resolve("conflicting-registrar-provider");
        Files.write(serviceFile, List.of(ConflictingRegistrar.class.getName()));
        URL serviceUrl = serviceFile.toUri().toURL();
        OverrideClassLoader loader =
                new OverrideClassLoader(
                        getClass().getClassLoader(),
                        Map.of(ROUTE_REGISTRAR_SERVICE_NAME, serviceUrl));

        assertThatThrownBy(() -> prepareAndDiscard(loader))
                .isInstanceOf(DuplicateRouteException.class)
                .hasMessageContaining(KekropWeb.OPENAPI_DOCUMENT_PATH);
    }

    /**
     * A test-only {@link KekropWebRouteRegistrar} deliberately claiming the same path {@link
     * KekropWeb#OPENAPI_DOCUMENT_PATH} registers, discovered only through the test-scoped {@code
     * META-INF/services} override above - never through this module's own real, shared test classpath.
     */
    public static final class ConflictingRegistrar implements KekropWebRouteRegistrar {
        @Override
        public void register(@NotNull RouteTable.Builder<KekropWebHandler> routes) {
            routes.route(
                    KekropWeb.OPENAPI_DOCUMENT_PATH,
                    HttpVerb.GET,
                    (request, response) -> response.writeEmpty());
        }
    }

    @NotNull
    private static URL writeFragment(
            @NotNull Path tempDir, @NotNull String fileName, @NotNull String content)
            throws IOException {
        Path fragmentDir = tempDir.resolve("META-INF/kekrop/openapi");
        Files.createDirectories(fragmentDir);
        Files.writeString(fragmentDir.resolve(fileName), content, StandardCharsets.UTF_8);
        return fragmentDir.toUri().toURL();
    }

    @NotNull
    private static URL writeAsyncApiFragment(
            @NotNull Path tempDir, @NotNull String fileName, @NotNull String content)
            throws IOException {
        Path fragmentDir = tempDir.resolve("META-INF/kekrop/asyncapi");
        Files.createDirectories(fragmentDir);
        Files.writeString(fragmentDir.resolve(fileName), content, StandardCharsets.UTF_8);
        return fragmentDir.toUri().toURL();
    }

    /**
     * A class loader serving a caller-supplied URL for each named resource-lookup, counting how many
     * times each override was actually consulted, and delegating to the parent for every other name —
     * the same shape {@code KekropDatabaseRegistrarDiscoveryTest}'s own {@code SingleServiceClassLoader}
     * already establishes (itself precedented across {@code kekrop-engine}/{@code kekrop-lifecycle}),
     * generalized from one override to a map so this one class serves both the fragment-root override
     * and the {@code META-INF/services} override this file's own tests need.
     */
    private static final class OverrideClassLoader extends ClassLoader {
        private final @NotNull Map<@NotNull String, @NotNull URL> overrides;
        private final @NotNull Map<@NotNull String, @NotNull AtomicInteger> hitCounts =
                new HashMap<>();

        OverrideClassLoader(
                @NotNull ClassLoader parent,
                @NotNull Map<@NotNull String, @NotNull URL> overrides) {
            super(parent);
            this.overrides = overrides;
            for (String name : overrides.keySet()) {
                hitCounts.put(name, new AtomicInteger());
            }
        }

        @Override
        public @NotNull Enumeration<URL> getResources(String name) throws IOException {
            URL override = overrides.get(name);
            if (override != null) {
                hitCounts.get(name).incrementAndGet();
                return Collections.enumeration(Collections.singletonList(override));
            }
            return super.getResources(name);
        }

        int hitCount(@NotNull String name) {
            AtomicInteger counter = hitCounts.get(name);
            return counter == null ? 0 : counter.get();
        }
    }

    @Test
    void anOpenApiMergeFailureNeverDisablesTheAsyncApiRouteAndTheLogNamesThePathAndTheRestartRemedy(
            @TempDir Path tempDir) throws Exception {
        URL brokenFragmentsRoot =
                writeFragment(tempDir, "broken.json", "{{{ this is not valid JSON");
        OverrideClassLoader loader =
                new OverrideClassLoader(
                        getClass().getClassLoader(),
                        Map.of(OPENAPI_RESOURCES_ROOT_NAME, brokenFragmentsRoot));
        CapturingLog log = new CapturingLog();

        web = KekropWeb.prepare(configWith(true), loader);
        web.open();

        assertThat(log.warnings).hasSize(1);
        assertThat(log.warnings.getFirst())
                .contains(KekropWeb.OPENAPI_DOCUMENT_PATH)
                .contains("will answer 500 for every request until the fragments are fixed");
        try (HttpClient client = HttpClient.newHttpClient()) {
            HttpResponse<String> openApi =
                    client.send(
                            HttpRequest.newBuilder(uri(KekropWeb.OPENAPI_DOCUMENT_PATH)).build(),
                            HttpResponse.BodyHandlers.ofString());
            HttpResponse<byte[]> asyncApi =
                    client.send(
                            HttpRequest.newBuilder(uri(KekropWeb.ASYNCAPI_DOCUMENT_PATH)).build(),
                            HttpResponse.BodyHandlers.ofByteArray());

            assertThat(openApi.statusCode()).isEqualTo(500);
            assertThat(asyncApi.statusCode()).isEqualTo(200);
            assertThat(asyncApi.body()).isEqualTo(asyncApiBytes(loader));
        }
    }
}
