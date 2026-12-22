package org.kekrop.web.handler.route;

import static org.assertj.core.api.Assertions.assertThat;
import static org.kekrop.web.handler.route.VariantsFixtures.asList;
import static org.kekrop.web.handler.route.VariantsFixtures.asMap;
import static org.kekrop.web.handler.route.VariantsFixtures.resolve;

import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.web.core.json.KekropJson;
import org.kekrop.web.handler.route.VariantsFixtures.FragmentContext;

/**
 * Task #1075: the object schema of a plain class and its example, in OpenAPI and AsyncAPI, leave out a member the
 * JSON mapper neither reads nor writes. What the mapper does with the member is measured in each case on the
 * compiled class with the real mapper.
 */
class SchemaUnboundMembersTest {

    private static final String DTO = "com.example.Dto";
    private static final String CONTROLLER = "com.example.ProbeController";
    private static final String SOCKET = "com.example.ProbeSocket";

    private static final String EXAMPLE_SECRET =
            "@Example(\"s\") public @NotNull String secret = \"init\";";

    /** A plain class {@code Dto} with a required {@code name} and the given {@code secret} declarations. */
    @NotNull
    private static String dto(@NotNull String annotation, @NotNull String declarations) {
        return """
        package com.example;
        import com.fasterxml.jackson.annotation.*;
        import org.jetbrains.annotations.NotNull;
        import org.kekrop.web.Example;
        %s
        public class Dto {
            @Example("n") public @NotNull String name = "n";
            %s
        }
        """
                .formatted(annotation, declarations);
    }

    static Stream<Arguments> neither() {
        String value = "@Example(\"s\") ";
        return Stream.of(
                Arguments.of(
                        "a private field",
                        dto("", value + "private @NotNull String secret = \"init\";")),
                Arguments.of(
                        "a package-private field",
                        dto("", value + "@NotNull String secret = \"init\";")),
                Arguments.of(
                        "a public transient field",
                        dto("", value + "public transient @NotNull String secret = \"init\";")),
                Arguments.of(
                        "a private field with only @JsonAlias",
                        dto(
                                "",
                                value
                                        + "@JsonAlias(\"s\") private @NotNull String secret = \"init\";")),
                Arguments.of(
                        "a private field with only @JsonInclude",
                        dto("", value + "@JsonInclude private @NotNull String secret = \"init\";")),
                Arguments.of(
                        "a private field with a package-private getter",
                        dto(
                                "",
                                value
                                        + "private @NotNull String secret = \"init\"; "
                                        + "String getSecret() { return secret; }")),
                Arguments.of(
                        "a public field under @JsonAutoDetect(fieldVisibility = NONE)",
                        dto(
                                "@JsonAutoDetect(fieldVisibility = JsonAutoDetect.Visibility.NONE)",
                                EXAMPLE_SECRET
                                        + " public void setName(String name) { this.name = name; }")),
                Arguments.of(
                        "a member listed in a class-level @JsonIgnoreProperties",
                        dto("@JsonIgnoreProperties(\"secret\")", EXAMPLE_SECRET)),
                Arguments.of(
                        "a record component listed in @JsonIgnoreProperties",
                        record("@JsonIgnoreProperties(\"secret\")", "")));
    }

    /** A record {@code Dto} whose {@code secret} component carries the annotation. */
    @NotNull
    private static String record(@NotNull String onClass, @NotNull String onSecret) {
        return """
        package com.example;
        import com.fasterxml.jackson.annotation.*;
        import org.jetbrains.annotations.NotNull;
        import org.kekrop.web.Example;
        %s
        public record Dto(
                @Example("n") @NotNull String name, %s@Example("s") @NotNull String secret) {}
        """
                .formatted(onClass, onSecret);
    }

    static Stream<Arguments> oneDirection() {
        String text = "@Example(\"s\") private @NotNull String secret = \"init\"; ";
        String setter = "public void setSecret(String secret) { this.secret = secret; }";
        String getter = "public String getSecret() { return secret; }";
        return Stream.of(
                // read only
                Arguments.of("a public setter only", dto("", text + setter), true, false),
                Arguments.of(
                        "a private setter only",
                        dto("", text + setter.replace("public", "private")),
                        true,
                        false),
                Arguments.of(
                        "@JsonProperty(access = WRITE_ONLY)",
                        dto("", "@JsonProperty(access = JsonProperty.Access.WRITE_ONLY) " + text),
                        true,
                        false),
                Arguments.of(
                        "a listed member under allowSetters",
                        dto(
                                "@JsonIgnoreProperties(value = \"secret\", allowSetters = true)",
                                EXAMPLE_SECRET),
                        true,
                        false),
                // through a method named like the field
                Arguments.of(
                        "a fluent @JsonProperty getter",
                        dto("", text + "@JsonProperty public String secret() { return secret; }"),
                        true,
                        true),
                Arguments.of(
                        "a fluent @JsonProperty setter",
                        dto(
                                "",
                                text
                                        + "@JsonProperty public void secret(String value) "
                                        + "{ this.secret = value; }"),
                        true,
                        false),
                // written only
                Arguments.of(
                        "a record component with @JsonProperty(access = READ_ONLY)",
                        record("", "@JsonProperty(access = JsonProperty.Access.READ_ONLY) "),
                        false,
                        true),
                Arguments.of(
                        "@JsonProperty(access = READ_ONLY)",
                        dto("", "@JsonProperty(access = JsonProperty.Access.READ_ONLY) " + text),
                        false,
                        true),
                Arguments.of(
                        "a transient field with a public getter",
                        dto("", text.replace("private", "private transient") + getter),
                        false,
                        true),
                Arguments.of(
                        "a listed member under allowGetters",
                        dto(
                                "@JsonIgnoreProperties(value = \"secret\", allowGetters = true)",
                                EXAMPLE_SECRET),
                        false,
                        true));
    }

    // Pins WEB-HANDLER-RECORDS-11, WEB-HANDLER-RECORDS-12.
    @ParameterizedTest(name = "{0}")
    @MethodSource("neither")
    @DisplayName(
            "OpenAPI leaves a member the mapper neither reads nor writes out of properties, required and "
                    + "the examples")
    void openApiLeavesOutAnUnhandledMember(
            @NotNull String place, @NotNull String source, @TempDir Path dir) throws Exception {
        Map<String, KekropClass<?>> compiled = compileRoute(dir, source);
        assertMapperHandles(dir, false, false);

        Map<String, Object> fragment = openApi(compiled);

        assertMembers(component(fragment), "name");
        assertThat(asMap(requestMedia(fragment).get("example"))).containsOnlyKeys("name");
        assertThat(asMap(responseMedia(fragment).get("example"))).containsOnlyKeys("name");
    }

    // Pins WEB-HANDLER-RECORDS-11, WEB-HANDLER-RECORDS-12.
    @ParameterizedTest(name = "{0}")
    @MethodSource("neither")
    @DisplayName(
            "AsyncAPI leaves a member the mapper neither reads nor writes out of properties, required and "
                    + "the examples")
    void asyncApiLeavesOutAnUnhandledMember(
            @NotNull String place, @NotNull String source, @TempDir Path dir) throws Exception {
        Map<String, KekropClass<?>> compiled = compileSocket(dir, source);
        assertMapperHandles(dir, false, false);

        Map<String, Object> fragment = asyncApi(compiled);

        assertMembers(component(fragment), "name");
        assertMessageExamples(fragment, "name");
    }

    // Guard: WEB-HANDLER-RECORDS-11, WEB-HANDLER-RECORDS-12.
    @ParameterizedTest(name = "{0}")
    @MethodSource("oneDirection")
    @DisplayName("guard: OpenAPI keeps a member the mapper handles in one direction only")
    void openApiKeepsAOneDirectionMember(
            @NotNull String place,
            @NotNull String source,
            boolean read,
            boolean written,
            @TempDir Path dir)
            throws Exception {
        Map<String, KekropClass<?>> compiled = compileRoute(dir, source);
        assertMapperHandles(dir, read, written);

        Map<String, Object> fragment = openApi(compiled);

        assertMembers(component(fragment), "name", "secret");
        assertThat(asMap(requestMedia(fragment).get("example"))).containsOnlyKeys("name", "secret");
        assertThat(asMap(responseMedia(fragment).get("example")))
                .containsOnlyKeys("name", "secret");
    }

    // Guard: WEB-HANDLER-RECORDS-11, WEB-HANDLER-RECORDS-12.
    @ParameterizedTest(name = "{0}")
    @MethodSource("oneDirection")
    @DisplayName("guard: AsyncAPI keeps a member the mapper handles in one direction only")
    void asyncApiKeepsAOneDirectionMember(
            @NotNull String place,
            @NotNull String source,
            boolean read,
            boolean written,
            @TempDir Path dir)
            throws Exception {
        Map<String, KekropClass<?>> compiled = compileSocket(dir, source);
        assertMapperHandles(dir, read, written);

        Map<String, Object> fragment = asyncApi(compiled);

        assertMembers(component(fragment), "name", "secret");
        assertMessageExamples(fragment, "name", "secret");
    }

    // Pins WEB-HANDLER-RECORDS-13, WEB-HANDLER-RECORDS-12.
    @Test
    @DisplayName(
            "a DTO with an unhandled member used as a JSON and as a multipart body gets the plain key without "
                    + "the member and the Multipart key with it")
    void multipartComponentKeepsTheUnhandledMember(@TempDir Path dir) throws Exception {
        Map<String, String> sources = new LinkedHashMap<>();
        sources.put(
                DTO,
                """
                package com.example;
                import org.kekrop.web.Example;
                import org.kekrop.web.UploadedFile;
                public class Dto {
                    @Example("t") public String title;
                    @Example("s") String secret;
                    public UploadedFile attachment;
                }
                """);
        sources.put(
                CONTROLLER,
                VariantsFixtures.controller(
                        "ProbeController",
                        """
                            @Post("/up")
                            public static @NotNull String up(@Body @NotNull Dto body) {
                                return "ok";
                            }
                        """,
                        """
                            @Post("/echo")
                            public static @NotNull Dto echo() {
                                return new Dto();
                            }
                        """));

        Map<String, Object> fragment = openApi(VariantsFixtures.compile(dir, sources));

        Map<String, Object> up = operation(fragment, "/up");
        Map<String, Object> media =
                asMap(
                        asMap(asMap(up.get("requestBody")).get("content"))
                                .get("multipart/form-data"));
        assertThat(asMap(media.get("schema")).get("$ref"))
                .isEqualTo("#/components/schemas/com.example.DtoMultipart");
        assertMembers(resolve(fragment, media.get("schema")), "title", "secret", "attachment");
        assertThat(asMap(media.get("example"))).containsOnlyKeys("title", "secret");
        assertMembers(component(fragment), "title", "attachment");
    }

    // === the mapper
    // =========================================================================================

    /**
     * Measures on the compiled {@code Dto} whether the real mapper reads {@code secret} from JSON and whether it
     * writes it.
     */
    private static void assertMapperHandles(@NotNull Path dir, boolean read, boolean written)
            throws Exception {
        try (URLClassLoader loader = new URLClassLoader(new URL[] {dir.toUri().toURL()})) {
            Class<?> type = loader.loadClass(DTO);
            Object bound = KekropJson.readValue("{\"name\":\"a\",\"secret\":\"x\"}", type);
            var field = type.getDeclaredField("secret");
            field.setAccessible(true);
            assertThat("x".equals(field.get(bound))).as("the mapper reads it").isEqualTo(read);
            // A record component the mapper did not read is null and omitted: give the writer a
            // value.
            if (type.isRecord()) {
                bound = type.getConstructor(String.class, String.class).newInstance("a", "x");
            }
            String json = KekropJson.writeValueAsString(bound);
            assertThat(json.contains("\"secret\""))
                    .as("the mapper writes %s", json)
                    .isEqualTo(written);
        }
    }

    // === the documents
    // ======================================================================================

    @NotNull
    private static Map<String, KekropClass<?>> compileRoute(
            @NotNull Path dir, @NotNull String source) throws Exception {
        Map<String, String> sources = new LinkedHashMap<>();
        sources.put(DTO, source);
        sources.put(
                CONTROLLER,
                VariantsFixtures.controller(
                        "ProbeController",
                        """
                            @Post("/probe")
                            public static @NotNull Dto probe(@Body @NotNull Dto body) {
                                return body;
                            }
                        """));
        return VariantsFixtures.compile(dir, sources);
    }

    @NotNull
    private static Map<String, KekropClass<?>> compileSocket(
            @NotNull Path dir, @NotNull String source) throws Exception {
        Map<String, String> sources = new LinkedHashMap<>();
        sources.put(DTO, source);
        sources.put(
                SOCKET,
                """
                package com.example;
                import org.jetbrains.annotations.NotNull;
                @org.kekrop.web.Socket("/probe")
                public class ProbeSocket {
                    @org.kekrop.web.OnMessage("values")
                    @org.kekrop.web.ToSender
                    public static @NotNull Dto onValues(@NotNull Dto values) {
                        return values;
                    }
                }
                """);
        return VariantsFixtures.compile(dir, sources);
    }

    @NotNull
    private static Map<String, Object> openApi(@NotNull Map<String, KekropClass<?>> compiled)
            throws Exception {
        FragmentContext ctx = BodyTypeFixtures.context(compiled, CONTROLLER);
        OpenApiFragmentGenerator.generate(ctx, HttpVerb.POST);
        return ctx.fragment();
    }

    @NotNull
    private static Map<String, Object> asyncApi(@NotNull Map<String, KekropClass<?>> compiled)
            throws Exception {
        FragmentContext ctx = BodyTypeFixtures.context(compiled, SOCKET);
        SocketAsyncApiGenerator.generate(ctx);
        return ctx.fragment();
    }

    @NotNull
    private static Map<String, Object> component(@NotNull Map<String, Object> fragment) {
        return resolve(fragment, Map.of("$ref", "#/components/schemas/" + DTO));
    }

    @NotNull
    private static Map<String, Object> operation(
            @NotNull Map<String, Object> fragment, @NotNull String path) {
        return asMap(asMap(asMap(fragment.get("paths")).get(path)).get("post"));
    }

    @NotNull
    private static Map<String, Object> requestMedia(@NotNull Map<String, Object> fragment) {
        Map<String, Object> body = asMap(operation(fragment, "/probe").get("requestBody"));
        return asMap(asMap(body.get("content")).get("application/json"));
    }

    @NotNull
    private static Map<String, Object> responseMedia(@NotNull Map<String, Object> fragment) {
        Map<String, Object> responses = asMap(operation(fragment, "/probe").get("responses"));
        return asMap(asMap(asMap(responses.get("200")).get("content")).get("application/json"));
    }

    private static void assertMembers(
            @NotNull Map<String, Object> schema, @NotNull String... members) {
        assertThat(asMap(schema.get("properties"))).containsOnlyKeys(members);
        assertThat(asList(schema.get("required"))).containsExactlyElementsOf(List.of(members));
    }

    /** The incoming and the outgoing message each carry one example with exactly these members. */
    private static void assertMessageExamples(
            @NotNull Map<String, Object> fragment, @NotNull String... members) {
        Map<String, Object> messages = asMap(asMap(fragment.get("components")).get("messages"));
        List<Object> examples =
                messages.entrySet().stream()
                        .filter(e -> !e.getKey().equals("SocketError"))
                        .map(e -> asList(asMap(e.getValue()).get("examples")).getFirst())
                        .toList();

        assertThat(examples).hasSize(2);
        for (Object example : examples) {
            assertThat(asMap(asMap(example).get("payload"))).containsOnlyKeys(members);
        }
    }
}
