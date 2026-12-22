package org.kekrop.web.handler.route;

import static org.assertj.core.api.Assertions.assertThat;
import static org.kekrop.web.handler.route.VariantsFixtures.asList;
import static org.kekrop.web.handler.route.VariantsFixtures.asMap;
import static org.kekrop.web.handler.route.VariantsFixtures.resolve;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.web.handler.route.VariantsFixtures.FragmentContext;

/**
 * Task #958, the object schema of a DTO in the OpenAPI and the AsyncAPI fragment names each property, and lists it
 * in {@code required}, by its Jackson name: {@code @JsonProperty}, a class-level {@code @JsonNaming}; a
 * {@code @JsonIgnore}d member is absent, a {@code @JsonAlias} adds no property, and a DTO with no rename is unchanged.
 */
class JacksonNamesSchemaTest {

    private static final String CONTROLLER = "com.example.NamedController";
    private static final String SOCKET = "com.example.NamedSocket";

    private static final String RENAMED =
            """
            package com.example;
            import com.fasterxml.jackson.annotation.JsonProperty;
            import org.jetbrains.annotations.NotNull;
            public record Renamed(@JsonProperty("display_name") @NotNull String displayName, int count) {
            }
            """;

    private static final String SNAKE =
            """
            package com.example;
            import com.fasterxml.jackson.databind.PropertyNamingStrategies;
            import com.fasterxml.jackson.databind.annotation.JsonNaming;
            import org.jetbrains.annotations.NotNull;
            @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
            public record Snake(@NotNull String displayName, int retryCount) {
            }
            """;

    private static final String IGNORED =
            """
            package com.example;
            import com.fasterxml.jackson.annotation.JsonIgnore;
            import org.jetbrains.annotations.NotNull;
            public record Ignored(@NotNull String name, @JsonIgnore @NotNull String secret, int count) {
            }
            """;

    private static final String ALIASED =
            """
            package com.example;
            import com.fasterxml.jackson.annotation.JsonAlias;
            import org.jetbrains.annotations.NotNull;
            public record Aliased(@JsonAlias({"user", "login"}) @NotNull String userName, int count) {
            }
            """;

    private static final String EX_RENAMED =
            """
            package com.example;
            import com.fasterxml.jackson.annotation.JsonProperty;
            import org.jetbrains.annotations.NotNull;
            import org.kekrop.web.Example;
            public record Renamed(@JsonProperty("display_name") @Example("Widget") @NotNull String displayName,
                                  @Example("3") int count) {
            }
            """;

    private static final String EX_SNAKE =
            """
            package com.example;
            import com.fasterxml.jackson.databind.PropertyNamingStrategies;
            import com.fasterxml.jackson.databind.annotation.JsonNaming;
            import org.jetbrains.annotations.NotNull;
            import org.kekrop.web.Example;
            @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
            public record Snake(@Example("Widget") @NotNull String displayName, @Example("3") int retryCount) {
            }
            """;

    private static final String EX_IGNORED =
            """
            package com.example;
            import com.fasterxml.jackson.annotation.JsonIgnore;
            import org.jetbrains.annotations.NotNull;
            import org.kekrop.web.Example;
            public record Ignored(@Example("a") @NotNull String name, @JsonIgnore @Example("s") @NotNull String secret,
                                  @Example("3") int count) {
            }
            """;

    private static final String EX_PLAIN =
            """
            package com.example;
            import org.jetbrains.annotations.NotNull;
            import org.kekrop.web.Example;
            public record Plain(@Example("Widget") @NotNull String displayName, @Example("3") int retryCount) {
            }
            """;

    private static final String UPLOAD =
            """
            package com.example;
            import com.fasterxml.jackson.annotation.JsonIgnore;
            import com.fasterxml.jackson.annotation.JsonProperty;
            import com.fasterxml.jackson.databind.PropertyNamingStrategies;
            import com.fasterxml.jackson.databind.annotation.JsonNaming;
            import org.kekrop.web.Example;
            import org.kekrop.web.UploadedFile;
            @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
            public class Upload {
                @JsonProperty("doc_title") @Example("Report") public String docTitle;
                @JsonIgnore @Example("memo") public String secretNote;
                @Example("Ann") public String authorName;
                public UploadedFile attachment;
            }
            """;

    private static final String SHAPE =
            """
            package com.example;
            import org.kekrop.web.Variants;
            @Variants(by = "type")
            public sealed interface Shape permits Circle {
            }
            """;

    private static final String CIRCLE =
            """
            package com.example;
            import com.fasterxml.jackson.annotation.JsonProperty;
            import org.kekrop.web.Variant;
            @Variant("circle")
            public record Circle(@JsonProperty("radius_cm") int radiusCm, int count) implements Shape {
            }
            """;

    private static final String PLAIN_UPLOAD =
            """
            package com.example;
            import org.kekrop.web.UploadedFile;
            public class PlainUpload {
                public String title;
                public UploadedFile attachment;
            }
            """;

    private static final String UP_ROUTE =
            """
                @Post("/up")
                public static @NotNull String up(@Body @NotNull %1$s body) {
                    return "ok";
                }
            """;

    private static final String ECHO_ROUTE =
            """
                @Post("/echo")
                public static @NotNull %1$s echo() {
                    return new %1$s();
                }
            """;

    private static final String DOWNLOAD_ROUTE =
            """
                @Get("/down")
                public static @NotNull %1$s down() {
                    return new %1$s();
                }
            """;

    private static final String PLAIN =
            """
            package com.example;
            import org.jetbrains.annotations.NotNull;
            public record Plain(@NotNull String displayName, int retryCount) {
            }
            """;

    // Pins WEB-HANDLER-RECORDS-12, WEB-HANDLER-RECORDS-11.
    @Test
    @DisplayName(
            "a @JsonProperty member is documented under its Jackson name, in properties and in required")
    void jsonPropertyNamesThePropertyAndTheRequiredEntry(@TempDir Path dir) throws Exception {
        Map<String, Object> schema = openApiBody(dir, "Renamed", RENAMED);

        assertThat(asMap(schema.get("properties"))).containsOnlyKeys("display_name", "count");
        assertThat(asList(schema.get("required"))).containsExactly("display_name", "count");
    }

    // Pins WEB-HANDLER-RECORDS-12.
    @Test
    @DisplayName("a class-level @JsonNaming snake case strategy documents the snake case names")
    void jsonNamingNamesEveryProperty(@TempDir Path dir) throws Exception {
        Map<String, Object> schema = openApiBody(dir, "Snake", SNAKE);

        assertThat(asMap(schema.get("properties"))).containsOnlyKeys("display_name", "retry_count");
        assertThat(asList(schema.get("required"))).containsExactly("display_name", "retry_count");
    }

    // Pins WEB-HANDLER-RECORDS-12.
    @Test
    @DisplayName("a @JsonIgnore member is neither a property nor a required entry")
    void jsonIgnoreMemberIsAbsent(@TempDir Path dir) throws Exception {
        Map<String, Object> schema = openApiBody(dir, "Ignored", IGNORED);

        assertThat(asMap(schema.get("properties"))).containsOnlyKeys("name", "count");
        assertThat(asList(schema.get("required"))).containsExactly("name", "count");
    }

    // Pins WEB-HANDLER-RECORDS-12.
    @Test
    @DisplayName("a @JsonAlias member appears under its primary name only, never under an alias")
    void jsonAliasAddsNoProperty(@TempDir Path dir) throws Exception {
        Map<String, Object> schema = openApiBody(dir, "Aliased", ALIASED);

        assertThat(asMap(schema.get("properties"))).containsOnlyKeys("userName", "count");
        assertThat(asList(schema.get("required"))).containsExactly("userName", "count");
    }

    // Pins WEB-HANDLER-RECORDS-12, WEB-HANDLER-RECORDS-6.
    @Test
    @DisplayName(
            "the AsyncAPI payload of a socket message DTO names @JsonProperty and @JsonNaming members by their "
                    + "Jackson name")
    void asyncApiPayloadUsesJacksonNames(@TempDir Path dir) throws Exception {
        Map<String, Object> fragment =
                asyncFragment(dir, Map.of("Renamed", RENAMED, "Snake", SNAKE));

        Map<String, Object> renamed = payload(fragment, "in:renamed");
        Map<String, Object> snake = payload(fragment, "in:snake");

        assertThat(asMap(renamed.get("properties"))).containsOnlyKeys("display_name", "count");
        assertThat(asList(renamed.get("required"))).containsExactly("display_name", "count");
        assertThat(asMap(snake.get("properties"))).containsOnlyKeys("display_name", "retry_count");
        assertThat(asList(snake.get("required"))).containsExactly("display_name", "retry_count");
    }

    // Pins WEB-HANDLER-RECORDS-12.
    @Test
    @DisplayName(
            "the AsyncAPI payload of a socket message DTO omits a @JsonIgnore member and names an aliased member "
                    + "by its primary name only")
    void asyncApiPayloadHonoursIgnoreAndAlias(@TempDir Path dir) throws Exception {
        Map<String, Object> fragment =
                asyncFragment(dir, Map.of("Ignored", IGNORED, "Aliased", ALIASED));

        Map<String, Object> ignored = payload(fragment, "in:ignored");
        Map<String, Object> aliased = payload(fragment, "in:aliased");

        assertThat(asMap(ignored.get("properties"))).containsOnlyKeys("name", "count");
        assertThat(asList(ignored.get("required"))).containsExactly("name", "count");
        assertThat(asMap(aliased.get("properties"))).containsOnlyKeys("userName", "count");
        assertThat(asList(aliased.get("required"))).containsExactly("userName", "count");
    }

    // Pins WEB-HANDLER-RECORDS-12.
    @Test
    @DisplayName(
            "the example body keys a @JsonProperty member and a @JsonNaming member by their Jackson name")
    void exampleBodyUsesJacksonNames(@TempDir Path dir) throws Exception {
        Map<String, Object> renamed = openApiExample(dir, "Renamed", EX_RENAMED);
        Map<String, Object> snake = openApiExample(dir, "Snake", EX_SNAKE);

        assertThat(renamed).containsOnlyKeys("display_name", "count");
        assertThat(snake).containsOnlyKeys("display_name", "retry_count");
    }

    // Pins WEB-HANDLER-RECORDS-12.
    @Test
    @DisplayName("the example body omits a @JsonIgnore member")
    void exampleBodyOmitsIgnoredMember(@TempDir Path dir) throws Exception {
        Map<String, Object> example = openApiExample(dir, "Ignored", EX_IGNORED);

        assertThat(example).containsOnlyKeys("name", "count");
    }

    // Pins WEB-HANDLER-RECORDS-12.
    @Test
    @DisplayName("the example body of a DTO with no rename keeps its Java names")
    void exampleBodyOfPlainDtoIsUnchanged(@TempDir Path dir) throws Exception {
        Map<String, Object> example = openApiExample(dir, "Plain", EX_PLAIN);

        assertThat(example).containsOnlyKeys("displayName", "retryCount");
    }

    // Pins WEB-HANDLER-RECORDS-12, WEB-HANDLER-MULTIPART-3.
    @Test
    @DisplayName(
            "a multipart body keeps its Java field names in the schema, required and example, and ignores "
                    + "@JsonProperty, @JsonNaming and @JsonIgnore, because the parts bind by field name")
    void multipartBodyKeepsJavaNames(@TempDir Path dir) throws Exception {
        Map<String, String> sources = VariantsFixtures.plus(Map.of(), "com.example.Upload", UPLOAD);
        sources =
                VariantsFixtures.plus(
                        sources,
                        CONTROLLER,
                        VariantsFixtures.controller(
                                "NamedController",
                                VariantsFixtures.postRoute("one", "/one", "Upload")));
        Map<String, KekropClass<?>> compiled = VariantsFixtures.compile(dir, sources);
        FragmentContext ctx =
                new FragmentContext(
                        VariantsFixtures.plainClassOf(compiled, CONTROLLER),
                        VariantsFixtures.neighborsOf(compiled, CONTROLLER));

        OpenApiFragmentGenerator.generate(ctx, HttpVerb.POST);

        Map<String, Object> fragment = ctx.fragment();
        Map<String, Object> post =
                asMap(asMap(asMap(fragment.get("paths")).get("/one")).get("post"));
        Map<String, Object> media =
                asMap(
                        asMap(asMap(post.get("requestBody")).get("content"))
                                .get("multipart/form-data"));
        Map<String, Object> schema = resolve(fragment, media.get("schema"));
        assertThat(asMap(schema.get("properties")))
                .containsOnlyKeys("docTitle", "secretNote", "authorName", "attachment");
        assertThat(asList(schema.get("required")))
                .containsExactly("docTitle", "secretNote", "authorName", "attachment");
        assertThat(asMap(media.get("example")))
                .containsOnlyKeys("docTitle", "secretNote", "authorName");
    }

    // Pins WEB-HANDLER-RECORDS-12.
    @Test
    @DisplayName(
            "a @Variants variant record documents a @JsonProperty member by its Jackson name in the variant schema")
    void variantRecordUsesJacksonNames(@TempDir Path dir) throws Exception {
        Map<String, String> sources = VariantsFixtures.plus(Map.of(), "com.example.Shape", SHAPE);
        sources = VariantsFixtures.plus(sources, "com.example.Circle", CIRCLE);
        sources =
                VariantsFixtures.plus(
                        sources,
                        CONTROLLER,
                        VariantsFixtures.controller(
                                "NamedController",
                                VariantsFixtures.postRoute("one", "/one", "Shape")));
        Map<String, KekropClass<?>> compiled = VariantsFixtures.compile(dir, sources);
        FragmentContext ctx =
                new FragmentContext(
                        VariantsFixtures.plainClassOf(compiled, CONTROLLER),
                        VariantsFixtures.neighborsOf(compiled, CONTROLLER));

        OpenApiFragmentGenerator.generate(ctx, HttpVerb.POST);

        Map<String, Object> circle =
                resolve(ctx.fragment(), Map.of("$ref", "#/components/schemas/com.example.Circle"));
        assertThat(asMap(circle.get("properties"))).containsOnlyKeys("type", "radius_cm", "count");
        assertThat(asList(circle.get("required")))
                .containsExactlyInAnyOrder("type", "radius_cm", "count");
    }

    // Pins WEB-HANDLER-RECORDS-13, WEB-HANDLER-RECORDS-12.
    @Test
    @DisplayName(
            "a renamed DTO that is a multipart body on one route and a JSON response on another gets the plain "
                    + "key with Jackson names and the Multipart key with Java names")
    void multipartAndJsonUsesGetTwoComponents(@TempDir Path dir) throws Exception {
        Map<String, Object> fragment = postFragment(dir, "Upload", UPLOAD, UP_ROUTE, ECHO_ROUTE);

        assertTwoComponents(fragment, "com.example.Upload");
    }

    // Pins WEB-HANDLER-RECORDS-13.
    @Test
    @DisplayName(
            "declaring the routes in the opposite order gives the identical components and references")
    void routeOrderDoesNotChangeTheComponents(@TempDir Path first, @TempDir Path second)
            throws Exception {
        Map<String, Object> multipartFirst =
                postFragment(first, "Upload", UPLOAD, UP_ROUTE, ECHO_ROUTE);
        Map<String, Object> jsonFirst =
                postFragment(second, "Upload", UPLOAD, ECHO_ROUTE, UP_ROUTE);

        assertTwoComponents(jsonFirst, "com.example.Upload");
        assertThat(schemasOf(jsonFirst)).isEqualTo(schemasOf(multipartFirst));
    }

    // Pins WEB-HANDLER-RECORDS-13.
    @Test
    @DisplayName(
            "a multipart POST and a JSON GET of the same renamed DTO land in two fragments whose components "
                    + "agree key by key, so their union by key holds the plain key and the Multipart key")
    void fragmentsOfDifferentVerbsAgreeOnTheKeys(@TempDir Path dir) throws Exception {
        Map<String, String> sources = VariantsFixtures.plus(Map.of(), "com.example.Upload", UPLOAD);
        sources =
                VariantsFixtures.plus(
                        sources,
                        "com.example.UpController",
                        VariantsFixtures.controller(
                                "UpController", String.format(UP_ROUTE, "Upload")));
        sources =
                VariantsFixtures.plus(
                        sources,
                        "com.example.DownController",
                        VariantsFixtures.controller(
                                "DownController", String.format(DOWNLOAD_ROUTE, "Upload")));
        Map<String, KekropClass<?>> compiled = VariantsFixtures.compile(dir, sources);
        FragmentContext post =
                new FragmentContext(
                        VariantsFixtures.plainClassOf(compiled, "com.example.UpController"),
                        VariantsFixtures.neighborsOf(compiled, "com.example.UpController"));
        FragmentContext get =
                new FragmentContext(
                        VariantsFixtures.plainClassOf(compiled, "com.example.DownController"),
                        VariantsFixtures.neighborsOf(compiled, "com.example.DownController"));

        OpenApiFragmentGenerator.generate(post, HttpVerb.POST);
        OpenApiFragmentGenerator.generate(get, HttpVerb.GET);

        Map<String, Object> postFragment = post.fragment();
        Map<String, Object> getFragment = get.fragment();
        Map<String, Object> union = new LinkedHashMap<>(schemasOf(postFragment));
        schemasOf(getFragment)
                .forEach((key, schema) -> {
                    if (union.containsKey(key)) {
                        assertThat(union.get(key))
                                .as("component %s in both fragments", key)
                                .isEqualTo(schema);
                    }
                    union.put(key, schema);
                });
        assertThat(union).containsKeys("com.example.Upload", "com.example.UploadMultipart");
        assertThat(asMap(asMap(union.get("com.example.Upload")).get("properties")))
                .containsOnlyKeys("doc_title", "author_name", "attachment");
        assertThat(asMap(asMap(union.get("com.example.UploadMultipart")).get("properties")))
                .containsOnlyKeys("docTitle", "secretNote", "authorName", "attachment");
        assertThat(requestRef(postFragment, "/up", "post"))
                .isEqualTo("#/components/schemas/com.example.UploadMultipart");
        assertThat(responseRef(getFragment, "/down", "get"))
                .isEqualTo("#/components/schemas/com.example.Upload");
    }

    // Pins WEB-HANDLER-RECORDS-13.
    @Test
    @DisplayName(
            "a DTO with no rename used as a multipart body and as a JSON response gives a single component")
    void unrenamedDtoKeepsOneComponent(@TempDir Path dir) throws Exception {
        Map<String, Object> fragment =
                postFragment(dir, "PlainUpload", PLAIN_UPLOAD, UP_ROUTE, ECHO_ROUTE);

        assertThat(schemasOf(fragment))
                .containsKey("com.example.PlainUpload")
                .doesNotContainKey("com.example.PlainUploadMultipart");
        assertThat(requestRef(fragment, "/up", "post"))
                .isEqualTo("#/components/schemas/com.example.PlainUpload");
        assertThat(responseRef(fragment, "/echo", "post"))
                .isEqualTo("#/components/schemas/com.example.PlainUpload");
    }

    private static void assertTwoComponents(
            @NotNull Map<String, Object> fragment, @NotNull String key) {
        Map<String, Object> schemas = schemasOf(fragment);
        assertThat(schemas).containsKeys(key, key + "Multipart");
        assertThat(asMap(asMap(schemas.get(key)).get("properties")))
                .containsOnlyKeys("doc_title", "author_name", "attachment");
        assertThat(asMap(asMap(schemas.get(key + "Multipart")).get("properties")))
                .containsOnlyKeys("docTitle", "secretNote", "authorName", "attachment");
        assertThat(requestRef(fragment, "/up", "post"))
                .isEqualTo("#/components/schemas/" + key + "Multipart");
        assertThat(responseRef(fragment, "/echo", "post")).isEqualTo("#/components/schemas/" + key);
    }

    @NotNull
    private static Map<String, Object> postFragment(
            @NotNull Path dir,
            @NotNull String dto,
            @NotNull String source,
            @NotNull String firstRoute,
            @NotNull String secondRoute)
            throws Exception {
        Map<String, String> sources = VariantsFixtures.plus(Map.of(), "com.example." + dto, source);
        sources =
                VariantsFixtures.plus(
                        sources,
                        CONTROLLER,
                        VariantsFixtures.controller(
                                "NamedController",
                                String.format(firstRoute, dto),
                                String.format(secondRoute, dto)));
        Map<String, KekropClass<?>> compiled = VariantsFixtures.compile(dir, sources);
        FragmentContext ctx =
                new FragmentContext(
                        VariantsFixtures.plainClassOf(compiled, CONTROLLER),
                        VariantsFixtures.neighborsOf(compiled, CONTROLLER));
        OpenApiFragmentGenerator.generate(ctx, HttpVerb.POST);
        return ctx.fragment();
    }

    @NotNull
    private static Map<String, Object> schemasOf(@NotNull Map<String, Object> fragment) {
        return asMap(asMap(fragment.get("components")).get("schemas"));
    }

    @NotNull
    private static Object requestRef(
            @NotNull Map<String, Object> fragment, @NotNull String path, @NotNull String verb) {
        Map<String, Object> operation =
                asMap(asMap(asMap(fragment.get("paths")).get(path)).get(verb));
        Map<String, Object> content = asMap(asMap(operation.get("requestBody")).get("content"));
        Map<String, Object> media = asMap(content.values().iterator().next());
        return asMap(media.get("schema")).get("$ref");
    }

    @NotNull
    private static Object responseRef(
            @NotNull Map<String, Object> fragment, @NotNull String path, @NotNull String verb) {
        Map<String, Object> operation =
                asMap(asMap(asMap(fragment.get("paths")).get(path)).get(verb));
        Map<String, Object> content =
                asMap(asMap(asMap(operation.get("responses")).get("200")).get("content"));
        return asMap(asMap(content.get("application/json")).get("schema")).get("$ref");
    }

    // Pins WEB-HANDLER-RECORDS-12.
    @Test
    @DisplayName(
            "a DTO with no rename, alias or ignored member gives byte-identical OpenAPI and AsyncAPI fragments "
                    + "to the ones of before")
    void dtoWithoutRenamesKeepsItsFragments(@TempDir Path dir) throws Exception {
        Map<String, String> sources = VariantsFixtures.plus(Map.of(), "com.example.Plain", PLAIN);
        sources =
                VariantsFixtures.plus(
                        sources,
                        CONTROLLER,
                        VariantsFixtures.controller(
                                "NamedController",
                                VariantsFixtures.postRoute("one", "/one", "Plain")));
        sources = VariantsFixtures.plus(sources, SOCKET, socket(List.of("Plain")));
        Map<String, KekropClass<?>> compiled = VariantsFixtures.compile(dir, sources);
        FragmentContext openApi =
                new FragmentContext(
                        VariantsFixtures.plainClassOf(compiled, CONTROLLER),
                        VariantsFixtures.neighborsOf(compiled, CONTROLLER));
        FragmentContext asyncApi =
                new FragmentContext(
                        VariantsFixtures.plainClassOf(compiled, SOCKET),
                        VariantsFixtures.neighborsOf(compiled, SOCKET));

        OpenApiFragmentGenerator.generate(openApi, HttpVerb.POST);
        SocketAsyncApiGenerator.generate(asyncApi);

        assertThat(openApi.rawFragment())
                .isEqualTo(VariantsOpenApiTest.golden("jackson-plain-openapi-fragment.json"));
        assertThat(asyncApi.rawFragment())
                .isEqualTo(VariantsOpenApiTest.golden("jackson-plain-asyncapi-fragment.json"));
    }

    @NotNull
    private static Map<String, Object> openApiBody(
            @NotNull Path dir, @NotNull String dto, @NotNull String source) throws Exception {
        Map<String, String> sources = VariantsFixtures.plus(Map.of(), "com.example." + dto, source);
        sources =
                VariantsFixtures.plus(
                        sources,
                        CONTROLLER,
                        VariantsFixtures.controller(
                                "NamedController", VariantsFixtures.postRoute("one", "/one", dto)));
        Map<String, KekropClass<?>> compiled = VariantsFixtures.compile(dir, sources);
        FragmentContext ctx =
                new FragmentContext(
                        VariantsFixtures.plainClassOf(compiled, CONTROLLER),
                        VariantsFixtures.neighborsOf(compiled, CONTROLLER));
        OpenApiFragmentGenerator.generate(ctx, HttpVerb.POST);
        Map<String, Object> fragment = ctx.fragment();
        Map<String, Object> post =
                asMap(asMap(asMap(fragment.get("paths")).get("/one")).get("post"));
        Map<String, Object> content = asMap(asMap(post.get("requestBody")).get("content"));
        return resolve(fragment, asMap(content.get("application/json")).get("schema"));
    }

    @NotNull
    private static Map<String, Object> openApiExample(
            @NotNull Path dir, @NotNull String dto, @NotNull String source) throws Exception {
        Map<String, String> sources = VariantsFixtures.plus(Map.of(), "com.example." + dto, source);
        sources =
                VariantsFixtures.plus(
                        sources,
                        CONTROLLER,
                        VariantsFixtures.controller(
                                "NamedController", VariantsFixtures.postRoute("one", "/one", dto)));
        Map<String, KekropClass<?>> compiled = VariantsFixtures.compile(dir, sources);
        FragmentContext ctx =
                new FragmentContext(
                        VariantsFixtures.plainClassOf(compiled, CONTROLLER),
                        VariantsFixtures.neighborsOf(compiled, CONTROLLER));
        OpenApiFragmentGenerator.generate(ctx, HttpVerb.POST);
        Map<String, Object> post =
                asMap(asMap(asMap(ctx.fragment().get("paths")).get("/one")).get("post"));
        Map<String, Object> content = asMap(asMap(post.get("requestBody")).get("content"));
        return asMap(asMap(content.get("application/json")).get("example"));
    }

    @NotNull
    private static Map<String, Object> asyncFragment(
            @NotNull Path dir, @NotNull Map<String, String> dtos) throws Exception {
        Map<String, String> sources = new LinkedHashMap<>();
        dtos.forEach((name, source) -> sources.put("com.example." + name, source));
        sources.put(SOCKET, socket(List.copyOf(dtos.keySet())));
        Map<String, KekropClass<?>> compiled = VariantsFixtures.compile(dir, sources);
        FragmentContext ctx =
                new FragmentContext(
                        VariantsFixtures.plainClassOf(compiled, SOCKET),
                        VariantsFixtures.neighborsOf(compiled, SOCKET));
        SocketAsyncApiGenerator.generate(ctx);
        return ctx.fragment();
    }

    @NotNull
    private static Map<String, Object> payload(
            @NotNull Map<String, Object> fragment, @NotNull String messageKey) {
        Map<String, Object> messages = asMap(asMap(fragment.get("components")).get("messages"));
        return resolve(fragment, asMap(messages.get(messageKey)).get("payload"));
    }

    @NotNull
    private static String socket(@NotNull List<String> dtos) {
        StringBuilder handlers = new StringBuilder();
        for (String dto : dtos) {
            handlers.append("    @OnMessage(\"")
                    .append(dto.toLowerCase())
                    .append("\")\n")
                    .append("    public static void on")
                    .append(dto)
                    .append("(@NotNull ")
                    .append(dto)
                    .append(" msg) {\n    }\n");
        }
        return """
        package com.example;
        import org.jetbrains.annotations.NotNull;
        import org.kekrop.web.OnMessage;
        import org.kekrop.web.Socket;
        @Socket("/named")
        public class NamedSocket {
        """
                + handlers
                + "}\n";
    }
}
