package org.kekrop.web.handler.route;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.kekrop.web.handler.route.ConstructorShapeFixtures.CONTROLLER;
import static org.kekrop.web.handler.route.ConstructorShapeFixtures.DTO;
import static org.kekrop.web.handler.route.ConstructorShapeFixtures.STRICT;
import static org.kekrop.web.handler.route.ConstructorShapeFixtures.assertAccepted;
import static org.kekrop.web.handler.route.ConstructorShapeFixtures.assertEntries;
import static org.kekrop.web.handler.route.ConstructorShapeFixtures.dto;
import static org.kekrop.web.handler.route.ConstructorShapeFixtures.read;
import static org.kekrop.web.handler.route.ConstructorShapeFixtures.route;
import static org.kekrop.web.handler.route.VariantsFixtures.asMap;

import java.nio.file.Path;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.StringJoiner;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.kekrop.web.core.json.KekropJson;
import org.kekrop.web.handler.route.ConstructorShapeFixtures.Route;
import org.kekrop.web.handler.route.VariantsFixtures.FragmentContext;

/**
 * Task #1081: the walk that makes an example ends, stays small and gives no value the mapper cannot read; and a
 * {@code @JsonIgnore} getter beside a named {@code @JsonSetter} is judged as the mapper judges it.
 */
class ExampleBoundsTest {

    private static final String EXAMPLE = "@org.kekrop.web.Example(\"a\") ";

    // Pins WEB-HANDLER-OPENAPI-12, WEB-HANDLER-SCHEMAS-2.
    @ParameterizedTest(name = "with @Example: {0}")
    @ValueSource(booleans = {true, false})
    @DisplayName("a generic growing through a Set gets no example and the build goes on")
    void growthThroughASetHasNoExample(boolean annotated, @TempDir Path dir) throws Exception {
        Object example =
                requestExample(
                        dir,
                        Map.of(
                                DTO,
                                "package com.example; public class Dto { "
                                        + (annotated ? EXAMPLE : "")
                                        + "public String name; public Node<String> node; }",
                                "com.example.Node",
                                "package com.example; public class Node<T> { public java.util.Set<"
                                        + "Node<java.util.List<T>>> kids; }"));

        assertThat(example).isNull();
    }

    // Pins WEB-HANDLER-OPENAPI-12.
    @Test
    @DisplayName("a generic that grows in two branches and by doubling gets no example, quickly")
    void branchingAndDoublingGrowthEnds(@TempDir Path dir) throws Exception {
        Map<String, String> sources =
                Map.of(
                        DTO,
                        "package com.example; public class Dto { "
                                + EXAMPLE
                                + "public String name; public Node<String> node; "
                                + "public Twice<String> twice; }",
                        "com.example.Node",
                        "package com.example; public class Node<T> { "
                                + "public java.util.Set<Node<java.util.List<T>>> a; "
                                + "public java.util.Set<Node<java.util.Set<T>>> b; }",
                        "com.example.Pair",
                        "package com.example; public class Pair<A, B> { public A a; public B b; }",
                        "com.example.Twice",
                        "package com.example; public class Twice<T> { "
                                + "public java.util.Set<Twice<Pair<T, T>>> more; }");

        Object example =
                org.junit.jupiter.api.Assertions.assertTimeoutPreemptively(
                        Duration.ofSeconds(30), () -> requestExample(dir, sources));

        assertThat(example).isNull();
    }

    // Pins WEB-HANDLER-OPENAPI-12, WEB-HANDLER-VARIANTS-8.
    @Test
    @DisplayName("a union of 20 recursive variants takes its leaf, declared last, at once")
    void unionTakesTheSmallestVariant(@TempDir Path dir) throws Exception {
        Map<String, String> sources = new LinkedHashMap<>();
        StringJoiner permits = new StringJoiner(", ");
        for (int i = 0; i < 20; i++) {
            permits.add("Op" + i);
            sources.put(
                    "com.example.Op" + i,
                    "package com.example; @org.kekrop.web.Variant(\"op"
                            + i
                            + "\") public record Op"
                            + i
                            + "(@org.jetbrains.annotations.NotNull Expr left, "
                            + "@org.jetbrains.annotations.NotNull Expr right) implements Expr {}");
        }
        permits.add("Leaf");
        sources.put(
                "com.example.Leaf",
                "package com.example; @org.kekrop.web.Variant(\"leaf\") "
                        + "public record Leaf(int v) implements Expr {}");
        sources.put(
                "com.example.Expr",
                "package com.example; @org.kekrop.web.Variants(by = \"type\") "
                        + "public sealed interface Expr permits "
                        + permits
                        + " {}");
        sources.put(
                DTO,
                "package com.example; public class Dto { "
                        + EXAMPLE
                        + "public String name; "
                        + "public @org.jetbrains.annotations.NotNull Expr where; }");
        FragmentContext ctx = context(dir, sources);

        long started = System.nanoTime();
        org.junit.jupiter.api.Assertions.assertTimeoutPreemptively(
                Duration.ofSeconds(20),
                () -> OpenApiFragmentGenerator.generate(ctx, HttpVerb.POST));
        Duration taken = Duration.ofNanos(System.nanoTime() - started);

        assertThat(taken)
                .as("time to generate a union of 20 recursive variants")
                .isLessThan(Duration.ofSeconds(5));
        assertThat(asMap(Objects.requireNonNull(exampleOf(ctx))))
                .containsEntry("where", Map.of("type", "leaf", "v", 0));
    }

    // Pins WEB-HANDLER-OPENAPI-12.
    @Test
    @DisplayName("a chain of DTOs that doubles at each level has no example, quickly")
    void doublingChainIsBounded(@TempDir Path dir) throws Exception {
        Map<String, String> sources = new LinkedHashMap<>();
        for (int i = 0; i < 25; i++) {
            sources.put(
                    "com.example.C" + i,
                    "package com.example; public class C"
                            + i
                            + " { public C"
                            + (i + 1)
                            + " left; public C"
                            + (i + 1)
                            + " right; }");
        }
        sources.put("com.example.C25", "package com.example; public class C25 { public int v; }");
        sources.put(
                DTO,
                "package com.example; public class Dto { "
                        + EXAMPLE
                        + "public String name; public C0 chain; }");

        Object example =
                org.junit.jupiter.api.Assertions.assertTimeoutPreemptively(
                        Duration.ofSeconds(30), () -> requestExample(dir, sources));

        assertThat(example).isNull();
    }

    // Pins WEB-HANDLER-OPENAPI-12.
    @Test
    @DisplayName("optional DTOs that all refer to each other give a bounded example, quickly")
    void optionalCliqueIsBounded(@TempDir Path dir) throws Exception {
        Map<String, String> sources = new LinkedHashMap<>();
        for (int i = 0; i < 12; i++) {
            StringBuilder members = new StringBuilder(EXAMPLE + "public String name; ");
            for (int j = 0; j < 12; j++) {
                members.append("public @org.jetbrains.annotations.Nullable D")
                        .append(j)
                        .append(" d")
                        .append(j)
                        .append("; ");
            }
            sources.put(
                    "com.example.D" + i,
                    "package com.example; public class D" + i + " { " + members + "}");
        }
        sources.put(
                DTO,
                "package com.example; public class Dto { public "
                        + "@org.jetbrains.annotations.NotNull D0 first; }");

        Object example =
                org.junit.jupiter.api.Assertions.assertTimeoutPreemptively(
                        Duration.ofSeconds(30), () -> requestExample(dir, sources));

        assertThat(example).isNotNull();
        assertThat(KekropJson.writeValueAsString(example).length()).isLessThan(20_000);
    }

    // Pins WEB-HANDLER-OPENAPI-12.
    @Test
    @DisplayName("optional branches that show nothing do not multiply the work")
    void emptyOptionalBranchesAreBounded(@TempDir Path dir) throws Exception {
        Map<String, String> sources = new LinkedHashMap<>();
        for (int i = 0; i < 14; i++) {
            StringBuilder members =
                    new StringBuilder(i == 0 ? EXAMPLE + "public String name; " : "");
            for (int j = 0; j < 14; j++) {
                members.append("public @org.jetbrains.annotations.Nullable D")
                        .append(j)
                        .append(" d")
                        .append(j)
                        .append("; ");
            }
            sources.put(
                    "com.example.D" + i,
                    "package com.example; public class D" + i + " { " + members + "}");
        }
        sources.put(
                DTO,
                "package com.example; public class Dto { public "
                        + "@org.jetbrains.annotations.NotNull D0 first; }");

        Object example =
                org.junit.jupiter.api.Assertions.assertTimeoutPreemptively(
                        Duration.ofSeconds(30), () -> requestExample(dir, sources));

        assertThat(KekropJson.writeValueAsString(Objects.requireNonNull(example)))
                .contains("\"name\":\"a\"")
                .hasSizeLessThan(20_000);
    }

    // Pins WEB-HANDLER-OPENAPI-12, WEB-HANDLER-OPENAPI-3.
    @ParameterizedTest
    @ValueSource(
            strings = {
                "java.nio.file.Path",
                "java.util.concurrent.atomic.AtomicInteger",
                "java.lang.Number",
                "java.util.TimeZone",
                "java.util.OptionalInt",
                "java.time.Duration"
            })
    @DisplayName("a required JDK type without a made value leaves the example out")
    void unknownJdkTypeHasNoExample(@NotNull String type, @TempDir Path dir) throws Exception {
        Object example =
                requestExample(
                        dir,
                        Map.of(
                                DTO,
                                "package com.example; public class Dto { "
                                        + EXAMPLE
                                        + "public String name; public "
                                        + type
                                        + " other; }"));

        assertThat(example).isNull();
    }

    // Pins WEB-HANDLER-OPENAPI-3.
    @Test
    @DisplayName("URL and Object get values the real mapper reads")
    void urlAndObjectAreReadByTheMapper(@TempDir Path dir) throws Exception {
        String source =
                dto(
                        "",
                        EXAMPLE + "public String name; public java.net.URL url; public Object any;",
                        "name + url + any");

        Object example = requestExample(dir, Map.of(DTO, source));

        String json = KekropJson.writeValueAsString(Objects.requireNonNull(example));
        assertThat(read(dir, json)).as(json).isEqualTo("ahttps://example.com{}");
    }

    private static final String RENAMING_SETTER =
            "@com.fasterxml.jackson.annotation.JsonSetter(\"y\") public void setFoo(String v) ";

    // Pins WEB-HANDLER-STRICTBODY-4.
    @Test
    @DisplayName("a named @JsonSetter without a field beside an ignored getter fails a strict body")
    void renamedPropertyWithoutAFieldIsRefused(@TempDir Path dir) throws Exception {
        String source =
                dto(
                        STRICT,
                        "private String seen; @JsonIgnore public String getFoo() { return seen; } "
                                + RENAMING_SETTER
                                + "{ seen = v; }",
                        "seen");

        assertThatThrownBy(() -> route(dir, source))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("setFoo");
        assertThat(read(dir, "{\"y\":\"q\"}")).isEqualTo("q");
    }

    // Pins WEB-HANDLER-STRICTBODY-2, WEB-HANDLER-BODYVALIDATION-8.
    @Test
    @DisplayName("a named @JsonSetter keeps a member whose getter is @JsonIgnore")
    void renamingSetterKeepsTheMember(@TempDir Path dir) throws Exception {
        Route route =
                route(
                        dir,
                        dto(
                                STRICT,
                                "private String foo; "
                                        + "@JsonIgnore public String getFoo() { return foo; } "
                                        + RENAMING_SETTER
                                        + "{ foo = v; }",
                                "foo"));
        assertThat(read(dir, "{\"y\":\"q\"}")).isEqualTo("q");
        assertThat(read(dir, "{\"foo\":\"q\"}")).isEqualTo("null");

        assertAccepted(route.post("{\"y\":\"q\"}"));
        assertEntries(
                route.post("{\"foo\":\"q\"}"),
                tuple("REQUIRED", "foo"),
                tuple("UNKNOWN_MEMBER", "foo"));
    }

    @NotNull
    private static FragmentContext context(@NotNull Path dir, @NotNull Map<String, String> types)
            throws Exception {
        Map<String, String> sources = new LinkedHashMap<>(types);
        sources.put(
                CONTROLLER,
                VariantsFixtures.controller(
                        "ProbeController", VariantsFixtures.postRoute("probe", "/probe", "Dto")));
        return BodyTypeFixtures.context(VariantsFixtures.compile(dir, sources), CONTROLLER);
    }

    @Nullable
    private static Object requestExample(@NotNull Path dir, @NotNull Map<String, String> types)
            throws Exception {
        FragmentContext ctx = context(dir, types);
        OpenApiFragmentGenerator.generate(ctx, HttpVerb.POST);
        return exampleOf(ctx);
    }

    @Nullable
    private static Object exampleOf(@NotNull FragmentContext ctx) throws Exception {
        Map<String, Object> operation =
                asMap(asMap(asMap(ctx.fragment().get("paths")).get("/probe")).get("post"));
        Map<String, Object> content = asMap(asMap(operation.get("requestBody")).get("content"));
        return asMap(content.values().iterator().next()).get("example");
    }
}
