package org.kekrop.web.handler.route;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.web.handler.route.DispatcherGeneratorTest.Harness;

/**
 * Task #956, the typed bind of a {@code @Body List<E>} whose element type {@code E} is itself parameterised
 * ({@code List<Wrapper<Item>>}): real sources are compiled with the real {@code javac}, the dispatcher is generated,
 * every generated class passes the shared {@code ClassFile.verify} helper (inside the harness) before it is loaded,
 * and bodies are posted through the real runtime. The route methods read an element as its declared type
 * ({@code xs.get(0).value().name()}), which is a checked cast: a body bound with erased elements answers 500.
 */
class GenericListBodyBindTest {

    private static final String CONTROLLER = "com.example.GenericListController";
    private static final String GATED_CONTROLLER = "com.example.GatedGenericListController";

    // Pins WEB-HANDLER-BINDING-1, WEB-HANDLER-BODYVALIDATION-1.
    @Test
    @DisplayName(
            "a @Body List<Wrapper<Item>> binds each element as a Wrapper of Item: xs.get(0).value().name() "
                    + "answers 200 with the name")
    void parameterisedElementListBodyBindsElementsAsTheFullDeclaredType(@TempDir Path dir)
            throws Exception {
        Route route = route(dir, withController(), CONTROLLER);

        Harness.CapturedResponse response =
                route.post(
                        "/wrapped",
                        "[{\"value\":{\"name\":\"sword\"}},{\"value\":{\"name\":\"shield\"}}]");

        assertThat(response.status).isEqualTo(200);
        assertThat(text(response)).isEqualTo("\"sword\"");
    }

    // Pins WEB-HANDLER-BINDING-1, WEB-HANDLER-BODYVALIDATION-7.
    @Test
    @DisplayName(
            "a List<Wrapper<Item>> @Body bound by an interceptor's before(...) binds each element as a Wrapper "
                    + "of Item: the interceptor's typed read passes and the route answers 200")
    void interceptorParameterisedElementListBodyBindsElementsAsTheFullDeclaredType(
            @TempDir Path dir) throws Exception {
        Map<String, String> sources = itemSources();
        sources.put(
                "com.example.Wrapped",
                """
                package com.example;
                import java.lang.annotation.Retention;
                import java.lang.annotation.RetentionPolicy;
                import org.kekrop.web.Intercepts;
                @Retention(RetentionPolicy.RUNTIME)
                @Intercepts(WrappedInterceptor.class)
                public @interface Wrapped {
                }
                """);
        sources.put(
                "com.example.WrappedInterceptor",
                """
                package com.example;
                import org.jetbrains.annotations.NotNull;
                import org.kekrop.web.Body;
                import org.kekrop.web.Interceptor;
                public class WrappedInterceptor implements Interceptor<String> {
                    public @NotNull String before(@Body @NotNull java.util.List<Wrapper<Item>> xs) {
                        return xs.get(0).value().name();
                    }
                }
                """);
        sources.put(
                GATED_CONTROLLER,
                """
                package com.example;
                import org.jetbrains.annotations.NotNull;
                import org.kekrop.web.Post;
                @Wrapped
                public class GatedGenericListController {
                    @Post("/gated")
                    public static @NotNull String handle() {
                        return "ok";
                    }
                }
                """);
        Route route = route(dir, sources, GATED_CONTROLLER);

        Harness.CapturedResponse response =
                route.post("/gated", "[{\"value\":{\"name\":\"sword\"}}]");

        assertThat(response.status).isEqualTo(200);
        assertThat(text(response)).isEqualTo("\"ok\"");
    }

    // Pins WEB-HANDLER-BINDING-1, WEB-HANDLER-VARIANTS-7.
    @Test
    @DisplayName(
            "a @Body List<Wrapper<Change>> with a @Variants union inside the wrapper binds each wrapped value "
                    + "as its variant record: a typed read answers 200")
    void parameterisedUnionElementListBodyBindsWrappedValuesAsTheirVariants(@TempDir Path dir)
            throws Exception {
        Route route = route(dir, withController(), CONTROLLER);

        Harness.CapturedResponse response =
                route.post(
                        "/wrapped-changes",
                        "["
                                + "{\"value\":{\"type\":\"strength\",\"value\":15}},"
                                + "{\"value\":{\"type\":\"name\",\"value\":\"x\"}}]");

        assertThat(response.status).isEqualTo(200);
        assertThat(text(response)).isEqualTo("\"strength:15\"");
    }

    // Pins WEB-HANDLER-BINDING-1.
    @Test
    @DisplayName(
            "a @Body List<Wrapper<?>> binds each element as a Wrapper: a typed read of the first element answers 200")
    void wildcardElementArgumentIsBoundAsObject(@TempDir Path dir) throws Exception {
        Route route = route(dir, withController(), CONTROLLER);

        Harness.CapturedResponse response =
                route.post("/wild", "[{\"value\":{\"name\":\"sword\"}}]");

        assertThat(response.status).isEqualTo(200);
        assertThat(text(response)).isEqualTo("\"map\"");
    }

    // Pins WEB-HANDLER-BINDING-1.
    @Test
    @DisplayName(
            "a @Body List<Wrapper<? extends Item>> binds the wrapped value as an Item: xs.get(0).value().name() answers 200 with the name")
    void boundedWildcardElementArgumentIsBoundByItsUpperBound(@TempDir Path dir) throws Exception {
        Route route = route(dir, withController(), CONTROLLER);

        Harness.CapturedResponse response =
                route.post("/wild-bounded", "[{\"value\":{\"name\":\"sword\"}}]");

        assertThat(response.status).isEqualTo(200);
        assertThat(text(response)).isEqualTo("\"sword\"");
    }

    // Pins WEB-HANDLER-BINDING-1.
    @Test
    @DisplayName(
            "a @Body List<? extends Item> binds each element as an Item: xs.get(0).name() answers 200 with the name")
    void boundedWildcardListElementIsBoundByItsUpperBound(@TempDir Path dir) throws Exception {
        Route route = route(dir, withController(), CONTROLLER);

        Harness.CapturedResponse response = route.post("/wild-list", "[{\"name\":\"sword\"}]");

        assertThat(response.status).isEqualTo(200);
        assertThat(text(response)).isEqualTo("\"sword\"");
    }

    // Pins WEB-HANDLER-BINDING-1.
    @Test
    @DisplayName(
            "a @Body List<Wrapper<Item[]>> binds the wrapped value as an Item array: xs.get(0).value()[0].name() answers 200 with the name")
    void arrayTypeArgumentOfAnElementIsBound(@TempDir Path dir) throws Exception {
        Route route = route(dir, withController(), CONTROLLER);

        Harness.CapturedResponse response =
                route.post("/wrapped-array", "[{\"value\":[{\"name\":\"sword\"}]}]");

        assertThat(response.status).isEqualTo(200);
        assertThat(text(response)).isEqualTo("\"sword\"");
    }

    // Pins WEB-HANDLER-BINDING-1.
    @Test
    @DisplayName(
            "a @Body List<Map<String,int[]>> binds the map value as an int array: xs.get(0).get(\"a\")[1] answers 200 with the number")
    void primitiveArrayTypeArgumentOfAnElementIsBound(@TempDir Path dir) throws Exception {
        Route route = route(dir, withController(), CONTROLLER);

        Harness.CapturedResponse response = route.post("/map-array", "[{\"a\":[1,2]}]");

        assertThat(response.status).isEqualTo(200);
        assertThat(text(response)).isEqualTo("\"2\"");
    }

    // Pins WEB-HANDLER-BINDING-1.
    @Test
    @DisplayName(
            "control: a raw List @Body stays erased next to a parameterised-element list and its elements "
                    + "arrive as maps")
    void rawListBodyStaysErased(@TempDir Path dir) throws Exception {
        Route route = route(dir, withController(), CONTROLLER);

        Harness.CapturedResponse response =
                route.post("/raw", "[{\"value\":{\"name\":\"sword\"}}]");

        assertThat(response.status).isEqualTo(200);
        assertThat(text(response)).isEqualTo("\"map\"");
    }

    /** {@code Item} and the generic record {@code Wrapper<T>}. */
    @NotNull
    private static Map<String, String> itemSources() {
        Map<String, String> sources = new LinkedHashMap<>();
        sources.put(
                "com.example.Item",
                """
                package com.example;
                import org.jetbrains.annotations.NotNull;
                public record Item(@NotNull String name) {
                }
                """);
        sources.put(
                "com.example.Wrapper",
                """
                package com.example;
                import org.jetbrains.annotations.NotNull;
                public record Wrapper<T>(@NotNull T value) {
                }
                """);
        return sources;
    }

    /** The union fixtures (without their own non-generic {@code Wrapper}), the generic ones and the controller. */
    @NotNull
    private static Map<String, String> withController() {
        Map<String, String> sources = new LinkedHashMap<>(VariantsFixtures.unionSources());
        sources.remove("com.example.Wrapper");
        sources.putAll(itemSources());
        sources.put(
                CONTROLLER,
                VariantsFixtures.controller(
                        "GenericListController",
                        """
                            @Post("/wrapped")
                            public static @NotNull String wrapped(@Body @NotNull java.util.List<Wrapper<Item>> xs) {
                                return xs.get(0).value().name();
                            }
                        """,
                        """
                            @Post("/wrapped-changes")
                            public static @NotNull String wrappedChanges(@Body @NotNull java.util.List<Wrapper<Change>> xs) {
                                Change first = xs.get(0).value();
                                return first instanceof Strength s ? "strength:" + s.value() : "other";
                            }
                        """,
                        """
                            @Post("/wild")
                            public static @NotNull String wild(@Body @NotNull java.util.List<Wrapper<?>> xs) {
                                return xs.get(0).value() instanceof java.util.Map ? "map" : "other";
                            }
                        """,
                        """
                            @Post("/wild-bounded")
                            public static @NotNull String wildBounded(@Body @NotNull java.util.List<Wrapper<? extends Item>> xs) {
                                return xs.get(0).value().name();
                            }
                        """,
                        """
                            @Post("/wild-list")
                            public static @NotNull String wildList(@Body @NotNull java.util.List<? extends Item> xs) {
                                return xs.get(0).name();
                            }
                        """,
                        """
                            @Post("/wrapped-array")
                            public static @NotNull String wrappedArray(@Body @NotNull java.util.List<Wrapper<Item[]>> xs) {
                                return xs.get(0).value()[0].name();
                            }
                        """,
                        """
                            @Post("/map-array")
                            public static @NotNull String mapArray(@Body @NotNull java.util.List<java.util.Map<String, int[]>> xs) {
                                return String.valueOf(xs.get(0).get("a")[1]);
                            }
                        """,
                        """
                            @Post("/raw")
                            public static @NotNull String raw(@Body @NotNull java.util.List body) {
                                return body.get(0) instanceof java.util.Map ? "map" : "other";
                            }
                        """));
        return sources;
    }

    @NotNull
    private static Route route(
            @NotNull Path dir, @NotNull Map<String, String> sources, @NotNull String controllerName)
            throws Exception {
        Map<String, KekropClass<?>> compiled = VariantsFixtures.compile(dir, sources);
        Harness harness = new Harness(dir);
        harness.addRealClassToUniverse(org.kekrop.web.core.json.KekropJsonParseException.class);
        harness.generate(
                VariantsFixtures.plainClassOf(compiled, controllerName),
                HttpVerb.POST,
                VariantsFixtures.neighborsOf(compiled, controllerName));
        harness.buildWriteAndVerifyGenerated();
        harness.loadAll();
        return new Route(harness, controllerName + "$PostKekropRegistrar");
    }

    @NotNull
    private static String text(@NotNull Harness.CapturedResponse response) {
        return new String(response.body, StandardCharsets.UTF_8);
    }

    private record Route(@NotNull Harness harness, @NotNull String registrar) {

        @NotNull
        Harness.CapturedResponse post(@NotNull String path, @NotNull String json) throws Exception {
            return harness.invokeRegistrar(
                    registrar,
                    harness.newRequest(
                            "POST",
                            path,
                            Map.of(),
                            Map.of(),
                            Map.of("content-type", List.of("application/json")),
                            Map.of(),
                            json.getBytes(StandardCharsets.UTF_8)));
        }
    }
}
