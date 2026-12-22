package org.kekrop.web.handler.route;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.kekrop.web.handler.route.VariantsFixtures.asMap;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.web.handler.route.DispatcherGeneratorTest.Harness;
import org.kekrop.web.handler.route.VariantsFixtures.FragmentContext;

/**
 * Task #1046, the generated body check is bounded by the type-argument nesting depth of a checked type, never by the
 * number of distinct checked types (WEB-HANDLER-BODYVALIDATION-10): a finite graph of any size is checked whole, a
 * generic DTO nested 32 type-argument levels deep builds and one nested 33 levels deep is refused. Real sources are
 * compiled with the real {@code javac}, the dispatcher is generated, every generated class passes the shared
 * {@code ClassFile.verify} helper (inside the harness) before it is loaded, and bodies are posted through the real
 * runtime.
 */
class BodyCheckDepthBoundTest {

    private static final String CONTROLLER = "com.example.WideController";

    /** The variants of the wide union. */
    private static final int VARIANTS = 21;

    /** The records of one variant's chain, the variant record itself included. */
    private static final int CHAIN = 30;

    /** The deepest type-argument nesting the check accepts (WEB-HANDLER-BODYVALIDATION-10). */
    private static final int MAX_DEPTH = 32;

    // Pins WEB-HANDLER-BODYVALIDATION-10, WEB-HANDLER-BODYVALIDATION-3.
    @Test
    @Timeout(300)
    @DisplayName(
            "a @Variants union reaching 630 distinct non-recursive record types builds, and a valid body passes")
    void wideUnionBuildsAndAValidBodyPasses(@TempDir Path dir) throws Exception {
        Route route = wideRoute(dir);

        Harness.CapturedResponse first = route.post("/wide", chainJson(0, null));
        Harness.CapturedResponse last = route.post("/wide", chainJson(VARIANTS - 1, null));

        assertThat(first.status).isEqualTo(200);
        assertThat(last.status).isEqualTo(200);
    }

    // Pins WEB-HANDLER-BODYVALIDATION-10, WEB-HANDLER-BODYVALIDATION-12,
    // WEB-HANDLER-BODYVALIDATION-4.
    @Test
    @Timeout(300)
    @DisplayName(
            "in a wide union a wrong-typed member four records deep inside one variant answers one 422 "
                    + "INVALID_BODY with exactly one INVALID_VALUE entry at its full path")
    void wrongTypedMemberDeepInsideOneVariantIsOneInvalidValueAtItsPath(@TempDir Path dir)
            throws Exception {
        Route route = wideRoute(dir);

        Harness.CapturedResponse response = route.post("/wide", chainJson(7, 4));

        assertThat(response.status).isEqualTo(422);
        Map<String, Object> body = DispatcherGeneratorTest.bodyOf(response);
        assertThat(body.get("code")).isEqualTo("INVALID_BODY");
        assertThat(errors(body))
                .extracting(e -> e.get("code"), e -> e.get("field"))
                .containsExactly(tuple("INVALID_VALUE", "next.next.next.next.count"));
    }

    // Pins WEB-HANDLER-BODYVALIDATION-10, WEB-HANDLER-BODYVALIDATION-12.
    @Test
    @Timeout(300)
    @DisplayName(
            "in a wide union a wrong-typed member at the deepest record of the last variant is reported at its path")
    void wrongTypedMemberAtTheDeepestRecordIsReported(@TempDir Path dir) throws Exception {
        Route route = wideRoute(dir);

        Harness.CapturedResponse response = route.post("/wide", chainJson(VARIANTS - 1, CHAIN - 1));

        assertThat(response.status).isEqualTo(422);
        assertThat(errors(DispatcherGeneratorTest.bodyOf(response)))
                .extracting(e -> e.get("code"), e -> e.get("field"))
                .containsExactly(tuple("INVALID_VALUE", "next.".repeat(CHAIN - 1) + "count"));
    }

    // Pins WEB-HANDLER-BODYVALIDATION-10.
    @Test
    @Timeout(300)
    @DisplayName(
            "the OpenAPI document of a route over a wide union has a schema for every one of its record types")
    void openApiDescribesEveryRecordTypeOfTheWideUnion(@TempDir Path dir) throws Exception {
        Map<String, KekropClass<?>> compiled = VariantsFixtures.compile(dir, wideSources());
        FragmentContext ctx =
                new FragmentContext(
                        VariantsFixtures.plainClassOf(compiled, CONTROLLER),
                        VariantsFixtures.neighborsOf(compiled, CONTROLLER));

        OpenApiFragmentGenerator.generate(ctx, HttpVerb.POST);

        Map<String, Object> schemas = asMap(asMap(ctx.fragment().get("components")).get("schemas"));
        List<String> expected = new ArrayList<>();
        for (int v = 0; v < VARIANTS; v++) {
            for (int j = 0; j < CHAIN; j++) {
                expected.add("com.example." + recordName(v, j));
            }
        }
        assertThat(expected).hasSizeGreaterThanOrEqualTo(600);
        assertThat(schemas.keySet()).containsAll(expected);
    }

    // Pins WEB-HANDLER-BODYVALIDATION-10.
    @Test
    @Timeout(120)
    @DisplayName(
            "a generic DTO nested exactly 32 type-argument levels deep builds, is checked whole and a valid body passes")
    void genericDtoNestedThirtyTwoLevelsDeepBuilds(@TempDir Path dir) throws Exception {
        Route route = boxRoute(dir, MAX_DEPTH);

        Harness.CapturedResponse valid = route.post("/box", boxJson(MAX_DEPTH, "\"x\""));
        Harness.CapturedResponse wrongLeaf = route.post("/box", boxJson(MAX_DEPTH, "5"));

        assertThat(valid.status).isEqualTo(200);
        assertThat(wrongLeaf.status).isEqualTo(422);
        assertThat(errors(DispatcherGeneratorTest.bodyOf(wrongLeaf)))
                .extracting(e -> e.get("code"), e -> e.get("field"))
                .containsExactly(tuple("INVALID_VALUE", "value.".repeat(MAX_DEPTH - 1) + "value"));
    }

    // Pins WEB-HANDLER-BODYVALIDATION-10.
    @Test
    @Timeout(120)
    @DisplayName(
            "a generic DTO nested 33 type-argument levels deep is refused with a RouteTableException naming the "
                    + "host class and the type, saying its arguments grow, with no count of types")
    void genericDtoNestedThirtyThreeLevelsDeepIsRefused(@TempDir Path dir) {
        assertThatThrownBy(() -> boxRoute(dir, MAX_DEPTH + 1))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("com.example.BoxController")
                .hasMessageContaining("com.example.Box")
                .hasMessageContaining("grow")
                .hasMessageContaining("cycle")
                .hasMessageNotContaining("distinct")
                .hasMessageNotContaining("more than")
                .hasMessageNotContaining("256");
    }

    // === fixtures
    // ========================================================================================

    @NotNull
    private static String recordName(int variant, int index) {
        return "V" + variant + "x" + index;
    }

    /** The wide union {@code Wide} with {@link #VARIANTS} variants, each the head of a chain of {@link #CHAIN} records. */
    @NotNull
    private static Map<String, String> wideSources() {
        Map<String, String> sources = new LinkedHashMap<>();
        StringBuilder permits = new StringBuilder();
        for (int v = 0; v < VARIANTS; v++) {
            permits.append(v == 0 ? "" : ", ").append(recordName(v, 0));
        }
        sources.put(
                "com.example.Wide",
                "package com.example;\n"
                        + "import org.kekrop.web.Variants;\n"
                        + "@Variants(by = \"type\")\n"
                        + "public sealed interface Wide permits "
                        + permits
                        + " {\n}\n");
        for (int v = 0; v < VARIANTS; v++) {
            for (int j = 0; j < CHAIN; j++) {
                boolean head = j == 0;
                boolean tail = j == CHAIN - 1;
                sources.put(
                        "com.example." + recordName(v, j),
                        "package com.example;\n"
                                + "import org.jetbrains.annotations.NotNull;\n"
                                + "import org.kekrop.web.Variant;\n"
                                + (head ? "@Variant(\"v" + v + "\")\n" : "")
                                + "public record "
                                + recordName(v, j)
                                + "(@NotNull String label, int count"
                                + (tail ? "" : ", @NotNull " + recordName(v, j + 1) + " next")
                                + ")"
                                + (head ? " implements Wide" : "")
                                + " {\n}\n");
            }
        }
        sources.put(
                CONTROLLER,
                VariantsFixtures.controller(
                        "WideController", VariantsFixtures.postRoute("wide", "/wide", "Wide")));
        return sources;
    }

    /**
     * The JSON of variant {@code variant}: a full chain of {@link #CHAIN} records; when {@code badDepth} is not
     * {@code null} the {@code count} of the record at that depth is the string {@code "abc"}.
     */
    @NotNull
    private static String chainJson(int variant, @Nullable Integer badDepth) {
        StringBuilder json = new StringBuilder();
        for (int j = 0; j < CHAIN; j++) {
            json.append('{');
            if (j == 0) {
                json.append("\"type\":\"v").append(variant).append("\",");
            }
            json.append("\"label\":\"l\",\"count\":")
                    .append(badDepth != null && badDepth == j ? "\"abc\"" : "1");
            if (j < CHAIN - 1) {
                json.append(",\"next\":");
            }
        }
        json.repeat("}", CHAIN);
        return json.toString();
    }

    @NotNull
    private static Route wideRoute(@NotNull Path dir) throws Exception {
        return route(dir, wideSources(), CONTROLLER);
    }

    /** A route over {@code Box<Box<...<String>...>>} nested {@code levels} type-argument levels deep. */
    @NotNull
    private static Route boxRoute(@NotNull Path dir, int levels) throws Exception {
        String type = "Box<".repeat(levels) + "String" + ">".repeat(levels);
        Map<String, String> sources = new LinkedHashMap<>();
        sources.put(
                "com.example.Box",
                """
                package com.example;
                import org.jetbrains.annotations.NotNull;
                public record Box<T>(@NotNull T value) {
                }
                """);
        sources.put(
                "com.example.BoxController",
                VariantsFixtures.controller(
                        "BoxController", VariantsFixtures.postRoute("box", "/box", type)));
        return route(dir, sources, "com.example.BoxController");
    }

    @NotNull
    private static String boxJson(int levels, @NotNull String leaf) {
        return "{\"value\":".repeat(levels) + leaf + "}".repeat(levels);
    }

    @NotNull
    private static Route route(
            @NotNull Path dir, @NotNull Map<String, String> sources, @NotNull String controller)
            throws Exception {
        Map<String, KekropClass<?>> compiled = VariantsFixtures.compile(dir, sources);
        Harness harness = new Harness(dir);
        harness.addRealClassToUniverse(org.kekrop.web.core.json.KekropJsonParseException.class);
        harness.generate(
                VariantsFixtures.plainClassOf(compiled, controller),
                HttpVerb.POST,
                VariantsFixtures.neighborsOf(compiled, controller));
        harness.buildWriteAndVerifyGenerated();
        harness.loadAll();
        return new Route(harness, controller + "$PostKekropRegistrar");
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

    @SuppressWarnings("unchecked")
    @NotNull
    private static List<Map<String, Object>> errors(@NotNull Map<String, Object> body) {
        return (List<Map<String, Object>>) body.get("errors");
    }
}
