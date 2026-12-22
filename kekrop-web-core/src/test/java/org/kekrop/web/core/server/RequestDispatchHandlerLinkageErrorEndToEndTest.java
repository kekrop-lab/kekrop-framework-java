package org.kekrop.web.core.server;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.URI;
import java.net.URL;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.web.core.config.KekropWebConfig;
import org.kekrop.web.core.route.HttpVerb;
import org.kekrop.web.core.route.RouteTable;

/**
 * The oracle that a {@link LinkageError} raised inside a matched {@link KekropWebHandler} does
 * not escape {@link RequestDispatchHandler} unrecorded. This is deliberately NOT a test of the status code
 * alone — a bare {@code 500} is answered either way, since an escaped {@link Error} reaches Jetty's own
 * default handling, which itself answers a bare {@code 500}. What this oracle checks is what the
 * framework itself RECORDS ({@code WEB-CORE-DISPATCH-5}): a {@code WARN} line, logged through
 * {@code KekropLogger}, naming the verb, the path and the throwable, and an access-log line for the
 * request rather than none at all.
 *
 * <p>{@link NoSuchMethodError} stands in for the real case (the six unexplained {@code 500}s,
 * caused by a generated dispatcher calling a constructor descriptor that does not exist) - it
 * is a faithful, deliberately triggerable {@link LinkageError} subtype, exactly the family WEB-CORE-DISPATCH-5 names.
 *
 * <p>Uses the same test-scoped {@code META-INF/services} override {@code ApiDocumentEndToEndTest}
 * establishes, rather than adding a route to the shared {@link EndToEndRouteRegistrar} fixture every other
 * end-to-end test in this module also uses - this test's own route registrar is visible only to this test.
 */
class RequestDispatchHandlerLinkageErrorEndToEndTest {

    private static final @NotNull String LINKAGE_ERROR_PATH = "/linkage-error-probe";
    private static final @NotNull String ROUTE_REGISTRAR_SERVICE_NAME =
            "META-INF/services/" + KekropWebRouteRegistrar.class.getName();

    private @Nullable KekropWeb web;

    @AfterEach
    void stopServer() {
        if (web != null) {
            web.close();
        }
    }

    private static @NotNull KekropWebConfig configWithAccessLogEnabled() {
        return KekropWebConfig.builder().port(0).accessLogEnabled(true).build();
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

    @Test
    void aLinkageErrorRaisedInsideAHandlerIsRecordedByTheFrameworkNotOnlyAnsweredAsA500(
            @TempDir Path tempDir) throws Exception {
        Path serviceFile = tempDir.resolve("linkage-error-registrar-provider");
        Files.write(serviceFile, List.of(LinkageErrorRegistrar.class.getName()));
        URL serviceUrl = serviceFile.toUri().toURL();
        OverrideClassLoader loader =
                new OverrideClassLoader(
                        getClass().getClassLoader(),
                        Map.of(ROUTE_REGISTRAR_SERVICE_NAME, serviceUrl));
        CapturingLog log = new CapturingLog();

        web = KekropWeb.prepare(configWithAccessLogEnabled(), loader);
        web.open();

        HttpResponse<String> response;
        try (HttpClient client = HttpClient.newHttpClient()) {
            response =
                    client.send(
                            HttpRequest.newBuilder(uri(LINKAGE_ERROR_PATH)).build(),
                            HttpResponse.BodyHandlers.ofString());
        }

        assertThat(response.statusCode())
                .as(
                        "the client still sees an ordinary 500 - the point is what the framework "
                                + "records, not the wire status")
                .isEqualTo(500);
        assertThat(response.body())
                .as(
                        "nothing internal about the LinkageError leaks into the response (WEB-CORE-DISPATCH-5)")
                .doesNotContain("NoSuchMethodError")
                .doesNotContain("deliberate test failure");

        assertThat(log.warnings)
                .as(
                        "a LinkageError raised inside a handler must produce exactly one warn() line naming "
                                + "the verb, the path and the throwable - the framework must not stay silent")
                .hasSize(1);
        String warning = log.warnings.getFirst();
        assertThat(warning)
                .contains("GET")
                .contains(LINKAGE_ERROR_PATH)
                .contains("NoSuchMethodError")
                .contains("deliberate test failure");

        // The access-log line is appended by the server thread, possibly after the client has the
        // response: wait (bounded) for it instead of reading the list once.
        Await.until(
                () -> log.infos.stream().anyMatch(line -> line.contains(LINKAGE_ERROR_PATH)),
                5_000);
        assertThat(log.infos)
                .as(
                        "an access-log line must still be emitted for a request that died this way - today "
                                + "there is none, which is half of why the original failure was invisible")
                .anyMatch(line ->
                        line.contains("GET")
                                && line.contains(LINKAGE_ERROR_PATH)
                                && line.contains("500"));
    }

    /**
     * A test-only {@link KekropWebRouteRegistrar} registering one route whose handler throws a
     * {@link NoSuchMethodError} - discovered only through the test-scoped {@code META-INF/services}
     * override above, never through this module's own real, shared test classpath.
     */
    public static final class LinkageErrorRegistrar implements KekropWebRouteRegistrar {
        @Override
        public void register(@NotNull RouteTable.Builder<KekropWebHandler> routes) {
            routes.route(
                    LINKAGE_ERROR_PATH, HttpVerb.GET, LinkageErrorRegistrar::throwLinkageError);
        }

        // Both parameters are required to match the KekropWebHandler functional interface signature
        // (referenced via method reference above), but this handler always throws unconditionally.
        @SuppressWarnings("unused")
        private static void throwLinkageError(
                @NotNull KekropWebRequest request, @NotNull KekropWebResponse response) {
            // NoSuchMethodError is a LinkageError - the exact family a mismatched generated
            // dispatcher
            // produces; a faithful, deliberately triggerable stand-in for the real case.
            throw new NoSuchMethodError("deliberate test failure - simulated codegen mismatch");
        }
    }

    /**
     * A class loader serving a caller-supplied URL for exactly one overridden resource name, delegating to
     * the parent for every other name - the identical shape {@code ApiDocumentEndToEndTest}'s own
     * {@code OverrideClassLoader} already establishes, narrowed to the single override this test needs.
     */
    private static final class OverrideClassLoader extends ClassLoader {
        private final @NotNull Map<@NotNull String, @NotNull URL> overrides;

        OverrideClassLoader(
                @NotNull ClassLoader parent,
                @NotNull Map<@NotNull String, @NotNull URL> overrides) {
            super(parent);
            this.overrides = overrides;
        }

        @Override
        public @NotNull Enumeration<URL> getResources(String name) throws IOException {
            URL override = overrides.get(name);
            if (override != null) {
                return Collections.enumeration(Collections.singletonList(override));
            }
            return super.getResources(name);
        }
    }
}
