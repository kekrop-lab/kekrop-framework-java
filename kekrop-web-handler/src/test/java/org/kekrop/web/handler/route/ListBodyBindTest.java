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
 * Task #955, the typed bind of a top-level {@code @Body List<E>}: real sources are compiled with the real
 * {@code javac}, the dispatcher is generated, every generated class passes the shared {@code ClassFile.verify}
 * helper (inside the harness) before it is loaded, and bodies are posted through the real runtime. The route
 * methods use an element as its declared type ({@code items.get(0).name()}, an assignment to {@code Change}),
 * which is a checked cast: a body bound as a list of maps answers 500 with a {@code ClassCastException}.
 */
class ListBodyBindTest {

    private static final String ITEM = "com.example.Item";
    private static final String CONTROLLER = "com.example.ListController";
    private static final String GATED_CONTROLLER = "com.example.GatedListController";

    // Pins WEB-HANDLER-BINDING-1, WEB-HANDLER-BODYVALIDATION-1.
    @Test
    @DisplayName(
            "a @Body List<Item> of a record binds each element as an Item: items.get(0).name() answers 200 "
                    + "with the name")
    void recordListBodyBindsElementsAsTheDeclaredType(@TempDir Path dir) throws Exception {
        Route route = route(dir, withController(), CONTROLLER);

        Harness.CapturedResponse response =
                route.post("/items", "[{\"name\":\"sword\"},{\"name\":\"shield\"}]");

        assertThat(response.status).isEqualTo(200);
        assertThat(text(response)).isEqualTo("\"sword\"");
    }

    // Pins WEB-HANDLER-BINDING-1, WEB-HANDLER-VARIANTS-7.
    @Test
    @DisplayName(
            "a @Body List<Change> of a @Variants union binds each element as its variant record: a typed read "
                    + "of the first element answers 200")
    void unionListBodyBindsElementsAsTheirVariants(@TempDir Path dir) throws Exception {
        Route route = route(dir, withController(), CONTROLLER);

        Harness.CapturedResponse response =
                route.post(
                        "/changes",
                        "["
                                + "{\"type\":\"strength\",\"value\":15},"
                                + "{\"type\":\"name\",\"value\":\"x\"}]");

        assertThat(response.status).isEqualTo(200);
        assertThat(text(response)).isEqualTo("\"strength:15\"");
    }

    // Pins WEB-HANDLER-BINDING-1, WEB-HANDLER-VARIANTS-7.
    @Test
    @DisplayName(
            "control: a single @Body Change binds as its variant record and a typed read answers 200")
    void singleUnionBodyBindsAsItsVariant(@TempDir Path dir) throws Exception {
        Route route = route(dir, withController(), CONTROLLER);

        Harness.CapturedResponse response =
                route.post("/change", "{\"type\":\"strength\",\"value\":7}");

        assertThat(response.status).isEqualTo(200);
        assertThat(text(response)).isEqualTo("\"strength:7\"");
    }

    // Pins WEB-HANDLER-BINDING-1, WEB-HANDLER-BODYVALIDATION-7.
    @Test
    @DisplayName(
            "a List<Item> @Body bound by an interceptor's before(...) binds each element as an Item: the "
                    + "interceptor's typed read passes and the route answers 200")
    void interceptorListBodyBindsElementsAsTheDeclaredType(@TempDir Path dir) throws Exception {
        Map<String, String> sources = recordSources();
        sources.put(
                "com.example.Itemised",
                """
                package com.example;
                import java.lang.annotation.Retention;
                import java.lang.annotation.RetentionPolicy;
                import org.kekrop.web.Intercepts;
                @Retention(RetentionPolicy.RUNTIME)
                @Intercepts(ItemsInterceptor.class)
                public @interface Itemised {
                }
                """);
        sources.put(
                "com.example.ItemsInterceptor",
                """
                package com.example;
                import org.jetbrains.annotations.NotNull;
                import org.kekrop.web.Body;
                import org.kekrop.web.Interceptor;
                public class ItemsInterceptor implements Interceptor<String> {
                    public @NotNull String before(@Body @NotNull java.util.List<Item> items) {
                        return items.get(0).name();
                    }
                }
                """);
        sources.put(
                GATED_CONTROLLER,
                """
                package com.example;
                import org.jetbrains.annotations.NotNull;
                import org.kekrop.web.Post;
                @Itemised
                public class GatedListController {
                    @Post("/gated")
                    public static @NotNull String handle() {
                        return "ok";
                    }
                }
                """);
        Route route = route(dir, sources, GATED_CONTROLLER);

        Harness.CapturedResponse response = route.post("/gated", "[{\"name\":\"sword\"}]");

        assertThat(response.status).isEqualTo(200);
        assertThat(text(response)).isEqualTo("\"ok\"");
    }

    // Pins WEB-HANDLER-BINDING-1.
    @Test
    @DisplayName("control: a raw List @Body is unchanged and its elements arrive as maps")
    void rawListBodyIsUnchanged(@TempDir Path dir) throws Exception {
        Route route = route(dir, withController(), CONTROLLER);

        Harness.CapturedResponse response = route.post("/raw", "[{\"name\":\"sword\"}]");

        assertThat(response.status).isEqualTo(200);
        assertThat(text(response)).isEqualTo("\"map\"");
    }

    @NotNull
    private static Map<String, String> recordSources() {
        Map<String, String> sources = new LinkedHashMap<>();
        sources.put(
                ITEM,
                """
                package com.example;
                import org.jetbrains.annotations.NotNull;
                public record Item(@NotNull String name) {
                }
                """);
        return sources;
    }

    /** The union and {@code Item} fixtures plus the controller, which uses both. */
    @NotNull
    private static Map<String, String> withController() {
        Map<String, String> sources = new LinkedHashMap<>(VariantsFixtures.unionSources());
        sources.putAll(recordSources());
        sources.put(CONTROLLER, controllerSource());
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

    /** The route class: a union is used only by the routes that need it, so this is compiled with {@code Change}. */
    @NotNull
    private static String controllerSource() {
        return VariantsFixtures.controller(
                "ListController",
                """
                    @Post("/items")
                    public static @NotNull String items(@Body @NotNull java.util.List<Item> items) {
                        return items.get(0).name();
                    }
                """,
                """
                    @Post("/changes")
                    public static @NotNull String changes(@Body @NotNull java.util.List<Change> changes) {
                        Change first = changes.get(0);
                        return first instanceof Strength s ? "strength:" + s.value() : "other";
                    }
                """,
                """
                    @Post("/change")
                    public static @NotNull String change(@Body @NotNull Change change) {
                        return change instanceof Strength s ? "strength:" + s.value() : "other";
                    }
                """,
                """
                    @Post("/raw")
                    public static @NotNull String raw(@Body @NotNull java.util.List body) {
                        return body.get(0) instanceof java.util.Map ? "map" : "other";
                    }
                """);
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
