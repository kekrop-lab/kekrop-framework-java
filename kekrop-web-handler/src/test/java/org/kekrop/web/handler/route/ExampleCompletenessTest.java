package org.kekrop.web.handler.route;

import static org.assertj.core.api.Assertions.assertThat;
import static org.kekrop.web.handler.route.ConstructorShapeFixtures.CONTROLLER;
import static org.kekrop.web.handler.route.ConstructorShapeFixtures.DTO;
import static org.kekrop.web.handler.route.ConstructorShapeFixtures.STRICT;
import static org.kekrop.web.handler.route.ConstructorShapeFixtures.assertAccepted;
import static org.kekrop.web.handler.route.ConstructorShapeFixtures.route;
import static org.kekrop.web.handler.route.VariantsFixtures.asList;
import static org.kekrop.web.handler.route.VariantsFixtures.asMap;
import static org.kekrop.web.handler.route.VariantsFixtures.resolve;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.kekrop.web.core.json.KekropJson;
import org.kekrop.web.handler.route.VariantsFixtures.FragmentContext;

/**
 * Task #1081: a generated example holds a value for every property its schema requires. The proof that it fits
 * the schema is that the generated body check of a strict body, and so the real mapper, accept it.
 */
class ExampleCompletenessTest {

    private static final String SOCKET = "com.example.ProbeSocket";
    private static final String EXAMPLE = "@org.kekrop.web.Example(\"a\") ";

    @NotNull
    private static String dto(@NotNull String declarations) {
        return ConstructorShapeFixtures.dto(STRICT, declarations, "\"ok\"");
    }

    @NotNull
    private static Map<String, String> only(@NotNull String source) {
        return Map.of(DTO, source);
    }

    private static final Map<String, String> NESTED =
            Map.of(
                    "com.example.Address",
                    "package com.example; public class Address { "
                            + "public @org.jetbrains.annotations.NotNull String city; }",
                    "com.example.Level",
                    "package com.example; public enum Level { LOW, HIGH }",
                    "com.example.Shape",
                    "package com.example; @org.kekrop.web.Variants(by = \"type\") "
                            + "public sealed interface Shape permits Circle {}",
                    "com.example.Circle",
                    "package com.example; @org.kekrop.web.Variant(\"circle\") public record Circle("
                            + "@org.jetbrains.annotations.NotNull String label) implements Shape {}");

    @NotNull
    private static Map<String, String> withTypes(@NotNull String source) {
        Map<String, String> sources = new LinkedHashMap<>(NESTED);
        sources.put(DTO, source);
        return sources;
    }

    static Stream<Arguments> complete() {
        return Stream.of(
                Arguments.of(
                        "a property only a constructor parameter declares",
                        only(
                                dto(
                                        EXAMPLE
                                                + "private @NotNull String name; "
                                                + "public Dto(@JsonProperty(\"name\") String n, "
                                                + "@JsonProperty(\"sec\") String s, "
                                                + "@JsonProperty(\"count\") int c) {}"))),
                Arguments.of(
                        "a parameter alias link beside a parameter property",
                        only(
                                dto(
                                        EXAMPLE
                                                + "private @NotNull String name; "
                                                + "@JsonAlias(\"s\") private @NotNull String secret; "
                                                + "public Dto(@JsonProperty(\"name\") String n, "
                                                + "@JsonProperty(\"s\") String s, "
                                                + "@JsonProperty(\"own\") String o) {}"))),
                Arguments.of(
                        "required scalar fields without @Example",
                        withTypes(
                                dto(
                                        EXAMPLE
                                                + "public @NotNull String name; "
                                                + "public @NotNull String text; "
                                                + "public int i; public long l; public double d; "
                                                + "public float f; public boolean b; "
                                                + "public @NotNull Integer boxed; "
                                                + "public @NotNull java.math.BigDecimal money; "
                                                + "public @NotNull java.time.LocalDate day; "
                                                + "public @NotNull java.time.Instant at; "
                                                + "public @NotNull java.util.UUID id; "
                                                + "public @NotNull Level level;"))),
                Arguments.of(
                        "required containers and nested types without @Example",
                        withTypes(
                                dto(
                                        EXAMPLE
                                                + "public @NotNull String name; "
                                                + "public @NotNull Address address; "
                                                + "public java.util.@NotNull List<String> tags; "
                                                + "public java.util.@NotNull List<Address> all; "
                                                + "public java.util.@NotNull Set<Integer> numbers; "
                                                + "public java.util.@NotNull Map<String, String> map; "
                                                + "public @NotNull Shape shape;"))),
                Arguments.of(
                        "a required list of the class itself",
                        only(
                                dto(
                                        EXAMPLE
                                                + "public @NotNull String name; "
                                                + "public java.util.@NotNull List<Dto> children;"))),
                Arguments.of(
                        "an optional self-reference",
                        only(
                                dto(
                                        EXAMPLE
                                                + "public @NotNull String name; "
                                                + "public @NotNull String other; "
                                                + "public @Nullable Dto next;"))),
                Arguments.of(
                        "a record with a required component without @Example",
                        only(
                                """
                                package com.example;
                                import org.jetbrains.annotations.NotNull;
                                @org.kekrop.web.StrictBody
                                public record Dto(
                                        @org.kekrop.web.Example("a") @NotNull String name,
                                        @NotNull String other) {
                                    public String peek() {
                                        return "ok";
                                    }
                                }
                                """)));
    }

    // Pins WEB-HANDLER-OPENAPI-12, WEB-HANDLER-CONSTRUCTORS-2.
    @ParameterizedTest(name = "{0}")
    @MethodSource("complete")
    @DisplayName("the request example holds every required property and passes the body check")
    void exampleFitsTheSchema(
            @NotNull String shape, @NotNull Map<String, String> sources, @TempDir Path dir)
            throws Exception {
        FragmentContext ctx = openApi(dir.resolve("doc"), sources);

        Object example = requestExample(ctx);

        assertThat(example).as("request example").isNotNull();
        String json = KekropJson.writeValueAsString(example);
        assertThat(asMap(example).keySet())
                .map(String::valueOf)
                .as(json)
                .containsAll(required(ctx));
        Path run = java.nio.file.Files.createDirectories(dir.resolve("run"));
        assertAccepted(route(run, sources).post(json));
    }

    // Pins WEB-HANDLER-OPENAPI-12, WEB-HANDLER-CONSTRUCTORS-2.
    @Test
    @DisplayName("the response example holds every required property")
    void responseExampleIsComplete(@TempDir Path dir) throws Exception {
        Map<String, String> sources = new LinkedHashMap<>();
        sources.put(DTO, parameterProperty());
        sources.put(
                CONTROLLER,
                VariantsFixtures.controller(
                        "ProbeController",
                        """
                            @Post("/probe")
                            public static @NotNull Dto probe() {
                                return new Dto("a", "b");
                            }
                        """));
        FragmentContext ctx =
                BodyTypeFixtures.context(VariantsFixtures.compile(dir, sources), CONTROLLER);

        OpenApiFragmentGenerator.generate(ctx, HttpVerb.POST);

        Map<String, Object> responses = asMap(operation(ctx).get("responses"));
        Map<String, Object> media =
                asMap(asMap(asMap(responses.get("200")).get("content")).get("application/json"));
        assertThat(asMap(media.get("example")).keySet())
                .map(String::valueOf)
                .containsExactlyInAnyOrder("name", "sec");
    }

    // Pins WEB-HANDLER-OPENAPI-12, WEB-HANDLER-CONSTRUCTORS-2.
    @Test
    @DisplayName("the AsyncAPI message example holds every required property")
    void asyncApiExampleIsComplete(@TempDir Path dir) throws Exception {
        Map<String, String> sources = new LinkedHashMap<>();
        sources.put(DTO, parameterProperty());
        sources.put(
                SOCKET,
                """
                package com.example;
                import org.jetbrains.annotations.NotNull;
                @org.kekrop.web.Socket("/probe")
                public class ProbeSocket {
                    @org.kekrop.web.OnMessage("values")
                    public static void onValues(@NotNull Dto values) {}
                }
                """);
        FragmentContext ctx =
                BodyTypeFixtures.context(VariantsFixtures.compile(dir, sources), SOCKET);

        SocketAsyncApiGenerator.generate(ctx);

        assertThat(asMap(asyncPayloadExample(ctx.fragment())).keySet())
                .map(String::valueOf)
                .containsExactlyInAnyOrder("name", "sec");
    }

    static Stream<Arguments> omitted() {
        return Stream.of(
                Arguments.of(
                        "a required self-reference",
                        dto(EXAMPLE + "public @NotNull String name; public @NotNull Dto next;")),
                Arguments.of(
                        "a required self-reference through a parameter property",
                        dto(
                                EXAMPLE
                                        + "private @NotNull String name; "
                                        + "public Dto(@JsonProperty(\"name\") String n, "
                                        + "@JsonProperty(\"next\") Dto d) {}")));
    }

    // Pins WEB-HANDLER-OPENAPI-12.
    @ParameterizedTest(name = "{0}")
    @MethodSource("omitted")
    @DisplayName("there is no example where no finite value fits")
    void noFiniteValueNoExample(@NotNull String shape, @NotNull String source, @TempDir Path dir)
            throws Exception {
        FragmentContext ctx = openApi(dir, only(source));

        Object example = requestExample(ctx);

        assertThat(example).isNull();
    }

    static Stream<Arguments> withoutAnyExample() {
        return Stream.of(
                Arguments.of("required fields", dto("public @NotNull String name; public int i;")),
                Arguments.of(
                        "a parameter property",
                        dto("public Dto(@JsonProperty(\"sec\") String s) {}")));
    }

    // Guard: WEB-HANDLER-OPENAPI-12.
    @ParameterizedTest(name = "{0}")
    @MethodSource("withoutAnyExample")
    @DisplayName("guard: a type with no @Example has no example")
    void noExampleAnnotationNoExample(
            @NotNull String shape, @NotNull String source, @TempDir Path dir) throws Exception {
        FragmentContext ctx = openApi(dir, only(source));

        Object example = requestExample(ctx);

        assertThat(example).isNull();
    }

    // === helpers
    // ====================================================================================

    @NotNull
    private static String parameterProperty() {
        return dto(
                EXAMPLE
                        + "private @NotNull String name; "
                        + "public Dto(@JsonProperty(\"name\") String n, "
                        + "@JsonProperty(\"sec\") String s) {}");
    }

    @NotNull
    private static FragmentContext openApi(@NotNull Path dir, @NotNull Map<String, String> types)
            throws Exception {
        Map<String, String> sources = new LinkedHashMap<>(types);
        sources.put(
                CONTROLLER,
                VariantsFixtures.controller(
                        "ProbeController", VariantsFixtures.postRoute("probe", "/probe", "Dto")));
        FragmentContext ctx =
                BodyTypeFixtures.context(
                        VariantsFixtures.compile(
                                java.nio.file.Files.createDirectories(dir), sources),
                        CONTROLLER);
        OpenApiFragmentGenerator.generate(ctx, HttpVerb.POST);
        return ctx;
    }

    @NotNull
    private static Map<String, Object> operation(@NotNull FragmentContext ctx) throws Exception {
        return asMap(asMap(asMap(ctx.fragment().get("paths")).get("/probe")).get("post"));
    }

    @Nullable
    private static Object requestExample(@NotNull FragmentContext ctx) throws Exception {
        Map<String, Object> body = asMap(operation(ctx).get("requestBody"));
        return asMap(asMap(body.get("content")).get("application/json")).get("example");
    }

    @NotNull
    private static List<String> required(@NotNull FragmentContext ctx) throws Exception {
        Map<String, Object> schema =
                resolve(ctx.fragment(), Map.of("$ref", "#/components/schemas/" + DTO));
        return asList(schema.get("required")).stream().map(String::valueOf).toList();
    }

    @NotNull
    private static Object asyncPayloadExample(@NotNull Map<String, Object> fragment)
            throws Exception {
        Map<String, Object> messages = asMap(asMap(fragment.get("components")).get("messages"));
        Map<String, Object> message = asMap(messages.values().iterator().next());
        return asMap(asList(message.get("examples")).getFirst()).get("payload");
    }
}
