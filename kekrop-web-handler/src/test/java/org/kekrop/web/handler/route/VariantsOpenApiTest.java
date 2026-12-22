package org.kekrop.web.handler.route;

import static org.assertj.core.api.Assertions.assertThat;
import static org.kekrop.web.handler.route.VariantsFixtures.asList;
import static org.kekrop.web.handler.route.VariantsFixtures.asMap;
import static org.kekrop.web.handler.route.VariantsFixtures.resolve;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.engine.EngineLog;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.web.handler.route.VariantsFixtures.FragmentContext;

/**
 * Task #952, the OpenAPI fragment of a route whose body or response is, or holds, the union {@code Change}
 * ({@code by = "type"}, with the nested union {@code ItemRef}, {@code by = "kind"}): {@code oneOf} of the variant
 * schemas, a {@code discriminator} with a complete {@code mapping}, the tag property of every variant required with
 * a one-value {@code enum}, and the {@code INVALID_BODY} 422 of a checked body; and the unchanged fragment of a DTO
 * that holds no union.
 */
class VariantsOpenApiTest {

    private static final String POST_CONTROLLER = "com.example.ChangePostController";
    private static final String GET_CONTROLLER = "com.example.ChangeGetController";

    // Pins WEB-HANDLER-VARIANTS-8, WEB-HANDLER-VARIANTS-9, WEB-HANDLER-OPENAPI-12.
    @Test
    @DisplayName(
            "a body of the union Change is a oneOf of the variant schemas with a discriminator and a complete "
                    + "mapping, and the nested union ItemRef has the same shape")
    void unionBodyIsOneOfWithDiscriminator(@TempDir Path dir) throws Exception {
        Map<String, Object> fragment = postFragment(dir);

        Object schema = bodySchema(fragment, "/change");

        VariantsFixtures.assertChangeAndItemRefSchemas(fragment, schema);
    }

    // Pins WEB-HANDLER-VARIANTS-8, WEB-HANDLER-VARIANTS-9.
    @Test
    @DisplayName("a List body of the union is an array whose items are the union schema")
    void listBodyOfUnionHasUnionItems(@TempDir Path dir) throws Exception {
        Map<String, Object> fragment = postFragment(dir);

        Map<String, Object> array = resolve(fragment, bodySchema(fragment, "/changes"));

        assertThat(array.get("type")).isEqualTo("array");
        VariantsFixtures.assertChangeAndItemRefSchemas(fragment, array.get("items"));
    }

    // Pins WEB-HANDLER-VARIANTS-8, WEB-HANDLER-VARIANTS-9.
    @Test
    @DisplayName(
            "a DTO member and a List member of the union type are documented as the union schema")
    void unionMembersOfADtoAreOneOf(@TempDir Path dir) throws Exception {
        Map<String, Object> fragment = postFragment(dir);

        Map<String, Object> wrapper = resolve(fragment, bodySchema(fragment, "/wrapped"));

        Map<String, Object> properties = asMap(wrapper.get("properties"));
        VariantsFixtures.assertChangeAndItemRefSchemas(fragment, properties.get("change"));
        Map<String, Object> history = resolve(fragment, properties.get("history"));
        assertThat(history.get("type")).isEqualTo("array");
        VariantsFixtures.assertChangeAndItemRefSchemas(fragment, history.get("items"));
    }

    // Pins WEB-HANDLER-VARIANTS-8, WEB-HANDLER-VARIANTS-9.
    @Test
    @DisplayName(
            "a response of the union Change and a List response of it are documented as the union schema")
    void unionResponseIsOneOfWithDiscriminator(@TempDir Path dir) throws Exception {
        Map<String, Object> fragment = getFragment(dir);

        Object single = successSchema(fragment, "/current");
        Map<String, Object> array = resolve(fragment, successSchema(fragment, "/currents"));

        VariantsFixtures.assertChangeAndItemRefSchemas(fragment, single);
        assertThat(array.get("type")).isEqualTo("array");
        VariantsFixtures.assertChangeAndItemRefSchemas(fragment, array.get("items"));
    }

    // Pins WEB-HANDLER-VARIANTS-10, WEB-HANDLER-FAILURECODES-4, WEB-HANDLER-OPENAPI-7.
    @Test
    @DisplayName(
            "a route whose body is a union, a List of it or a DTO holding it lists INVALID_BODY and a 422 response")
    void unionBodyDocumentsInvalidBody(@TempDir Path dir) throws Exception {
        Map<String, Object> fragment = postFragment(dir);

        for (String path : List.of("/change", "/changes", "/wrapped")) {
            Map<String, Object> responses =
                    asMap(operation(fragment, path, "post").get("responses"));
            assertThat(responses).as("%s responses", path).containsKey("422");
            Map<String, Object> content =
                    asMap(
                            asMap(asMap(responses.get("422")).get("content"))
                                    .get("application/json"));
            Map<String, Object> code =
                    asMap(asMap(asMap(content.get("schema")).get("properties")).get("code"));
            assertThat(asList(code.get("enum")))
                    .as("%s 422 codes", path)
                    .containsExactly("INVALID_BODY");
        }
    }

    // Pins WEB-HANDLER-VARIANTS-10, WEB-HANDLER-FAILURECODES-4.
    @Test
    @DisplayName(
            "the route table lists 422 among the failure codes of a union body, a List of it and a DTO holding it")
    void unionBodyReachesTheFailureCode422(@TempDir Path dir) throws Exception {
        Map<String, String> sources = postSources();
        Map<String, KekropClass<?>> compiled = VariantsFixtures.compile(dir, sources);

        RouteTable table =
                RouteTableBuilder.build(new ArrayList<>(compiled.values()), EngineLog.console());

        assertThat(table.entries())
                .hasSize(3)
                .allSatisfy(entry ->
                        assertThat(entry.failureCodes()).as(entry.path()).contains(400, 422));
    }

    // Pins WEB-HANDLER-VARIANTS-9.
    @Test
    @DisplayName(
            "a DTO without unions gives byte-identical OpenAPI fragments to the ones of before: no oneOf, no "
                    + "discriminator")
    void dtoWithoutUnionsKeepsItsOpenApiFragment(@TempDir Path dir) throws Exception {
        Map<String, String> sources =
                VariantsFixtures.plus(
                        plainSources(),
                        "com.example.PlainController",
                        VariantsFixtures.controller(
                                "PlainController",
                                """
                                    @Post("/plain")
                                    public static @NotNull Plain echo(@Body @NotNull Plain body) {
                                        return body;
                                    }
                                """));
        Map<String, KekropClass<?>> compiled = VariantsFixtures.compile(dir, sources);
        FragmentContext ctx =
                new FragmentContext(
                        VariantsFixtures.plainClassOf(compiled, "com.example.PlainController"),
                        VariantsFixtures.neighborsOf(compiled, "com.example.PlainController"));

        OpenApiFragmentGenerator.generate(ctx, HttpVerb.POST);

        assertThat(ctx.rawFragment()).isEqualTo(golden("variants-plain-openapi-fragment.json"));
    }

    @NotNull
    static Map<String, String> plainSources() {
        return VariantsFixtures.plus(
                Map.of(),
                "com.example.Plain",
                """
                package com.example;
                import org.jetbrains.annotations.NotNull;
                public record Plain(@NotNull String name, int count) {
                }
                """);
    }

    @NotNull
    static String golden(@NotNull String resource) throws Exception {
        try (InputStream in = VariantsOpenApiTest.class.getResourceAsStream("/" + resource)) {
            return new String(
                    Objects.requireNonNull(in, "golden fixture missing: " + resource)
                            .readAllBytes(),
                    StandardCharsets.UTF_8);
        }
    }

    @NotNull
    private static Map<String, String> postSources() {
        return VariantsFixtures.plus(
                VariantsFixtures.unionSources(),
                POST_CONTROLLER,
                VariantsFixtures.controller(
                        "ChangePostController",
                        VariantsFixtures.postRoute("one", "/change", "Change"),
                        VariantsFixtures.postRoute("many", "/changes", "java.util.List<Change>"),
                        VariantsFixtures.postRoute("wrapped", "/wrapped", "Wrapper")));
    }

    @NotNull
    private static Map<String, Object> postFragment(@NotNull Path dir) throws Exception {
        Map<String, KekropClass<?>> compiled = VariantsFixtures.compile(dir, postSources());
        FragmentContext ctx =
                new FragmentContext(
                        VariantsFixtures.plainClassOf(compiled, POST_CONTROLLER),
                        VariantsFixtures.neighborsOf(compiled, POST_CONTROLLER));
        OpenApiFragmentGenerator.generate(ctx, HttpVerb.POST);
        return ctx.fragment();
    }

    @NotNull
    private static Map<String, Object> getFragment(@NotNull Path dir) throws Exception {
        Map<String, String> sources =
                VariantsFixtures.plus(
                        VariantsFixtures.unionSources(),
                        GET_CONTROLLER,
                        VariantsFixtures.controller(
                                "ChangeGetController",
                                """
                                    @Get("/current")
                                    public static @NotNull Change current() {
                                        return new Strength(1);
                                    }
                                """,
                                """
                                    @Get("/currents")
                                    public static @NotNull java.util.List<Change> currents() {
                                        return java.util.List.of(new Strength(1));
                                    }
                                """));
        Map<String, KekropClass<?>> compiled = VariantsFixtures.compile(dir, sources);
        FragmentContext ctx =
                new FragmentContext(
                        VariantsFixtures.plainClassOf(compiled, GET_CONTROLLER),
                        VariantsFixtures.neighborsOf(compiled, GET_CONTROLLER));
        OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET);
        return ctx.fragment();
    }

    @NotNull
    private static Map<String, Object> operation(
            @NotNull Map<String, Object> fragment, @NotNull String path, @NotNull String verb) {
        return asMap(asMap(asMap(fragment.get("paths")).get(path)).get(verb));
    }

    @NotNull
    private static Object bodySchema(@NotNull Map<String, Object> fragment, @NotNull String path) {
        Map<String, Object> content =
                asMap(asMap(operation(fragment, path, "post").get("requestBody")).get("content"));
        return asMap(content.get("application/json")).get("schema");
    }

    @NotNull
    private static Object successSchema(
            @NotNull Map<String, Object> fragment, @NotNull String path) {
        Map<String, Object> responses = asMap(operation(fragment, path, "get").get("responses"));
        Map<String, Object> content = asMap(asMap(responses.get("200")).get("content"));
        return asMap(content.get("application/json")).get("schema");
    }
}
