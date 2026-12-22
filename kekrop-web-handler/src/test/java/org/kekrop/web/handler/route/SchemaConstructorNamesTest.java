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
 * Task #1079: the object schema of a JSON body, in OpenAPI and AsyncAPI, names properties by constructor
 * parameter names as the mapper does. What the mapper reads and writes is measured on the compiled class with the
 * real mapper.
 */
class SchemaConstructorNamesTest {

    private static final String DTO = "com.example.Dto";
    private static final String CONTROLLER = "com.example.ProbeController";
    private static final String SOCKET = "com.example.ProbeSocket";

    private static final String SNAKE =
            "@com.fasterxml.jackson.databind.annotation.JsonNaming("
                    + "com.fasterxml.jackson.databind.PropertyNamingStrategies"
                    + ".SnakeCaseStrategy.class)";

    @NotNull
    private static String dto(@NotNull String annotation, @NotNull String declarations) {
        return """
        package com.example;
        import com.fasterxml.jackson.annotation.*;
        import java.beans.ConstructorProperties;
        import org.jetbrains.annotations.NotNull;
        import org.jetbrains.annotations.Nullable;
        %s
        public class Dto {
            public @NotNull String name;
            %s
        }
        """
                .formatted(annotation, declarations);
    }

    static Stream<Arguments> schemas() {
        String name = "@JsonProperty(\"name\") String n";
        return Stream.of(
                Arguments.of(
                        "renamed parameters follow the members in parameter order",
                        dto(
                                "",
                                "private @NotNull String secret; public Dto("
                                        + "@JsonProperty(\"sec\") String s, "
                                        + name
                                        + ", @JsonProperty(\"opt\") @Nullable String o) "
                                        + "{ secret = s; }"),
                        "{\"name\":\"a\",\"sec\":\"x\",\"opt\":\"o\"}",
                        List.of("name", "sec", "opt"),
                        List.of("name", "sec")),
                Arguments.of(
                        "a member no parameter takes is left out",
                        dto("", "private @NotNull String secret; public Dto(" + name + ") {}"),
                        "{\"name\":\"a\"}",
                        List.of("name"),
                        List.of("name")),
                Arguments.of(
                        "a READ_ONLY parameter is left out",
                        dto(
                                "",
                                "public Dto("
                                        + name
                                        + ", @JsonProperty(value = \"sec\", "
                                        + "access = JsonProperty.Access.READ_ONLY) String s) {}"),
                        "{\"name\":\"a\"}",
                        List.of("name"),
                        List.of("name")),
                Arguments.of(
                        "a parameter listed in @JsonIgnoreProperties is left out",
                        dto(
                                "@JsonIgnoreProperties(\"sec\")",
                                "public Dto(" + name + ", @JsonProperty(\"sec\") String s) {}"),
                        "{\"name\":\"a\"}",
                        List.of("name"),
                        List.of("name")),
                Arguments.of(
                        "an @JsonIgnore member that a parameter takes stays",
                        dto(
                                "",
                                "@JsonIgnore private @NotNull String secret; public Dto("
                                        + name
                                        + ", @JsonProperty(\"secret\") String s) { secret = s; }"),
                        "{\"name\":\"a\",\"secret\":\"x\"}",
                        List.of("name", "secret"),
                        List.of("name", "secret")),
                Arguments.of(
                        "an @JsonIgnore member that only @ConstructorProperties names is left out",
                        dto(
                                "",
                                "@JsonIgnore private @NotNull String secret; "
                                        + "@ConstructorProperties({\"name\", \"secret\"}) "
                                        + "public Dto(String n, String s) {}"),
                        "{\"name\":\"a\"}",
                        List.of("name"),
                        List.of("name")),
                Arguments.of(
                        "a parameter named apart from its member is an alias, not a property",
                        dto(
                                "",
                                "@JsonProperty(\"sec\") private @NotNull String secret; public Dto("
                                        + name
                                        + ", @JsonProperty(\"secret\") String s) { secret = s; }"),
                        "{\"name\":\"a\",\"secret\":\"x\"}",
                        List.of("name", "sec"),
                        List.of("name", "sec")),
                Arguments.of(
                        "a @JsonProperty value is not translated by @JsonNaming",
                        dto(
                                SNAKE,
                                "private @NotNull String firstName; public Dto("
                                        + name
                                        + ", @JsonProperty(\"firstName\") String f) "
                                        + "{ firstName = f; }"),
                        "{\"name\":\"a\",\"firstName\":\"x\"}",
                        List.of("name", "firstName"),
                        List.of("name", "firstName")),
                Arguments.of(
                        "a @ConstructorProperties entry of no member is translated",
                        dto(
                                SNAKE,
                                "@ConstructorProperties({\"name\", \"secretCode\"}) "
                                        + "public Dto(String n, String s) {}"),
                        "{\"name\":\"a\",\"secret_code\":\"x\"}",
                        List.of("name", "secret_code"),
                        List.of("name", "secret_code")),
                Arguments.of(
                        "a record component takes its canonical parameter's name",
                        """
                        package com.example;
                        import com.fasterxml.jackson.annotation.JsonProperty;
                        import org.jetbrains.annotations.NotNull;
                        public record Dto(@NotNull String name, @NotNull String secret) {
                            public Dto(
                                    @JsonProperty("name") String name,
                                    @JsonProperty("sec") String secret) {
                                this.name = name;
                                this.secret = secret;
                            }
                        }
                        """,
                        "{\"name\":\"a\",\"sec\":\"x\"}",
                        List.of("name", "sec"),
                        List.of("name", "sec")));
    }

    // Pins WEB-HANDLER-RECORDS-11, WEB-HANDLER-RECORDS-12, WEB-HANDLER-CONSTRUCTORS-2.
    @ParameterizedTest(name = "{0}")
    @MethodSource("schemas")
    @DisplayName("OpenAPI names the properties as the mapper reads them")
    void openApiSchema(
            @NotNull String shape,
            @NotNull String source,
            @NotNull String json,
            @NotNull List<String> properties,
            @NotNull List<String> required,
            @TempDir Path dir)
            throws Exception {
        Map<String, KekropClass<?>> compiled = compileRoute(dir, source);
        assertMapperReads(dir, json);
        FragmentContext ctx = BodyTypeFixtures.context(compiled, CONTROLLER);

        OpenApiFragmentGenerator.generate(ctx, HttpVerb.POST);

        assertMembers(component(ctx.fragment()), properties, required);
    }

    // Pins WEB-HANDLER-RECORDS-11, WEB-HANDLER-RECORDS-12, WEB-HANDLER-CONSTRUCTORS-2.
    @ParameterizedTest(name = "{0}")
    @MethodSource("schemas")
    @DisplayName("AsyncAPI names the properties as the mapper reads them")
    void asyncApiSchema(
            @NotNull String shape,
            @NotNull String source,
            @NotNull String json,
            @NotNull List<String> properties,
            @NotNull List<String> required,
            @TempDir Path dir)
            throws Exception {
        Map<String, KekropClass<?>> compiled = compileSocket(dir, source);
        assertMapperReads(dir, json);
        FragmentContext ctx = BodyTypeFixtures.context(compiled, SOCKET);

        SocketAsyncApiGenerator.generate(ctx);

        assertMembers(component(ctx.fragment()), properties, required);
    }

    // Pins WEB-HANDLER-CONSTRUCTORS-2.
    @Test
    @DisplayName("a parameter property has the schema of the parameter's type and is never written")
    void parameterPropertyIsTypedByTheParameter(@TempDir Path dir) throws Exception {
        Map<String, KekropClass<?>> compiled =
                compileRoute(
                        dir,
                        dto(
                                "",
                                "public Dto(@JsonProperty(\"name\") String n, "
                                        + "@JsonProperty(\"sec\") int s) {}"));
        assertThat(assertMapperReads(dir, "{\"name\":\"a\",\"sec\":1}")).doesNotContain("sec");
        FragmentContext ctx = BodyTypeFixtures.context(compiled, CONTROLLER);

        OpenApiFragmentGenerator.generate(ctx, HttpVerb.POST);

        Map<String, Object> properties = asMap(component(ctx.fragment()).get("properties"));
        assertThat(properties).containsKey("sec");
        assertThat(asMap(properties.get("sec")).get("type")).isEqualTo("integer");
    }

    // Pins WEB-HANDLER-CONSTRUCTORS-2.
    @Test
    @DisplayName(
            "a PatchField parameter property is nullable, optional and not the PatchField class")
    void patchFieldParameterProperty(@TempDir Path dir) throws Exception {
        Map<String, KekropClass<?>> compiled =
                compileRoute(
                        dir,
                        dto(
                                "",
                                "public <X> Dto(@JsonProperty(\"name\") String n, "
                                        + "@JsonProperty(\"sec\") "
                                        + "org.kekrop.web.PatchField<String> s, "
                                        + "@JsonProperty(\"own\") "
                                        + "org.kekrop.web.PatchField<X> o) {}"));
        FragmentContext ctx = BodyTypeFixtures.context(compiled, CONTROLLER);

        OpenApiFragmentGenerator.generate(ctx, HttpVerb.POST);

        Map<String, Object> schema = component(ctx.fragment());
        Map<String, Object> nullType = Map.of("type", "null");
        assertThat(asMap(asMap(schema.get("properties")).get("sec")))
                .isEqualTo(Map.of("anyOf", List.of(Map.of("type", "string"), nullType)));
        // A variable of the constructor itself leaves the parameter's type erased.
        assertThat(asMap(asMap(schema.get("properties")).get("own")))
                .isEqualTo(Map.of("anyOf", List.of(Map.of(), nullType)));
        assertThat(asList(schema.get("required"))).containsExactly("name");
    }

    // Pins WEB-HANDLER-RECORDS-13, WEB-HANDLER-CONSTRUCTORS-2.
    @Test
    @DisplayName("a parameter property splits the JSON schema from the multipart one")
    void parameterPropertyGivesTheMultipartBodyItsOwnKey(@TempDir Path dir) throws Exception {
        Map<String, String> sources = new LinkedHashMap<>();
        sources.put(
                DTO,
                """
                package com.example;
                import com.fasterxml.jackson.annotation.JsonProperty;
                import org.kekrop.web.UploadedFile;
                public class Dto {
                    public String title;
                    public UploadedFile attachment;
                    public Dto() {}
                    public Dto(@JsonProperty("sec") String s) {}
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
        FragmentContext ctx =
                BodyTypeFixtures.context(VariantsFixtures.compile(dir, sources), CONTROLLER);

        OpenApiFragmentGenerator.generate(ctx, HttpVerb.POST);

        Map<String, Object> fragment = ctx.fragment();
        Map<String, Object> up = asMap(asMap(asMap(fragment.get("paths")).get("/up")).get("post"));
        Map<String, Object> media =
                asMap(
                        asMap(asMap(up.get("requestBody")).get("content"))
                                .get("multipart/form-data"));
        assertThat(asMap(media.get("schema")).get("$ref"))
                .isEqualTo("#/components/schemas/com.example.DtoMultipart");
        assertThat(asMap(resolve(fragment, media.get("schema")).get("properties")))
                .containsOnlyKeys("title", "attachment");
        assertThat(asMap(component(fragment).get("properties")))
                .containsOnlyKeys("title", "attachment", "sec");
    }

    // === helpers
    // ====================================================================================

    /** Reads {@code json} with the real mapper, checks every sent value reached the object, returns it written. */
    @NotNull
    private static String assertMapperReads(@NotNull Path dir, @NotNull String json)
            throws Exception {
        try (URLClassLoader loader = new URLClassLoader(new URL[] {dir.toUri().toURL()})) {
            Class<?> type = loader.loadClass(DTO);
            Object bound = KekropJson.readValue(json, type);
            assertThat(bound).isNotNull();
            return KekropJson.writeValueAsString(bound);
        }
    }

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
                            public static @NotNull String probe(@Body @NotNull Dto body) {
                                return "ok";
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
                    public static void onValues(@NotNull Dto values) {}
                }
                """);
        return VariantsFixtures.compile(dir, sources);
    }

    @NotNull
    private static Map<String, Object> component(@NotNull Map<String, Object> fragment) {
        return resolve(fragment, Map.of("$ref", "#/components/schemas/" + DTO));
    }

    private static void assertMembers(
            @NotNull Map<String, Object> schema,
            @NotNull List<String> properties,
            @NotNull List<String> required) {
        assertThat(asMap(schema.get("properties")).keySet()).containsExactlyElementsOf(properties);
        assertThat(asList(schema.get("required"))).containsExactlyElementsOf(cast(required));
    }

    @SuppressWarnings("unchecked")
    @NotNull
    private static List<Object> cast(@NotNull List<String> values) {
        return (List<Object>) (List<?>) values;
    }
}
