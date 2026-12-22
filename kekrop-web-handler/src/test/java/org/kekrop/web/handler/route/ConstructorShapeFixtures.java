package org.kekrop.web.handler.route;

import static org.assertj.core.api.Assertions.assertThat;
import static org.kekrop.web.handler.route.OutcomeFixtures.controller;

import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.web.core.json.KekropJson;
import org.kekrop.web.handler.route.DispatcherGeneratorTest.Harness;

/**
 * Task #1081: fixtures of the constructor shape tests. A {@code Dto} is compiled once and then both read by the
 * real {@link KekropJson} and checked by the generated {@code POST /probe} route.
 */
final class ConstructorShapeFixtures {

    static final String CONTROLLER = "com.example.ProbeController";
    static final String DTO = "com.example.Dto";
    static final String STRICT = "@org.kekrop.web.StrictBody";

    private ConstructorShapeFixtures() {}

    /** A plain class {@code Dto} with the given members and constructors; {@code peek()} returns {@code peek}. */
    @NotNull
    static String dto(
            @NotNull String annotations, @NotNull String declarations, @NotNull String peek) {
        return """
        package com.example;
        import com.fasterxml.jackson.annotation.*;
        import java.beans.ConstructorProperties;
        import org.jetbrains.annotations.NotNull;
        import org.jetbrains.annotations.Nullable;
        %s
        public class Dto {
            %s
            public String peek() {
                return %s;
            }
        }
        """
                .formatted(annotations, declarations, peek);
    }

    /** What the real mapper hands the compiled {@code Dto}, as its {@code peek()} shows it. */
    @NotNull
    static String read(@NotNull Path dir, @NotNull String json) throws Exception {
        try (URLClassLoader loader = new URLClassLoader(new URL[] {dir.toUri().toURL()})) {
            Class<?> type = loader.loadClass(DTO);
            Object value = KekropJson.readValue(json, type);
            var peek = type.getMethod("peek");
            peek.setAccessible(true);
            return String.valueOf(peek.invoke(value));
        }
    }

    /** The {@code POST /probe} route over {@code Dto} that returns {@code body.peek()}. */
    @NotNull
    static Route route(@NotNull Path dir, @NotNull String source) throws Exception {
        return route(dir, Map.of(DTO, source));
    }

    /** The same route over several sources, one of which is {@code Dto}. */
    @NotNull
    static Route route(@NotNull Path dir, @NotNull Map<String, String> types) throws Exception {
        Map<String, String> sources = new LinkedHashMap<>(types);
        sources.put(
                CONTROLLER,
                controller(
                        "ProbeController",
                        """
                            @Post("/probe")
                            public static @NotNull String probe(@Body @NotNull Dto body) {
                                return body.peek();
                            }
                        """));
        Map<String, KekropClass<?>> compiled = VariantsFixtures.compile(dir, sources);
        Harness harness = BodyTypeFixtures.harness(dir);
        harness.generate(
                VariantsFixtures.plainClassOf(compiled, CONTROLLER),
                HttpVerb.POST,
                VariantsFixtures.neighborsOf(compiled, CONTROLLER));
        harness.buildWriteAndVerifyGenerated();
        harness.loadAll();
        return new Route(harness);
    }

    record Route(@NotNull Harness harness) {

        @NotNull
        Harness.CapturedResponse post(@NotNull String json) throws Exception {
            return harness.invokeRegistrar(
                    CONTROLLER + "$PostKekropRegistrar",
                    harness.newRequest(
                            "POST",
                            "/probe",
                            Map.of(),
                            Map.of(),
                            Map.of("content-type", List.of("application/json")),
                            Map.of(),
                            json.getBytes(StandardCharsets.UTF_8)));
        }
    }

    @NotNull
    static String text(@NotNull Harness.CapturedResponse response) {
        return new String(response.body, StandardCharsets.UTF_8);
    }

    static void assertAccepted(@NotNull Harness.CapturedResponse response) {
        assertThat(response.status).as(text(response)).isEqualTo(200);
    }

    /** The answer is the one 422 INVALID_BODY with exactly these code and field entries. */
    @SuppressWarnings("unchecked")
    static void assertEntries(
            @NotNull Harness.CapturedResponse response,
            @NotNull org.assertj.core.groups.Tuple... expected)
            throws Exception {
        assertThat(response.status).as(text(response)).isEqualTo(422);
        List<Map<String, Object>> entries =
                new ArrayList<>(
                        (List<Map<String, Object>>)
                                DispatcherGeneratorTest.bodyOf(response).get("errors"));
        assertThat(entries)
                .extracting(e -> e.get("code"), e -> e.get("field"))
                .containsExactlyInAnyOrder(expected);
    }
}
