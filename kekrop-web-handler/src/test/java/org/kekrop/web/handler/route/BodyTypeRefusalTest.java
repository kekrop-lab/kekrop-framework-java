package org.kekrop.web.handler.route;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.kekrop.web.handler.route.BodyTypeFixtures.bodyRoute;
import static org.kekrop.web.handler.route.BodyTypeFixtures.record;
import static org.kekrop.web.handler.route.BodyTypeFixtures.returningRoute;
import static org.kekrop.web.handler.route.BodyTypeFixtures.sources;
import static org.kekrop.web.handler.route.OutcomeFixtures.controller;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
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
import org.kekrop.web.core.json.KekropJson;
import org.kekrop.web.core.json.KekropJsonParseException;
import org.kekrop.web.core.json.KekropJsonWriteException;

/**
 * Task #1070: the build refuses a body that reaches a {@code java.time} type the real mapper can never read
 * (request) or write (response). Every case runs the build stages over real compiled sources.
 */
class BodyTypeRefusalTest {

    private static final String PROBE = "com.example.ProbeController";
    private static final String SOCKET = "com.example.ProbeSocket";

    static Stream<Class<?>> refused() {
        return BodyTypeFixtures.REFUSED.stream();
    }

    // Pins WEB-CORE-JSON-6, WEB-CORE-JSON-1, WEB-HANDLER-BODYTYPES-1, WEB-HANDLER-BODYTYPES-6.
    @ParameterizedTest
    @MethodSource("refused")
    @DisplayName(
            "guard: the real KekropJson reads a listed type from no JSON string, number, boolean, array or "
                    + "object, and never writes it")
    void realMapperNeitherReadsNorWritesAListedType(@NotNull Class<?> type) {
        List<String> inputs =
                List.of(
                        "\"2020-01-02T03:04:05+01:00[Europe/Paris]\"",
                        "\"2020-01-02T03:04:05\"",
                        "\"03:04:05\"",
                        "\"2020\"",
                        "\"--01-02\"",
                        "\"PT1H\"",
                        "\"P1D\"",
                        "\"+01:00\"",
                        "\"UTC\"",
                        "5",
                        "1.5",
                        "true",
                        "[2020,1,2,3,4]",
                        "{}",
                        "{\"year\":2020}");

        for (String input : inputs) {
            assertThatThrownBy(() ->
                            KekropJson.readValue(input.getBytes(StandardCharsets.UTF_8), type))
                    .as("%s from %s", type.getName(), input)
                    .isInstanceOf(KekropJsonParseException.class);
        }
        assertThatThrownBy(() -> KekropJson.writeValueAsBytes(sample(type)))
                .as("write %s", type.getName())
                .isInstanceOf(KekropJsonWriteException.class);
    }

    @NotNull
    private static Object sample(@NotNull Class<?> type) throws Exception {
        if (type == java.time.ZoneId.class) {
            return java.time.ZoneId.of("Europe/Paris");
        }
        if (type == java.time.ZoneOffset.class) {
            return java.time.ZoneOffset.UTC;
        }
        if (type == java.time.Duration.class) {
            return java.time.Duration.ofSeconds(1);
        }
        if (type == java.time.Period.class) {
            return java.time.Period.ofDays(1);
        }
        return type.getMethod("now").invoke(null);
    }

    // Pins WEB-HANDLER-BODYTYPES-1, WEB-HANDLER-BODYTYPES-2.
    @ParameterizedTest
    @MethodSource("refused")
    @DisplayName("ERROR: every listed type as a request body member fails the build")
    void listedTypeInARequestBodyFailsTheBuild(@NotNull Class<?> type, @TempDir Path dir) {
        Map<String, String> sources =
                sources("com.example.Dto", record("Dto", "@NotNull " + type.getName() + " stamp"));

        assertRequestRefused(dir, withRoute(sources, bodyRoute("Dto")), "stamp", type.getName());
    }

    // Pins WEB-HANDLER-BODYTYPES-6, WEB-HANDLER-BODYTYPES-2.
    @ParameterizedTest
    @MethodSource("refused")
    @DisplayName("ERROR: every listed type as a member of a returned record fails the build")
    void listedTypeInAResponseBodyFailsTheBuild(@NotNull Class<?> type, @TempDir Path dir) {
        Map<String, String> sources =
                sources("com.example.Dto", record("Dto", "@NotNull " + type.getName() + " stamp"));

        assertResponseRefused(
                dir, withRoute(sources, returningRoute("Dto")), "stamp", type.getName());
    }

    // Pins WEB-HANDLER-BODYTYPES-1, WEB-HANDLER-BODYTYPES-6.
    @Test
    @DisplayName(
            "LocalDate, Instant, DayOfWeek, Month and UUID, alone and in containers, build in a request and in a "
                    + "response")
    void allowedTypesBuild(@TempDir Path dir) {
        Map<String, String> sources =
                sources(
                        "com.example.Dto",
                        record(
                                "Dto",
                                "@NotNull LocalDate day, @NotNull Instant at, @NotNull DayOfWeek weekday, "
                                        + "@NotNull Month month, @NotNull UUID id, "
                                        + "@NotNull List<Instant> history, @NotNull Map<String, LocalDate> byName"));
        sources.put(
                PROBE,
                controller(
                        "ProbeController",
                        """
                            @Post("/probe")
                            public static @NotNull Dto probe(@Body @NotNull Dto body) {
                                return body;
                            }
                        """));

        assertThatCode(() -> BodyTypeFixtures.buildRoutes(dir, sources, PROBE, HttpVerb.POST))
                .doesNotThrowAnyException();
    }

    static Stream<Arguments> requestPlaces() {
        String item = record("Item", "@NotNull LocalDateTime createdAt");
        return Stream.of(
                Arguments.of(
                        "nested records and a List",
                        sources(
                                "com.example.Root", record("Root", "@NotNull Order order"),
                                "com.example.Order", record("Order", "@NotNull List<Item> items"),
                                "com.example.Item", item),
                        "Root",
                        "order.items.createdAt"),
                Arguments.of(
                        "a List body",
                        sources("com.example.Item", item),
                        "java.util.List<Item>",
                        "createdAt"),
                Arguments.of(
                        "an array member",
                        sources(
                                "com.example.Root",
                                record("Root", "@NotNull LocalDateTime[] createdStamps")),
                        "Root",
                        "createdStamps"),
                Arguments.of(
                        "a Set member",
                        sources(
                                "com.example.Root",
                                record("Root", "@NotNull Set<LocalDateTime> createdStamps")),
                        "Root",
                        "createdStamps"),
                Arguments.of(
                        "a Map value",
                        sources(
                                "com.example.Root",
                                record("Root", "@NotNull Map<String, Item> byName"),
                                "com.example.Item",
                                item),
                        "Root",
                        "byName.createdAt"),
                Arguments.of(
                        "a union variant",
                        sources(
                                "com.example.Root", record("Root", "@NotNull Op operation"),
                                "com.example.Op",
                                        """
                                        package com.example;
                                        @org.kekrop.web.Variants(by = "type")
                                        public sealed interface Op permits Edit {
                                        }
                                        """,
                                "com.example.Edit",
                                        """
                                        package com.example;
                                        @org.kekrop.web.Variant("edit")
                                        public record Edit(java.time.LocalDateTime createdAt) implements Op {
                                        }
                                        """),
                        "Root",
                        "operation.createdAt"),
                Arguments.of(
                        "a PatchField",
                        sources(
                                "com.example.Root",
                                record("Root", "PatchField<Item> changes"),
                                "com.example.Item",
                                item),
                        "Root",
                        "changes.createdAt"),
                Arguments.of(
                        "behind a generic argument",
                        sources(
                                "com.example.Root",
                                record("Root", "@NotNull Box<LocalDateTime> box"),
                                "com.example.Box",
                                "package com.example; public record Box<T>(T content) {}"),
                        "Root",
                        "box.content"),
                Arguments.of(
                        "a @Nullable member",
                        sources(
                                "com.example.Root",
                                record("Root", "@Nullable LocalDateTime createdAt")),
                        "Root",
                        "createdAt"),
                Arguments.of(
                        "a public field of a plain class",
                        sources(
                                "com.example.Root",
                                "package com.example; public class Root { "
                                        + "public java.time.LocalDateTime createdAt; }"),
                        "Root",
                        "createdAt"),
                Arguments.of(
                        "a member with @JsonFormat",
                        sources(
                                "com.example.Root",
                                record(
                                        "Root",
                                        "@JsonFormat(pattern = \"yyyy\") LocalDateTime createdAt")),
                        "Root",
                        "createdAt"),
                Arguments.of(
                        "a self-referencing type",
                        sources(
                                "com.example.Node",
                                record(
                                        "Node",
                                        "@Nullable Node parent, @NotNull List<Node> children, "
                                                + "@Nullable LocalDateTime createdAt")),
                        "Node",
                        "createdAt"));
    }

    // Pins WEB-HANDLER-BODYTYPES-3, WEB-HANDLER-BODYTYPES-2, WEB-HANDLER-BODYTYPES-5.
    @ParameterizedTest(name = "{0}")
    @MethodSource("requestPlaces")
    @DisplayName("ERROR: a refused type anywhere in a route body fails the build with its path")
    void refusedTypeAtAnyDepthFailsTheBuild(
            @NotNull String place,
            @NotNull Map<String, String> sources,
            @NotNull String bodyType,
            @NotNull String path,
            @TempDir Path dir) {
        assertRequestRefused(
                dir, withRoute(sources, bodyRoute(bodyType)), path, "java.time.LocalDateTime");
    }

    // Pins WEB-HANDLER-BODYTYPES-3, WEB-HANDLER-BODYTYPES-2, WEB-HANDLER-BODYTYPES-5.
    @Test
    @DisplayName("ERROR: a refused type as the body type itself fails the build")
    void refusedBodyTypeItselfFailsTheBuild(@TempDir Path dir) {
        Map<String, String> sources = sources();

        assertRequestRefused(
                dir,
                withRoute(sources, bodyRoute("java.time.Duration")),
                null,
                "java.time.Duration");
    }

    // Pins WEB-HANDLER-BODYTYPES-3.
    @Test
    @DisplayName(
            "a self-referencing body type with nothing refused builds, and the build terminates")
    void selfReferencingTypeTerminates(@TempDir Path dir) {
        Map<String, String> sources =
                sources(
                        "com.example.Node",
                        record("Node", "@Nullable Node parent, @NotNull List<Node> children"));
        withRoute(sources, bodyRoute("Node"));

        assertThatCode(() -> BodyTypeFixtures.buildRoutes(dir, sources, PROBE, HttpVerb.POST))
                .doesNotThrowAnyException();
    }

    static Stream<Arguments> requestExemptions() {
        String deserializer =
                """
                package com.example;
                public class Spans extends com.fasterxml.jackson.databind.JsonDeserializer<java.time.Duration> {
                    @Override
                    public java.time.Duration deserialize(com.fasterxml.jackson.core.JsonParser parser,
                            com.fasterxml.jackson.databind.DeserializationContext context) {
                        return java.time.Duration.ZERO;
                    }
                }
                """;
        return Stream.of(
                Arguments.of(
                        "a @JsonIgnore member",
                        sources("com.example.Root", record("Root", "@JsonIgnore Duration span"))),
                Arguments.of(
                        "a record component with @JsonDeserialize",
                        sources(
                                "com.example.Root",
                                record(
                                        "Root",
                                        "@JsonDeserialize(using = Spans.class) Duration span"),
                                "com.example.Spans",
                                deserializer)),
                Arguments.of(
                        "a setter with @JsonDeserialize",
                        sources(
                                "com.example.Root",
                                """
                                package com.example;
                                public class Root {
                                    private java.time.Duration span;
                                    public java.time.Duration getSpan() { return span; }
                                    @com.fasterxml.jackson.databind.annotation.JsonDeserialize(using = Spans.class)
                                    public void setSpan(java.time.Duration span) { this.span = span; }
                                }
                                """,
                                "com.example.Spans",
                                deserializer)),
                Arguments.of(
                        "a DTO the body check cannot model",
                        sources(
                                "com.example.Root",
                                """
                                package com.example;
                                public class Root {
                                    public final java.time.Duration span;
                                    @com.fasterxml.jackson.annotation.JsonCreator
                                    public Root(@com.fasterxml.jackson.annotation.JsonProperty("span")
                                            java.time.Duration span) {
                                        this.span = span;
                                    }
                                }
                                """)));
    }

    // Pins WEB-HANDLER-BODYTYPES-4.
    @ParameterizedTest(name = "{0}")
    @MethodSource("requestExemptions")
    @DisplayName("guard: a member or DTO the request walk does not judge builds")
    void requestExemptionsBuild(
            @NotNull String place, @NotNull Map<String, String> sources, @TempDir Path dir) {
        withRoute(sources, bodyRoute("Root"));

        assertThatCode(() -> BodyTypeFixtures.buildRoutes(dir, sources, PROBE, HttpVerb.POST))
                .doesNotThrowAnyException();
    }

    // Pins WEB-HANDLER-BODYTYPES-5, WEB-HANDLER-BODYTYPES-2.
    @Test
    @DisplayName(
            "ERROR: a refused type in an interceptor's before body fails the build, naming the interceptor")
    void interceptorBodyFailsTheBuild(@TempDir Path dir) {
        Map<String, String> sources =
                sources(
                        "com.example.Inner", record("Inner", "@NotNull Duration span"),
                        "com.example.Tracked",
                                """
                                package com.example;
                                import java.lang.annotation.Retention;
                                import java.lang.annotation.RetentionPolicy;
                                @Retention(RetentionPolicy.RUNTIME)
                                @org.kekrop.web.Intercepts(SpanInterceptor.class)
                                public @interface Tracked {
                                }
                                """,
                        "com.example.SpanInterceptor",
                                """
                                package com.example;
                                import org.jetbrains.annotations.NotNull;
                                import org.kekrop.web.Body;
                                public class SpanInterceptor implements org.kekrop.web.Interceptor<String> {
                                    public @NotNull String before(@Body @NotNull Inner inner) {
                                        return "seen";
                                    }
                                }
                                """);
        sources.put(
                PROBE,
                """
                package com.example;
                import org.jetbrains.annotations.NotNull;
                @Tracked
                public class ProbeController {
                    @org.kekrop.web.Post("/probe")
                    public static @NotNull String probe() {
                        return "ok";
                    }
                }
                """);

        assertThatThrownBy(() -> BodyTypeFixtures.buildRoutes(dir, sources, PROBE, HttpVerb.POST))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("com.example.SpanInterceptor")
                .hasMessageContaining("span")
                .hasMessageContaining("java.time.Duration")
                .hasMessageContaining("read");
    }

    // Pins WEB-HANDLER-BODYTYPES-5, WEB-HANDLER-BODYTYPES-2.
    @Test
    @DisplayName(
            "ERROR: a refused type in an @OnMessage DTO fails the build, naming the socket class and method")
    void socketMessageFailsTheBuild(@TempDir Path dir) {
        Map<String, String> sources =
                sources(
                        "com.example.Move",
                        record("Move", "@NotNull List<ZonedDateTime> plannedAt"),
                        SOCKET,
                        """
                        package com.example;
                        import org.jetbrains.annotations.NotNull;
                        @org.kekrop.web.Socket("/probe")
                        public class ProbeSocket {
                            @org.kekrop.web.OnMessage("move")
                            public static void onMove(@NotNull Move move) {
                            }
                        }
                        """);

        assertThatThrownBy(() -> BodyTypeFixtures.buildSocket(dir, sources, SOCKET))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining(SOCKET)
                .hasMessageContaining("onMove")
                .hasMessageContaining("plannedAt")
                .hasMessageContaining("java.time.ZonedDateTime")
                .hasMessageContaining("read");
    }

    static Stream<Arguments> responsePlaces() {
        String item = record("Item", "@NotNull Duration span");
        return Stream.of(
                Arguments.of("the return type itself", sources(), "java.time.Duration", null),
                Arguments.of(
                        "a returned List",
                        sources("com.example.Item", item),
                        "java.util.List<Item>",
                        "span"),
                Arguments.of(
                        "a returned Map value",
                        sources("com.example.Item", item),
                        "java.util.Map<String, Item>",
                        "span"),
                Arguments.of(
                        "a Response payload",
                        sources("com.example.Item", item),
                        "Response<Item>",
                        "span"),
                Arguments.of(
                        "a nested member",
                        sources(
                                "com.example.Root",
                                record("Root", "@NotNull List<Item> items"),
                                "com.example.Item",
                                item),
                        "Root",
                        "items.span"));
    }

    // Pins WEB-HANDLER-BODYTYPES-6, WEB-HANDLER-BODYTYPES-3, WEB-HANDLER-BODYTYPES-2.
    @ParameterizedTest(name = "{0}")
    @MethodSource("responsePlaces")
    @DisplayName("ERROR: a refused type anywhere in a declared response body fails the build")
    void refusedTypeInAResponseFailsTheBuild(
            @NotNull String place,
            @NotNull Map<String, String> sources,
            @NotNull String returnType,
            String path,
            @TempDir Path dir) {
        assertResponseRefused(
                dir, withRoute(sources, returningRoute(returnType)), path, "java.time.Duration");
    }

    // Pins WEB-HANDLER-BODYTYPES-6, WEB-HANDLER-BODYTYPES-2.
    @Test
    @DisplayName("ERROR: a refused type in the success type of an Outcome fails the build")
    void outcomeSuccessTypeFailsTheBuild(@TempDir Path dir) {
        Map<String, String> sources = OutcomeFixtures.twoConflictSources();
        sources.put("com.example.Item", record("Item", "@NotNull Duration span"));
        sources.put(PROBE, controller("ProbeController", returningRoute("Outcome<Item, Refusal>")));

        assertResponseRefused(dir, sources, "span", "java.time.Duration");
    }

    // Pins WEB-HANDLER-BODYTYPES-6, WEB-HANDLER-BODYTYPES-2.
    @Test
    @DisplayName(
            "ERROR: a refused type in a refusal record of an Outcome fails the build, the path starting at its "
                    + "components")
    void refusalRecordFailsTheBuild(@TempDir Path dir) {
        Map<String, String> sources = OutcomeFixtures.twoConflictSources();
        sources.put(
                "com.example.PriceChanged",
                OutcomeFixtures.refusalRecord(
                        "PriceChanged",
                        "Refusal",
                        "@StatusCode(409) @ErrorCode(\"PRICE_CHANGED\")",
                        "java.time.Duration validFor",
                        "\"changed\""));
        sources.put(PROBE, controller("ProbeController", returningRoute("Outcome<Item, Refusal>")));

        assertResponseRefused(dir, sources, "validFor", "java.time.Duration");
    }

    static Stream<Arguments> responseExemptions() {
        String serializer =
                """
                package com.example;
                public class Spans extends com.fasterxml.jackson.databind.JsonSerializer<java.time.Duration> {
                    @Override
                    public void serialize(java.time.Duration value, com.fasterxml.jackson.core.JsonGenerator out,
                            com.fasterxml.jackson.databind.SerializerProvider serializers)
                            throws java.io.IOException {
                        out.writeString(value.toString());
                    }
                }
                """;
        return Stream.of(
                Arguments.of(
                        "a @JsonIgnore member",
                        sources("com.example.Root", record("Root", "@JsonIgnore Duration span"))),
                Arguments.of(
                        "a member with @JsonSerialize",
                        sources(
                                "com.example.Root",
                                record("Root", "@JsonSerialize(using = Spans.class) Duration span"),
                                "com.example.Spans",
                                serializer)),
                Arguments.of(
                        "a class with @JsonValue",
                        sources(
                                "com.example.Root",
                                """
                                package com.example;
                                public class Root {
                                    public java.time.Duration span = java.time.Duration.ZERO;
                                    @com.fasterxml.jackson.annotation.JsonValue
                                    public String text() { return span.toString(); }
                                }
                                """)),
                Arguments.of(
                        "a class with a class-level @JsonSerialize",
                        sources(
                                "com.example.Root",
                                        """
                                        package com.example;
                                        @com.fasterxml.jackson.databind.annotation.JsonSerialize(using = Roots.class)
                                        public class Root {
                                            public java.time.Duration span = java.time.Duration.ZERO;
                                        }
                                        """,
                                "com.example.Roots",
                                        """
                                        package com.example;
                                        public class Roots extends com.fasterxml.jackson.databind.JsonSerializer<Root> {
                                            @Override
                                            public void serialize(Root value, com.fasterxml.jackson.core.JsonGenerator out,
                                                    com.fasterxml.jackson.databind.SerializerProvider serializers)
                                                    throws java.io.IOException {
                                                out.writeString("root");
                                            }
                                        }
                                        """)));
    }

    // Pins WEB-HANDLER-BODYTYPES-7.
    @ParameterizedTest(name = "{0}")
    @MethodSource("responseExemptions")
    @DisplayName("guard: a member or class the response walk does not judge builds")
    void responseExemptionsBuild(
            @NotNull String place, @NotNull Map<String, String> sources, @TempDir Path dir) {
        withRoute(sources, returningRoute("Root"));

        assertThatCode(() -> BodyTypeFixtures.buildRoutes(dir, sources, PROBE, HttpVerb.GET))
                .doesNotThrowAnyException();
    }

    @NotNull
    private static Map<String, String> withRoute(
            @NotNull Map<String, String> sources, @NotNull String route) {
        sources.put(PROBE, controller("ProbeController", route));
        return sources;
    }

    private static void assertRequestRefused(
            @NotNull Path dir,
            @NotNull Map<String, String> sources,
            String path,
            @NotNull String type) {
        assertRefused(dir, sources, HttpVerb.POST, path, type, "read");
    }

    private static void assertResponseRefused(
            @NotNull Path dir,
            @NotNull Map<String, String> sources,
            String path,
            @NotNull String type) {
        assertRefused(dir, sources, HttpVerb.GET, path, type, "writ");
    }

    /** The failure of WEB-HANDLER-BODYTYPES-2: binding, path, type, reason and the types to use instead. */
    private static void assertRefused(
            @NotNull Path dir,
            @NotNull Map<String, String> sources,
            @NotNull HttpVerb verb,
            String path,
            @NotNull String type,
            @NotNull String reason) {
        var thrown =
                assertThatThrownBy(() -> BodyTypeFixtures.buildRoutes(dir, sources, PROBE, verb))
                        .isInstanceOf(RouteTableException.class)
                        .hasMessageContaining(PROBE)
                        .hasMessageContaining("probe")
                        .hasMessageContaining(type)
                        .hasMessageContaining(reason)
                        .hasMessageContaining("java.time.Instant")
                        .hasMessageContaining("java.time.LocalDate")
                        .hasMessageContaining("String");
        if (path != null) {
            thrown.satisfies(failure -> assertThat(failure.getMessage()).contains(path));
        }
    }
}
