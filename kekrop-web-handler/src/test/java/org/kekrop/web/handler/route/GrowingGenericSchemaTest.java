package org.kekrop.web.handler.route;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.kekrop.web.handler.route.VariantsFixtures.asMap;

import java.io.InputStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.bytecode.BytecodeMapper;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.web.handler.route.VariantsFixtures.FragmentContext;

/**
 * Task #1081: a generic DTO that refers to itself with ever larger type arguments has no finite set of schemas, so
 * the OpenAPI and AsyncAPI fragments fail the build on the paths the body check does not walk.
 */
class GrowingGenericSchemaTest {

    private static final String NODE = "com.example.Node";
    private static final String CONTROLLER = "com.example.ProbeController";
    private static final String SOCKET = "com.example.ProbeSocket";

    private static final String GROWING = "Node<java.util.List<T>>";
    private static final String ORDINARY = "Node<T>";

    /** {@code Node<T>} whose {@code next} has the given type; {@code unchecked} keeps the body check off it. */
    @NotNull
    private static String node(@NotNull String next, boolean unchecked) {
        return "package com.example; public class Node<T> { public T value; public "
                + next
                + " next; "
                + (unchecked
                        ? "@com.fasterxml.jackson.annotation.JsonCreator public Node() {} "
                        : "")
                + "}";
    }

    // Pins WEB-HANDLER-SCHEMAS-2.
    @Test
    @DisplayName("a response of a growing generic type fails the build naming the route and type")
    void growingResponseIsRefused(@TempDir Path dir) throws Exception {
        FragmentContext ctx = response(dir, GROWING);

        assertThatThrownBy(() -> OpenApiFragmentGenerator.generate(ctx, HttpVerb.POST))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("ProbeController")
                .hasMessageContaining("probe")
                .hasMessageContaining(NODE);
    }

    // Pins WEB-HANDLER-SCHEMAS-2.
    @Test
    @DisplayName(
            "an unchecked body of a growing generic type fails the build naming route and type")
    void growingUncheckedBodyIsRefused(@TempDir Path dir) throws Exception {
        FragmentContext ctx = uncheckedBody(dir, GROWING);

        assertThatThrownBy(() -> OpenApiFragmentGenerator.generate(ctx, HttpVerb.POST))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("ProbeController")
                .hasMessageContaining("probe")
                .hasMessageContaining(NODE);
    }

    // Pins WEB-HANDLER-SCHEMAS-2.
    @Test
    @DisplayName(
            "an outgoing message of a growing generic type fails naming class, method and type")
    void growingOutgoingMessageIsRefused(@TempDir Path dir) throws Exception {
        FragmentContext ctx = outgoing(dir, GROWING);

        assertThatThrownBy(() -> SocketAsyncApiGenerator.generate(ctx))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("ProbeSocket")
                .hasMessageContaining("welcome")
                .hasMessageContaining(NODE);
    }

    // Pins WEB-HANDLER-SCHEMAS-2.
    @Test
    @DisplayName(
            "a refusal record holding a growing generic type fails the build naming route and type")
    void growingRefusalRecordIsRefused(@TempDir Path dir) throws Exception {
        Map<String, String> sources = new LinkedHashMap<>();
        sources.put(NODE, node(GROWING, false));
        sources.put("com.example.Item", OutcomeFixtures.ITEM_SOURCE);
        sources.put(
                "com.example.Missing",
                OutcomeFixtures.refusalRecord(
                        "Missing",
                        "KekropRefusal",
                        "@StatusCode(404) @ErrorCode(\"ITEM_MISSING\")",
                        "@NotNull Node<String> nearest",
                        "\"missing\""));
        sources.put(
                CONTROLLER,
                OutcomeFixtures.controller(
                        "ProbeController",
                        OutcomeFixtures.refusingRoute(
                                "probe",
                                "/probe",
                                "Outcome<Item, Missing>",
                                "new Missing(new Node<>())")));
        Map<String, KekropClass<?>> compiled = VariantsFixtures.compile(dir, sources);
        List<KekropClass<?>> neighbors =
                new ArrayList<>(List.of(VariantsFixtures.neighborsOf(compiled, CONTROLLER)));
        neighbors.add(realClass(org.kekrop.web.KekropRefusal.class));
        neighbors.add(realClass(org.kekrop.web.Outcome.class));
        FragmentContext ctx =
                new FragmentContext(
                        VariantsFixtures.plainClassOf(compiled, CONTROLLER),
                        neighbors.toArray(new KekropClass<?>[0]));

        assertThatThrownBy(() -> OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("ProbeController#probe")
                .hasMessageContaining(NODE)
                .hasMessageContaining("WEB-HANDLER-SCHEMAS-2");
    }

    // Guard: WEB-HANDLER-SCHEMAS-2.
    @Test
    @DisplayName("guard: a response of an ordinary recursive generic type builds")
    void ordinaryResponseBuilds(@TempDir Path dir) throws Exception {
        FragmentContext ctx = response(dir, ORDINARY);

        OpenApiFragmentGenerator.generate(ctx, HttpVerb.POST);

        assertThat(schemas(ctx)).hasSize(1);
    }

    // Guard: WEB-HANDLER-SCHEMAS-2.
    @Test
    @DisplayName("guard: an unchecked body of an ordinary recursive generic type builds")
    void ordinaryUncheckedBodyBuilds(@TempDir Path dir) throws Exception {
        FragmentContext ctx = uncheckedBody(dir, ORDINARY);

        OpenApiFragmentGenerator.generate(ctx, HttpVerb.POST);

        assertThat(schemas(ctx)).hasSize(1);
    }

    // Guard: WEB-HANDLER-SCHEMAS-2.
    @Test
    @DisplayName("guard: an outgoing message of an ordinary recursive generic type builds")
    void ordinaryOutgoingMessageBuilds(@TempDir Path dir) throws Exception {
        FragmentContext ctx = outgoing(dir, ORDINARY);

        SocketAsyncApiGenerator.generate(ctx);

        assertThat(schemas(ctx)).hasSize(1);
    }

    // === fixtures
    // ===================================================================================

    @NotNull
    private static FragmentContext response(@NotNull Path dir, @NotNull String next)
            throws Exception {
        return controller(
                dir,
                node(next, false),
                """
                    @Post("/probe")
                    public static @NotNull Node<String> probe() {
                        return new Node<>();
                    }
                """);
    }

    @NotNull
    private static FragmentContext uncheckedBody(@NotNull Path dir, @NotNull String next)
            throws Exception {
        return controller(
                dir,
                node(next, true),
                """
                    @Post("/probe")
                    public static @NotNull String probe(@Body @NotNull Node<String> body) {
                        return "ok";
                    }
                """);
    }

    @NotNull
    private static FragmentContext controller(
            @NotNull Path dir, @NotNull String node, @NotNull String method) throws Exception {
        Map<String, String> sources = new LinkedHashMap<>();
        sources.put(NODE, node);
        sources.put(CONTROLLER, VariantsFixtures.controller("ProbeController", method));
        return BodyTypeFixtures.context(VariantsFixtures.compile(dir, sources), CONTROLLER);
    }

    @NotNull
    private static FragmentContext outgoing(@NotNull Path dir, @NotNull String next)
            throws Exception {
        Map<String, String> sources = new LinkedHashMap<>();
        sources.put(NODE, node(next, false));
        sources.put(
                SOCKET,
                """
                package com.example;
                import org.jetbrains.annotations.NotNull;
                @org.kekrop.web.Socket("/probe")
                public class ProbeSocket {
                    @org.kekrop.web.OnOpen
                    @org.kekrop.web.ToSender
                    public static @NotNull Node<String> welcome() {
                        return new Node<>();
                    }
                }
                """);
        return BodyTypeFixtures.context(VariantsFixtures.compile(dir, sources), SOCKET);
    }

    @NotNull
    private static KekropClass<?> realClass(@NotNull Class<?> type) throws Exception {
        try (InputStream in =
                type.getClassLoader()
                        .getResourceAsStream(type.getName().replace('.', '/') + ".class")) {
            assertThat(in).as("compiled .class of %s", type.getName()).isNotNull();
            return new BytecodeMapper().read(in.readAllBytes());
        }
    }

    @NotNull
    private static Map<String, Object> schemas(@NotNull FragmentContext ctx) throws Exception {
        return asMap(asMap(ctx.fragment().get("components")).get("schemas"));
    }
}
