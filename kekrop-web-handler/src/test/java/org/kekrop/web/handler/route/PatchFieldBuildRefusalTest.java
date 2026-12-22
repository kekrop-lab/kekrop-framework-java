package org.kekrop.web.handler.route;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.kekrop.web.handler.route.OutcomeFixtures.controller;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.engine.EngineLog;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.web.handler.route.DispatcherGeneratorTest.Harness;
import org.kekrop.web.handler.route.VariantsFixtures.FragmentContext;

/**
 * Task #1000, the build errors of a misplaced {@code PatchField} (WEB-HANDLER-PATCHFIELD-2, -3): every case compiles
 * real sources with the real {@code javac}, reads them back through the bytecode mapper and runs the build stages
 * in order (the route table, the OpenAPI fragment, the dispatcher; for a socket the route table and the AsyncAPI
 * fragment). The build must fail with a message that names the route (the controller and the method, or the socket
 * class and the callback), the type at fault, {@code PatchField} and the rule (the phrase "request body"); the accepted placements of
 * WEB-HANDLER-PATCHFIELD-1 build through the same stages.
 */
class PatchFieldBuildRefusalTest {

    private static final String PROBE = "com.example.ProbeController";
    private static final String SOCKET = "com.example.HeroSocket";

    /** The rule every refusal states: a PatchField exists only in a JSON request body (WEB-HANDLER-PATCHFIELD-1). */
    private static final String RULE = "request body";

    private static final String CONFLICT = "@StatusCode(409) @ErrorCode(\"OUT_OF_STOCK\")";

    private static final String PLAIN =
            """
            package com.example;
            import org.kekrop.web.PatchField;
            public class Plain {
                public PatchField<String> name;
            }
            """;

    private static final String ITEM =
            """
            package com.example;
            import org.jetbrains.annotations.NotNull;
            public record Item(@NotNull String name) {
            }
            """;

    /** A record {@code name} with the one component list {@code components}, importing what the fixtures use. */
    @NotNull
    private static String record(@NotNull String name, @NotNull String components) {
        return """
        package com.example;
        import org.jetbrains.annotations.NotNull;
        import org.jetbrains.annotations.Nullable;
        import org.kekrop.web.PatchField;
        import java.util.List;
        import java.util.Map;
        @SuppressWarnings("rawtypes")
        public record %s(%s) {
        }
        """
                .formatted(name, components);
    }

    /** A {@code POST} route {@code probe} over the JSON body {@code bodyType}. */
    @NotNull
    private static String bodyRoute(@NotNull String bodyType) {
        return "    @Post(\"/probe\")\n"
                + "    public static @NotNull String probe(@Body @NotNull "
                + bodyType
                + " body) {\n"
                + "        return \"ok\";\n    }\n";
    }

    /** A {@code GET} route {@code probe} that returns {@code returnType} and is never run. */
    @NotNull
    private static String returningRoute(@NotNull String returnType) {
        return "    @Get(\"/probe\")\n"
                + "    public static @NotNull "
                + returnType
                + " probe() {\n"
                + "        throw new IllegalStateException();\n    }\n";
    }

    @NotNull
    private static Map<String, String> sources(@NotNull String... qNamesAndSources) {
        Map<String, String> sources = new LinkedHashMap<>();
        for (int i = 0; i < qNamesAndSources.length; i += 2) {
            sources.put(qNamesAndSources[i], qNamesAndSources[i + 1]);
        }
        return sources;
    }

    @NotNull
    private static Map<String, String> withController(
            @NotNull Map<String, String> sources, @NotNull String route) {
        sources.put(PROBE, controller("ProbeController", route));
        return sources;
    }

    /** Runs the route build stages over the controller {@link #PROBE}; the first failure ends the run. */
    private static void buildRoutes(
            @NotNull Path dir, @NotNull Map<String, String> sources, @NotNull HttpVerb verb)
            throws Exception {
        Map<String, KekropClass<?>> compiled = VariantsFixtures.compile(dir, sources);
        RouteTableBuilder.build(new ArrayList<>(compiled.values()), EngineLog.console());
        FragmentContext ctx =
                new FragmentContext(
                        VariantsFixtures.plainClassOf(compiled, PROBE),
                        VariantsFixtures.neighborsOf(compiled, PROBE));
        OpenApiFragmentGenerator.generate(ctx, verb);
        Harness harness = new Harness(dir);
        harness.addRealClassToUniverse(org.kekrop.web.core.json.KekropJsonParseException.class);
        harness.addRealClassToUniverse(org.kekrop.web.PatchField.class);
        harness.addRealClassToUniverse(org.kekrop.web.KekropRefusal.class);
        harness.addRealClassToUniverse(org.kekrop.web.Outcome.class);
        harness.addRealClassToUniverse(org.kekrop.web.KekropWebException.class);
        harness.addRealClassToUniverse(org.kekrop.web.KekropConflictException.class);
        harness.generate(
                VariantsFixtures.plainClassOf(compiled, PROBE),
                verb,
                VariantsFixtures.neighborsOf(compiled, PROBE));
    }

    /** Runs the socket build stages over {@link #SOCKET}; the first failure ends the run. */
    private static void buildSocket(@NotNull Path dir, @NotNull Map<String, String> sources)
            throws Exception {
        Map<String, KekropClass<?>> compiled = VariantsFixtures.compile(dir, sources);
        RouteTableBuilder.build(new ArrayList<>(compiled.values()), EngineLog.console());
        FragmentContext ctx =
                new FragmentContext(
                        VariantsFixtures.plainClassOf(compiled, SOCKET),
                        VariantsFixtures.neighborsOf(compiled, SOCKET));
        SocketAsyncApiGenerator.generate(ctx);
    }

    /** Asserts that the route build fails naming the route {@code probe}, {@code PatchField} and every mention. */
    private static void assertRefused(
            @NotNull Path dir,
            @NotNull Map<String, String> sources,
            @NotNull HttpVerb verb,
            @NotNull String... mentioned) {
        var thrown = assertThatThrownBy(() -> buildRoutes(dir, sources, verb));

        thrown.hasMessageContaining(PROBE)
                .hasMessageContaining("probe")
                .hasMessageContaining("PatchField")
                .hasMessageContaining(RULE);
        for (String text : mentioned) {
            thrown.hasMessageContaining(text);
        }
    }

    private static void assertSocketRefused(
            @NotNull Path dir,
            @NotNull Map<String, String> sources,
            @NotNull String method,
            @NotNull String... mentioned) {
        var thrown = assertThatThrownBy(() -> buildSocket(dir, sources));

        thrown.hasMessageContaining(SOCKET)
                .hasMessageContaining(method)
                .hasMessageContaining("PatchField")
                .hasMessageContaining(RULE);
        for (String text : mentioned) {
            thrown.hasMessageContaining(text);
        }
    }

    // Pins WEB-HANDLER-PATCHFIELD-1.
    @Test
    @DisplayName(
            "a PatchField component of the body record, of a nested record, of a @Variant record and of a List "
                    + "element record builds with no refusal, also through an interceptor's @Body")
    void acceptedPlacementsBuild(@TempDir Path dir) throws Exception {
        Map<String, String> sources =
                sources(
                        "com.example.Inner", record("Inner", "PatchField<Integer> n"),
                        "com.example.Outer",
                                record(
                                        "Outer",
                                        "@NotNull Inner inner, @NotNull List<Inner> inners, "
                                                + "PatchField<List<Inner>> many, PatchField<Inner> one"),
                        "com.example.Op",
                                """
                                package com.example;
                                import org.kekrop.web.Variants;
                                @Variants(by = "type")
                                public sealed interface Op permits Edit {
                                }
                                """,
                        "com.example.Edit",
                                """
                                package com.example;
                                import org.kekrop.web.PatchField;
                                import org.kekrop.web.Variant;
                                @Variant("edit")
                                public record Edit(PatchField<Integer> value) implements Op {
                                }
                                """,
                        "com.example.Tracked",
                                """
                                package com.example;
                                import java.lang.annotation.Retention;
                                import java.lang.annotation.RetentionPolicy;
                                import org.kekrop.web.Intercepts;
                                @Retention(RetentionPolicy.RUNTIME)
                                @Intercepts(ChangesInterceptor.class)
                                public @interface Tracked {
                                }
                                """,
                        "com.example.ChangesInterceptor",
                                """
                                package com.example;
                                import org.jetbrains.annotations.NotNull;
                                import org.kekrop.web.Body;
                                import org.kekrop.web.Interceptor;
                                public class ChangesInterceptor implements Interceptor<String> {
                                    public @NotNull String before(@Body @NotNull Inner inner) {
                                        return "seen";
                                    }
                                }
                                """);
        sources.put(
                PROBE,
                controller(
                        "ProbeController",
                        bodyRoute("Outer"),
                        """
                            @Post("/op")
                            public static @NotNull String op(@Body @NotNull Op body) {
                                return "ok";
                            }
                        """,
                        """
                            @Post("/many")
                            public static @NotNull String many(@Body @NotNull java.util.List<Outer> body) {
                                return "ok";
                            }
                        """));
        sources.put(
                "com.example.TrackedController",
                """
                package com.example;
                import org.jetbrains.annotations.NotNull;
                import org.kekrop.web.Post;
                @Tracked
                public class TrackedController {
                    @Post("/tracked")
                    public static @NotNull String tracked() {
                        return "ok";
                    }
                }
                """);

        assertThatCode(() -> buildRoutes(dir, sources, HttpVerb.POST)).doesNotThrowAnyException();
    }

    // Pins WEB-HANDLER-PATCHFIELD-2.
    @Test
    @DisplayName(
            "ERROR: a PatchField field of a plain-class DTO fails the build, naming the route and the class")
    void plainClassFieldFailsTheBuild(@TempDir Path dir) {
        Map<String, String> sources =
                withController(sources("com.example.Plain", PLAIN), bodyRoute("Plain"));

        assertRefused(dir, sources, HttpVerb.POST, "Plain");
    }

    // Pins WEB-HANDLER-PATCHFIELD-2.
    @Test
    @DisplayName(
            "ERROR: a PatchField that is the body type itself fails the build, naming the route")
    void bodyTypeItselfFailsTheBuild(@TempDir Path dir) {
        Map<String, String> sources =
                withController(sources(), bodyRoute("org.kekrop.web.PatchField<String>"));

        assertRefused(dir, sources, HttpVerb.POST);
    }

    // Pins WEB-HANDLER-PATCHFIELD-2.
    @Test
    @DisplayName(
            "ERROR: a PatchField as the element of a List component fails the build, naming the route and the "
                    + "record")
    void listElementFailsTheBuild(@TempDir Path dir) {
        Map<String, String> sources =
                withController(
                        sources(
                                "com.example.Holder",
                                record("Holder", "@NotNull List<PatchField<String>> xs")),
                        bodyRoute("Holder"));

        assertRefused(dir, sources, HttpVerb.POST, "Holder");
    }

    // Pins WEB-HANDLER-PATCHFIELD-2.
    @Test
    @DisplayName(
            "ERROR: a PatchField as the type argument of a PatchField fails the build, naming the route and the "
                    + "record")
    void patchFieldOfPatchFieldFailsTheBuild(@TempDir Path dir) {
        Map<String, String> sources =
                withController(
                        sources(
                                "com.example.Twice",
                                record("Twice", "PatchField<PatchField<String>> v")),
                        bodyRoute("Twice"));

        assertRefused(dir, sources, HttpVerb.POST, "Twice");
    }

    // Pins WEB-HANDLER-PATCHFIELD-2.
    @Test
    @DisplayName(
            "ERROR: a PatchField as a Map value fails the build, naming the route and the record")
    void mapValueFailsTheBuild(@TempDir Path dir) {
        Map<String, String> sources =
                withController(
                        sources(
                                "com.example.ByKey",
                                record("ByKey", "@NotNull Map<String, PatchField<String>> m")),
                        bodyRoute("ByKey"));

        assertRefused(dir, sources, HttpVerb.POST, "ByKey");
    }

    // Pins WEB-HANDLER-PATCHFIELD-2.
    @Test
    @DisplayName(
            "ERROR: a raw PatchField component fails the build, naming the route and the record")
    void rawPatchFieldFailsTheBuild(@TempDir Path dir) {
        Map<String, String> sources =
                withController(
                        sources("com.example.Raw", record("Raw", "PatchField raw")),
                        bodyRoute("Raw"));

        assertRefused(dir, sources, HttpVerb.POST, "Raw");
    }

    // Pins WEB-HANDLER-PATCHFIELD-2.
    @Test
    @DisplayName(
            "ERROR: a @Nullable PatchField component fails the build, naming the route and the record")
    void nullablePatchFieldFailsTheBuild(@TempDir Path dir) {
        Map<String, String> sources =
                withController(
                        sources(
                                "com.example.Maybe",
                                record("Maybe", "@Nullable PatchField<String> v")),
                        bodyRoute("Maybe"));

        assertRefused(dir, sources, HttpVerb.POST, "Maybe");
    }

    // Pins WEB-HANDLER-PATCHFIELD-2.
    @Test
    @DisplayName(
            "ERROR: a PatchField field of a plain-class DTO reached through an interceptor's @Body fails the "
                    + "build, naming the route and the class")
    void interceptorBodyFailsTheBuild(@TempDir Path dir) {
        Map<String, String> sources =
                sources(
                        "com.example.Plain", PLAIN,
                        "com.example.Tracked",
                                """
                                package com.example;
                                import java.lang.annotation.Retention;
                                import java.lang.annotation.RetentionPolicy;
                                import org.kekrop.web.Intercepts;
                                @Retention(RetentionPolicy.RUNTIME)
                                @Intercepts(PlainInterceptor.class)
                                public @interface Tracked {
                                }
                                """,
                        "com.example.PlainInterceptor",
                                """
                                package com.example;
                                import org.jetbrains.annotations.NotNull;
                                import org.kekrop.web.Body;
                                import org.kekrop.web.Interceptor;
                                public class PlainInterceptor implements Interceptor<String> {
                                    public @NotNull String before(@Body @NotNull Plain plain) {
                                        return "seen";
                                    }
                                }
                                """);
        sources.put(
                PROBE,
                """
                package com.example;
                import org.jetbrains.annotations.NotNull;
                import org.kekrop.web.Post;
                @Tracked
                public class ProbeController {
                    @Post("/probe")
                    public static @NotNull String probe() {
                        return "ok";
                    }
                }
                """);

        assertRefused(dir, sources, HttpVerb.POST, "Plain");
    }

    // Pins WEB-HANDLER-PATCHFIELD-3.
    @Test
    @DisplayName(
            "ERROR: a record holding a PatchField as the returned type fails the build, naming the route and "
                    + "the record")
    void responseTypeFailsTheBuild(@TempDir Path dir) {
        Map<String, String> sources =
                withController(
                        sources(
                                "com.example.Changes",
                                record("Changes", "PatchField<String> name")),
                        returningRoute("Changes"));

        assertRefused(dir, sources, HttpVerb.GET, "Changes");
    }

    // Pins WEB-HANDLER-PATCHFIELD-3.
    @Test
    @DisplayName(
            "ERROR: a PatchField deep inside a returned List of records fails the build, naming the route and "
                    + "the record")
    void nestedResponseTypeFailsTheBuild(@TempDir Path dir) {
        Map<String, String> sources =
                withController(
                        sources(
                                "com.example.Inner", record("Inner", "PatchField<String> name"),
                                "com.example.Wrapper", record("Wrapper", "@NotNull Inner inner")),
                        returningRoute("java.util.List<Wrapper>"));

        assertRefused(dir, sources, HttpVerb.GET, "Inner");
    }

    // Pins WEB-HANDLER-PATCHFIELD-3.
    @Test
    @DisplayName(
            "ERROR: a PatchField in the refusal record of an Outcome fails the build, naming the route and the "
                    + "refusal record")
    void refusalRecordFailsTheBuild(@TempDir Path dir) {
        Map<String, String> sources =
                sources(
                        "com.example.Item",
                        ITEM,
                        "com.example.Bad",
                        OutcomeFixtures.refusalRecord(
                                "Bad",
                                "KekropRefusal",
                                CONFLICT,
                                "org.kekrop.web.PatchField<String> x",
                                "\"bad\""));
        sources.put(
                PROBE,
                controller(
                        "ProbeController",
                        OutcomeFixtures.refusingRoute(
                                "probe", "/probe", "Outcome<Item, Bad>", "new Bad(null)")));

        assertRefused(dir, sources, HttpVerb.GET, "Bad");
    }

    // Pins WEB-HANDLER-PATCHFIELD-3.
    @Test
    @DisplayName(
            "ERROR: a PatchField in a socket message DTO fails the build, naming the socket, the callback and "
                    + "the record")
    void socketMessageFailsTheBuild(@TempDir Path dir) {
        Map<String, String> sources =
                sources(
                        "com.example.Hold",
                        record("Hold", "PatchField<String> note"),
                        SOCKET,
                        """
                        package com.example;
                        import org.jetbrains.annotations.NotNull;
                        import org.kekrop.web.OnMessage;
                        import org.kekrop.web.Socket;
                        @Socket("/hero")
                        public class HeroSocket {
                            @OnMessage("hold")
                            public static void onHold(@NotNull Hold msg) {
                            }
                        }
                        """);

        assertSocketRefused(dir, sources, "onHold", "Hold");
    }

    // Pins WEB-HANDLER-PATCHFIELD-3.
    @Test
    @DisplayName(
            "ERROR: a PatchField in the reply type of a socket callback fails the build, naming the socket, the "
                    + "callback and the record")
    void socketReplyFailsTheBuild(@TempDir Path dir) {
        Map<String, String> sources =
                sources(
                        "com.example.Reply",
                        record("Reply", "PatchField<String> note"),
                        SOCKET,
                        """
                        package com.example;
                        import org.jetbrains.annotations.NotNull;
                        import org.kekrop.web.OnMessage;
                        import org.kekrop.web.Socket;
                        import org.kekrop.web.ToSender;
                        @Socket("/hero")
                        public class HeroSocket {
                            @OnMessage("ping")
                            @ToSender
                            public static @NotNull Reply onPing(@NotNull String msg) {
                                throw new IllegalStateException();
                            }
                        }
                        """);

        assertSocketRefused(dir, sources, "onPing", "Reply");
    }

    // Pins WEB-HANDLER-PATCHFIELD-3.
    @Test
    @DisplayName(
            "ERROR: a PatchField as the type of a route parameter fails the build, naming the route")
    void parameterFailsTheBuild(@TempDir Path dir) {
        Map<String, String> sources =
                withController(
                        sources(),
                        """
                            @Get("/probe")
                            public static @NotNull String probe(@NotNull PatchField<String> a) {
                                return "ok";
                            }
                        """);

        assertRefused(dir, sources, HttpVerb.GET);
    }

    // Pins WEB-HANDLER-PATCHFIELD-3.
    @Test
    @DisplayName(
            "ERROR: a PatchField as a member of a parameter group fails the build, naming the route and the group")
    void parameterGroupMemberFailsTheBuild(@TempDir Path dir) {
        Map<String, String> sources =
                sources(
                        "com.example.Filter",
                        """
                        package com.example;
                        import org.jetbrains.annotations.Nullable;
                        import org.kekrop.web.PatchField;
                        import org.kekrop.web.Query;
                        import org.kekrop.web.QueryGroup;
                        @QueryGroup
                        public interface Filter {
                            @Query
                            @Nullable PatchField<String> a();
                        }
                        """);
        withController(
                sources,
                """
                    @Get("/probe")
                    public static @NotNull String probe(@NotNull Filter filter) {
                        return "ok";
                    }
                """);

        assertRefused(dir, sources, HttpVerb.GET, "Filter");
    }

    // Pins WEB-HANDLER-PATCHFIELD-2, WEB-HANDLER-PATCHFIELD-3.
    @Test
    @DisplayName(
            "ERROR: a PatchField field in a multipart body DTO fails the build, naming the route and the class")
    void multipartBodyFailsTheBuild(@TempDir Path dir) {
        Map<String, String> sources =
                withController(
                        sources(
                                "com.example.Upload",
                                """
                                package com.example;
                                import org.kekrop.web.PatchField;
                                import org.kekrop.web.UploadedFile;
                                public class Upload {
                                    public UploadedFile file;
                                    public PatchField<String> note;
                                }
                                """),
                        bodyRoute("Upload"));

        assertRefused(dir, sources, HttpVerb.POST, "Upload");
    }

    // Pins WEB-HANDLER-PATCHFIELD-2.
    @Test
    @DisplayName(
            "ERROR: a PatchField component in a multipart body that is a record fails the build, naming the "
                    + "route and the record")
    void multipartRecordBodyFailsTheBuild(@TempDir Path dir) {
        Map<String, String> sources =
                withController(
                        sources(
                                "com.example.UploadRecord",
                                """
                                package com.example;
                                import org.kekrop.web.PatchField;
                                import org.kekrop.web.UploadedFile;
                                public record UploadRecord(UploadedFile file, PatchField<String> note) {
                                }
                                """),
                        bodyRoute("UploadRecord"));

        assertRefused(dir, sources, HttpVerb.POST, "UploadRecord");
    }

    // Guard: a build of a controller with no PatchField never throws.
    @Test
    @DisplayName(
            "control: the same stages accept a route with no PatchField, so every refusal above is the rule's")
    void controlRouteWithoutPatchFieldBuilds(@TempDir Path dir) {
        Map<String, String> sources =
                withController(
                        sources(
                                "com.example.Plain",
                                """
                                package com.example;
                                public class Plain {
                                    public String name;
                                }
                                """),
                        bodyRoute("Plain"));

        assertThatCode(() -> buildRoutes(dir, sources, HttpVerb.POST)).doesNotThrowAnyException();
    }
}
