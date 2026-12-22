package org.kekrop.web.handler.route;

import static org.assertj.core.api.Assertions.assertThat;
import static org.kekrop.web.handler.route.VariantsFixtures.asMap;
import static org.kekrop.web.handler.route.VariantsFixtures.resolve;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.web.handler.route.VariantsFixtures.FragmentContext;

/**
 * Task #1079: a {@code List} parameter property is listed, in OpenAPI and AsyncAPI, with the schema of its full
 * generic type.
 */
class SchemaConstructorGenericsTest {

    private static final String DTO = "com.example.Dto";
    private static final String CONTROLLER = "com.example.ProbeController";
    private static final String SOCKET = "com.example.ProbeSocket";

    static Stream<Arguments> lists() {
        return Stream.of(
                Arguments.of("List<String>", "string"),
                Arguments.of("List<Integer>", "integer"),
                Arguments.of("List<Address>", "object"),
                Arguments.of("List<List<String>>", "array"));
    }

    // Pins WEB-HANDLER-CONSTRUCTORS-2.
    @ParameterizedTest(name = "{0}")
    @MethodSource("lists")
    @DisplayName("OpenAPI gives a List parameter property the schema of its elements")
    void openApiElements(@NotNull String type, @NotNull String items, @TempDir Path dir)
            throws Exception {
        Map<String, KekropClass<?>> compiled =
                VariantsFixtures.compile(
                        dir,
                        sources(
                                type,
                                CONTROLLER,
                                VariantsFixtures.controller(
                                        "ProbeController",
                                        """
                                            @Post("/probe")
                                            public static @NotNull String probe(@Body @NotNull Dto body) {
                                                return "ok";
                                            }
                                        """)));
        FragmentContext ctx = BodyTypeFixtures.context(compiled, CONTROLLER);

        OpenApiFragmentGenerator.generate(ctx, HttpVerb.POST);

        assertItems(ctx.fragment(), items);
    }

    // Pins WEB-HANDLER-CONSTRUCTORS-2.
    @ParameterizedTest(name = "{0}")
    @MethodSource("lists")
    @DisplayName("AsyncAPI gives a List parameter property the schema of its elements")
    void asyncApiElements(@NotNull String type, @NotNull String items, @TempDir Path dir)
            throws Exception {
        Map<String, KekropClass<?>> compiled =
                VariantsFixtures.compile(
                        dir,
                        sources(
                                type,
                                SOCKET,
                                """
                                package com.example;
                                import org.jetbrains.annotations.NotNull;
                                @org.kekrop.web.Socket("/probe")
                                public class ProbeSocket {
                                    @org.kekrop.web.OnMessage("values")
                                    public static void onValues(@NotNull Dto values) {}
                                }
                                """));
        FragmentContext ctx = BodyTypeFixtures.context(compiled, SOCKET);

        SocketAsyncApiGenerator.generate(ctx);

        assertItems(ctx.fragment(), items);
    }

    @NotNull
    private static Map<String, String> sources(
            @NotNull String type, @NotNull String entry, @NotNull String entrySource) {
        Map<String, String> sources = new LinkedHashMap<>();
        sources.put(
                "com.example.Address",
                "package com.example; public class Address { public String city; }");
        sources.put(
                DTO,
                "package com.example; import java.util.List; public class Dto { "
                        + "public Dto(@com.fasterxml.jackson.annotation.JsonProperty(\"more\") "
                        + type
                        + " m) {} }");
        sources.put(entry, entrySource);
        return sources;
    }

    private static void assertItems(
            @NotNull Map<String, Object> fragment, @NotNull String itemType) {
        Map<String, Object> component =
                resolve(fragment, Map.of("$ref", "#/components/schemas/" + DTO));
        Map<String, Object> more = asMap(asMap(component.get("properties")).get("more"));
        assertThat(more.get("type")).isEqualTo("array");
        Map<String, Object> items = asMap(more.get("items"));
        if (items.containsKey("$ref")) {
            items = resolve(fragment, items);
        }
        assertThat(items.get("type")).isEqualTo(itemType);
    }
}
