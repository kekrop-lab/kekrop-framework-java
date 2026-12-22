package org.kekrop.web.handler.route;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.web.handler.route.DispatcherGeneratorTest.Harness;

/**
 * The generated dispatcher of a {@code @ConditionalGet} route, proven on real bytecode: the not-modified
 * outcome answers {@code 304} with the response's headers and no body and no {@code Content-Type}, any other
 * answer of the route is unchanged, a not-modified outcome of a route without the annotation answers
 * {@code 500}, and the build refuses the annotation on a route that is not a {@code @Get} or {@code @Head}
 * returning {@code Response<T>}.
 *
 * <p>The fixtures are real Java sources compiled by {@code javac} and read back through the model, so the
 * annotations and {@code Response} are the real ones; every generated class goes through the shared
 * {@code ClassFile.verify} helper (in {@code buildWriteAndVerifyGenerated}) before it is loaded.
 */
class ConditionalGetDispatcherGeneratorTest {

    private static final String TAG = "\"v1\"";

    /** The DTO the normal answer of every route carries. */
    private static final String DTO_SOURCE =
            """
            package com.example;
            public record Dto(String name) {
            }
            """;

    /** A generated and loaded controller: its harness and the registrar of the verb it was generated for. */
    private record Generated(@NotNull Harness harness, @NotNull String registrar) {

        @NotNull
        Harness.CapturedResponse call(@NotNull String verb, @NotNull String path) throws Exception {
            return harness.invokeRegistrar(
                    registrar,
                    harness.newRequest(verb, path, Map.of(), Map.of(), Map.of(), Map.of()));
        }
    }

    /** A controller compiled into {@code dir}, with its neighbors, ready to be generated. */
    private record Prepared(
            @NotNull Harness harness,
            @NotNull KekropPlainClass controller,
            @NotNull KekropClass<?>[] neighbors) {}

    @NotNull
    private static Prepared prepare(@NotNull Path dir, @NotNull String name, @NotNull String routes)
            throws Exception {
        Map<String, String> sources = new LinkedHashMap<>();
        sources.put("com.example.Dto", DTO_SOURCE);
        sources.put(
                "com.example." + name,
                """
                package com.example;
                import org.kekrop.web.*;
                import org.jetbrains.annotations.Nullable;
                public class %s {
                %s
                }
                """
                        .formatted(name, routes));
        Map<String, KekropClass<?>> compiled =
                DispatcherGeneratorTest.compileRecordsIntoDir(dir, sources);
        List<KekropClass<?>> neighbors = new ArrayList<>();
        for (Map.Entry<String, KekropClass<?>> entry : compiled.entrySet()) {
            if (!entry.getKey().equals("com.example." + name)) {
                neighbors.add(entry.getValue());
            }
        }
        return new Prepared(
                new Harness(dir),
                (KekropPlainClass) compiled.get("com.example." + name),
                neighbors.toArray(new KekropClass<?>[0]));
    }

    /** Generates, verifies through {@code ClassFile.verify} and loads the controller for one verb. */
    @NotNull
    private static Generated generate(
            @NotNull Path dir,
            @NotNull String name,
            @NotNull String routes,
            @NotNull HttpVerb verb,
            @NotNull String registrarVerb)
            throws Exception {
        Prepared prepared = prepare(dir, name, routes);
        Harness h = prepared.harness();
        h.generate(prepared.controller(), verb, prepared.neighbors());
        h.buildWriteAndVerifyGenerated();
        h.loadAll();
        return new Generated(h, "com.example." + name + "$" + registrarVerb + "KekropRegistrar");
    }

    @NotNull
    private static String bodyText(@NotNull Harness.CapturedResponse response) {
        return new String(response.body, StandardCharsets.UTF_8);
    }

    private static void assertBodilessNotModified(@NotNull Harness.CapturedResponse response) {
        assertThat(response.status).isEqualTo(304);
        assertThat(response.headers.get("ETag")).containsExactly(TAG);
        assertThat(response.headers.get("Cache-Control")).containsExactly("no-cache");
        assertThat(response.body).isEmpty();
        assertThat(response.streamedBody).isNull();
        assertThat(response.headers.keySet())
                .noneMatch(name -> name.equalsIgnoreCase("Content-Type"));
    }

    private static final String GET_ROUTES =
            """
            @Get("/items/revalidated") @ConditionalGet
            public static Response<Dto> revalidated() {
                return Response.<Dto>notModified("\\"v1\\"").header("Cache-Control", "no-cache");
            }
            @Get("/items/changed") @ConditionalGet
            public static Response<Dto> changed() {
                return Response.of(new Dto("a"));
            }
            """;

    private static final String HEAD_ROUTES =
            """
            @Head("/items/revalidated") @ConditionalGet
            public static Response<Dto> revalidated() {
                return Response.<Dto>notModified("\\"v1\\"").header("Cache-Control", "no-cache");
            }
            @Head("/items/changed") @ConditionalGet
            public static Response<Dto> changed() {
                return Response.of(new Dto("a"));
            }
            """;

    // Pins WEB-HANDLER-DISPATCHER-15.
    @Test
    @DisplayName(
            "a @Get @ConditionalGet route returning the not-modified outcome answers 304 with its ETag and "
                    + "Cache-Control headers, an empty body and no Content-Type")
    void aGetRouteAnswers304WithHeadersAndNoBody(@TempDir Path dir) throws Exception {
        Generated route =
                generate(dir, "GetNotModifiedController", GET_ROUTES, HttpVerb.GET, "Get");

        Harness.CapturedResponse response = route.call("GET", "/items/revalidated");

        assertBodilessNotModified(response);
    }

    // Pins WEB-HANDLER-DISPATCHER-15.
    @Test
    @DisplayName(
            "the same @Get @ConditionalGet route returning Response.of(dto) answers its normal 200 with the body")
    void aGetRouteAnswersItsNormal200(@TempDir Path dir) throws Exception {
        Generated route = generate(dir, "GetChangedController", GET_ROUTES, HttpVerb.GET, "Get");

        Harness.CapturedResponse response = route.call("GET", "/items/changed");

        assertThat(response.status).isEqualTo(200);
        assertThat(bodyText(response)).isEqualTo("{\"name\":\"a\"}");
        assertThat(response.headers.keySet()).noneMatch(name -> name.equalsIgnoreCase("ETag"));
    }

    // Pins WEB-HANDLER-DISPATCHER-15.
    @Test
    @DisplayName(
            "a @Head @ConditionalGet route returning the not-modified outcome answers 304 with its headers, "
                    + "an empty body and no Content-Type")
    void aHeadRouteAnswers304WithHeadersAndNoBody(@TempDir Path dir) throws Exception {
        Generated route =
                generate(dir, "HeadNotModifiedController", HEAD_ROUTES, HttpVerb.HEAD, "Head");

        Harness.CapturedResponse response = route.call("HEAD", "/items/revalidated");

        assertBodilessNotModified(response);
    }

    // Pins WEB-HANDLER-DISPATCHER-15.
    @Test
    @DisplayName(
            "the same @Head @ConditionalGet route returning Response.of(dto) answers its normal 200")
    void aHeadRouteAnswersItsNormal200(@TempDir Path dir) throws Exception {
        Generated route =
                generate(dir, "HeadChangedController", HEAD_ROUTES, HttpVerb.HEAD, "Head");

        Harness.CapturedResponse response = route.call("HEAD", "/items/changed");

        assertThat(response.status).isEqualTo(200);
        assertThat(bodyText(response)).isEqualTo("{\"name\":\"a\"}");
    }

    // Pins WEB-HANDLER-DISPATCHER-15.
    @Test
    @DisplayName(
            "the not-modified outcome writes the cookies of the response and answers 304, not the @Status value")
    void theNotModifiedOutcomeWritesCookiesAndIgnoresStatus(@TempDir Path dir) throws Exception {
        String routes =
                """
                @Get("/items/cookie") @ConditionalGet @Status(202)
                public static Response<Dto> cookie() {
                    return Response.<Dto>notModified("\\"v1\\"")
                            .cookie(ResponseCookie.builder("session", "abc").build());
                }
                @Get("/items/status") @ConditionalGet @Status(202)
                public static Response<Dto> status() {
                    return Response.of(new Dto("a"));
                }
                """;
        Generated route = generate(dir, "CookieStatusController", routes, HttpVerb.GET, "Get");

        Harness.CapturedResponse notModified = route.call("GET", "/items/cookie");
        Harness.CapturedResponse normal = route.call("GET", "/items/status");

        assertThat(notModified.status).isEqualTo(304);
        assertThat(notModified.cookies).hasSize(1);
        assertThat(notModified.body).isEmpty();
        assertThat(normal.status).isEqualTo(202);
    }

    // Pins WEB-HANDLER-DISPATCHER-15, WEB-HANDLER-DISPATCHER-8.
    @Test
    @DisplayName(
            "a @Nullable @ConditionalGet route: the not-modified outcome is never read as a null body "
                    + "(304, not 404) and a null body of a normal answer is still 404")
    void aNotModifiedOutcomeIsNeverANullBody(@TempDir Path dir) throws Exception {
        String routes =
                """
                @Get("/items/revalidated") @ConditionalGet @Nullable
                public static Response<Dto> revalidated() {
                    return Response.<Dto>notModified("\\"v1\\"");
                }
                @Get("/items/missing") @ConditionalGet @Nullable
                public static Response<Dto> missing() {
                    return Response.of(null);
                }
                """;
        Generated route =
                generate(dir, "NullableConditionalController", routes, HttpVerb.GET, "Get");

        Harness.CapturedResponse notModified = route.call("GET", "/items/revalidated");
        Harness.CapturedResponse missing = route.call("GET", "/items/missing");

        assertThat(notModified.status).isEqualTo(304);
        assertThat(missing.status).isEqualTo(404);
    }

    // Pins WEB-HANDLER-DISPATCHER-16.
    @Test
    @DisplayName(
            "a route without @ConditionalGet returning a not-modified outcome throws an "
                    + "IllegalStateException naming the controller and the method, so the existing internal-failure path "
                    + "answers 500; the dispatcher writes neither 304 nor 500 itself")
    void aNotModifiedOutcomeWithoutTheAnnotationThrows(@TempDir Path dir) throws Exception {
        String routes =
                """
                @Get("/items/revalidated")
                public static Response<Dto> revalidated() {
                    return Response.<Dto>notModified("\\"v1\\"");
                }
                """;
        Generated route = generate(dir, "UnannotatedController", routes, HttpVerb.GET, "Get");

        assertThatThrownBy(() -> route.call("GET", "/items/revalidated"))
                .hasRootCauseInstanceOf(IllegalStateException.class)
                .rootCause()
                .hasMessageContaining("com.example.UnannotatedController")
                .hasMessageContaining("revalidated");
    }

    // Pins WEB-HANDLER-DISPATCHER-16.
    @Test
    @DisplayName("a route without @ConditionalGet returning Response.of(dto) keeps its normal 200")
    void anUnannotatedRouteKeepsItsNormalAnswer(@TempDir Path dir) throws Exception {
        String routes =
                """
                @Get("/items/changed")
                public static Response<Dto> changed() {
                    return Response.of(new Dto("a"));
                }
                """;
        Generated route =
                generate(dir, "UnannotatedChangedController", routes, HttpVerb.GET, "Get");

        Harness.CapturedResponse response = route.call("GET", "/items/changed");

        assertThat(response.status).isEqualTo(200);
        assertThat(bodyText(response)).isEqualTo("{\"name\":\"a\"}");
    }

    // Pins WEB-HANDLER-ROUTETABLE-18.
    @Test
    @DisplayName(
            "ERROR: @ConditionalGet on a @Post route fails the build, naming the controller and the method")
    void conditionalGetOnAPostRouteFailsTheBuild(@TempDir Path dir) throws Exception {
        Prepared prepared =
                prepare(
                        dir,
                        "PostConditionalController",
                        """
                        @Post("/items") @ConditionalGet
                        public static Response<Dto> create() {
                            return Response.of(new Dto("a"));
                        }
                        """);

        assertThatThrownBy(() ->
                        prepared.harness()
                                .generate(
                                        prepared.controller(), HttpVerb.POST, prepared.neighbors()))
                .hasMessageContaining("com.example.PostConditionalController")
                .hasMessageContaining("create")
                .hasMessageContaining("@ConditionalGet");
    }

    // Pins WEB-HANDLER-ROUTETABLE-18.
    @Test
    @DisplayName(
            "ERROR: @ConditionalGet on a @Get route returning a plain DTO fails the build, naming the "
                    + "controller and the method")
    void conditionalGetOnAPlainReturnFailsTheBuild(@TempDir Path dir) throws Exception {
        Prepared prepared =
                prepare(
                        dir,
                        "PlainConditionalController",
                        """
                        @Get("/items") @ConditionalGet
                        public static Dto read() {
                            return new Dto("a");
                        }
                        """);

        assertThatThrownBy(() ->
                        prepared.harness()
                                .generate(
                                        prepared.controller(), HttpVerb.GET, prepared.neighbors()))
                .hasMessageContaining("com.example.PlainConditionalController")
                .hasMessageContaining("read")
                .hasMessageContaining("@ConditionalGet");
    }
}
