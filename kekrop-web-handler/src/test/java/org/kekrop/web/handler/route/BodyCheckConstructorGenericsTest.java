package org.kekrop.web.handler.route;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.kekrop.web.handler.route.OutcomeFixtures.controller;

import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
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
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.web.core.json.KekropJson;
import org.kekrop.web.handler.route.DispatcherGeneratorTest.Harness;

/**
 * Task #1079: the body check judges a member and a parameter property by the constructor parameter's generic type.
 * What the mapper does with a body is measured on the compiled class with the real mapper.
 */
class BodyCheckConstructorGenericsTest {

    private static final String CONTROLLER = "com.example.ProbeController";
    private static final String DTO = "com.example.Dto";

    private static final Map<String, String> TYPES =
            Map.of(
                    "com.example.Address",
                    "package com.example; public class Address { "
                            + "public @org.jetbrains.annotations.NotNull String city; }",
                    "com.example.Box",
                    "package com.example; public class Box<T> { public T value; }",
                    "com.example.Level",
                    "package com.example; public enum Level { LOW, HIGH }",
                    "com.example.Prefix",
                    """
                    package com.example;
                    import com.fasterxml.jackson.core.JsonParser;
                    import com.fasterxml.jackson.databind.DeserializationContext;
                    import com.fasterxml.jackson.databind.JsonDeserializer;
                    public class Prefix extends JsonDeserializer<String> {
                        @Override
                        public String deserialize(JsonParser parser, DeserializationContext context)
                                throws java.io.IOException {
                            return "d:" + parser.getValueAsString();
                        }
                    }
                    """);

    /** A plain class {@code Dto} with the given members and constructors; {@code peek()} returns {@code peek}. */
    @NotNull
    private static String dto(@NotNull String declarations, @NotNull String peek) {
        return """
        package com.example;
        import com.fasterxml.jackson.annotation.*;
        import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
        import java.util.List;
        import org.jetbrains.annotations.NotNull;
        public class Dto {
            %s
            public String peek() {
                return %s;
            }
        }
        """
                .formatted(declarations, peek);
    }

    // === a parameter with other generic arguments than the field
    // ===================================

    static Stream<Arguments> otherArguments() {
        return Stream.of(
                Arguments.of(
                        "List<String> for a List<Address> field",
                        "List<Address>",
                        "",
                        "List<String>",
                        "{\"secret\":[\"x\"]}"),
                Arguments.of(
                        "Box<String> for a Box<Address> field",
                        "Box<Address>",
                        "",
                        "Box<String>",
                        "{\"secret\":{\"value\":\"x\"}}"),
                Arguments.of(
                        "List<List<String>> for a List<List<Address>> field",
                        "List<List<Address>>",
                        "",
                        "List<List<String>>",
                        "{\"secret\":[[\"x\"]]}"),
                Arguments.of(
                        "a list of the constructor's own variable for a List<Address> field",
                        "List<Address>",
                        "<X> ",
                        "List<X>",
                        "{\"secret\":[\"x\"]}"),
                Arguments.of(
                        "a raw List for a List<Address> field",
                        "List<Address>",
                        "@SuppressWarnings(\"rawtypes\") ",
                        "List",
                        "{\"secret\":[\"x\"]}"));
    }

    // Pins WEB-HANDLER-CONSTRUCTORS-4, WEB-HANDLER-BODYVALIDATION-12.
    @ParameterizedTest(name = "{0}")
    @MethodSource("otherArguments")
    @DisplayName("a member a parameter reads with other generic arguments is not descended into")
    void otherGenericArgumentsTurnTheCheckOff(
            @NotNull String shape,
            @NotNull String field,
            @NotNull String typeParameters,
            @NotNull String parameter,
            @NotNull String json,
            @TempDir Path dir)
            throws Exception {
        Route route =
                route(
                        dir,
                        "Dto",
                        dto(
                                "public "
                                        + field
                                        + " secret; private String seen; public Dto() {} public "
                                        + typeParameters
                                        + "Dto(@JsonProperty(\"secret\") "
                                        + parameter
                                        + " s) { seen = String.valueOf((Object) s); }",
                                "seen"));
        read(dir, json);

        Harness.CapturedResponse response = route.post(json);

        assertThat(response.status).as(text(response)).isEqualTo(200);
    }

    // Guard: WEB-HANDLER-CONSTRUCTORS-4.
    @Test
    @DisplayName("guard: a raw field beside a parameterised parameter is not type-checked")
    void rawFieldBesideAParameterisedParameterIsInDoubt(@TempDir Path dir) throws Exception {
        Route route =
                route(
                        dir,
                        "Dto",
                        dto(
                                "@SuppressWarnings(\"rawtypes\") public List secret; "
                                        + "private String seen; public Dto() {} "
                                        + "public Dto(@JsonProperty(\"secret\") List<Address> s) "
                                        + "{ seen = String.valueOf(s); }",
                                "seen"));

        Harness.CapturedResponse response = route.post("{\"secret\":5}");

        assertThat(text(response)).doesNotContain("INVALID_BODY");
    }

    static Stream<Arguments> sameType() {
        return Stream.of(
                Arguments.of("beside a no-argument constructor", "public Dto() {} "),
                Arguments.of("as the only constructor", ""));
    }

    // Guard: WEB-HANDLER-CONSTRUCTORS-4, WEB-HANDLER-BODYVALIDATION-12.
    @ParameterizedTest(name = "{0}")
    @MethodSource("sameType")
    @DisplayName("guard: the same generic type on field and parameter stays checked inside")
    void sameGenericTypeStaysChecked(
            @NotNull String shape, @NotNull String noArguments, @TempDir Path dir)
            throws Exception {
        Route route =
                route(
                        dir,
                        "Dto",
                        dto(
                                "public List<Address> items; public Box<Address> box; "
                                        + noArguments
                                        + "public Dto(@JsonProperty(\"items\") List<Address> i, "
                                        + "@JsonProperty(\"box\") Box<Address> b) "
                                        + "{ items = i; box = b; }",
                                "\"ok\""));

        Harness.CapturedResponse missing = route.post("{\"items\":[{}],\"box\":{\"value\":{}}}");
        Harness.CapturedResponse shapes = route.post("{\"items\":[5],\"box\":{\"value\":5}}");

        assertEntries(
                missing, tuple("REQUIRED", "items.0.city"), tuple("REQUIRED", "box.value.city"));
        assertEntries(
                shapes, tuple("INVALID_VALUE", "items.0"), tuple("INVALID_VALUE", "box.value"));
    }

    // Guard: WEB-HANDLER-CONSTRUCTORS-4, BYTECODE-GENERICS-12.
    @Test
    @DisplayName("guard: a parameter typed by the class's variable, as the field is, stays checked")
    void classVariableOnBothSidesStaysChecked(@TempDir Path dir) throws Exception {
        String source =
                """
                package com.example;
                import com.fasterxml.jackson.annotation.JsonProperty;
                import org.jetbrains.annotations.NotNull;
                public class Dto<T> {
                    public T value;
                    public Dto(@JsonProperty("value") T v) {
                        value = v;
                    }
                    public String peek() {
                        return "ok";
                    }
                }
                """;
        Route route = route(dir, "Dto<Address>", source);

        Harness.CapturedResponse response = route.post("{\"value\":{}}");

        assertEntries(response, tuple("REQUIRED", "value.city"));
    }

    // === a parameter property: elements of a List parameter without a field
    // =========================

    static Stream<Arguments> elements() {
        return Stream.of(
                Arguments.of("a DTO element", "List<Address>", "[{}]", "REQUIRED", "more.0.city"),
                Arguments.of(
                        "a non-object DTO element",
                        "List<Address>",
                        "[5]",
                        "INVALID_VALUE",
                        "more.0"),
                Arguments.of(
                        "a scalar element", "List<Integer>", "[\"x\"]", "INVALID_VALUE", "more.0"),
                Arguments.of(
                        "an enum element", "List<Level>", "[\"NO\"]", "UNKNOWN_VALUE", "more.0"),
                Arguments.of(
                        "a nested list",
                        "List<List<Address>>",
                        "[[{}]]",
                        "REQUIRED",
                        "more.0.0.city"));
    }

    // Pins WEB-HANDLER-CONSTRUCTORS-2, WEB-HANDLER-BODYVALIDATION-12.
    @ParameterizedTest(name = "{0}")
    @MethodSource("elements")
    @DisplayName("the elements of a List parameter without a field are checked")
    void elementsOfAParameterPropertyAreChecked(
            @NotNull String shape,
            @NotNull String type,
            @NotNull String value,
            @NotNull String code,
            @NotNull String path,
            @TempDir Path dir)
            throws Exception {
        Route route =
                route(
                        dir,
                        "Dto",
                        dto(
                                "private String seen; public Dto(@JsonProperty(\"more\") "
                                        + type
                                        + " m) { seen = String.valueOf(m); }",
                                "seen"));

        Harness.CapturedResponse response = route.post("{\"more\":" + value + "}");

        assertEntries(response, tuple(code, path));
    }

    // === @JsonDeserialize on a parameter
    // ============================================================

    static Stream<Arguments> deserialized() {
        String parameter =
                "@JsonProperty(\"secret\") @JsonDeserialize(using = Prefix.class) String s";
        return Stream.of(
                Arguments.of(
                        "a member the parameter binds",
                        "private String secret; public Dto(" + parameter + ") { secret = s; }",
                        "secret"),
                Arguments.of(
                        "a member beside a no-argument constructor",
                        "private String secret; public Dto() {} public Dto("
                                + parameter
                                + ") { secret = s; }",
                        "secret"),
                Arguments.of(
                        "a parameter property",
                        "private String seen; public Dto(" + parameter + ") { seen = s; }",
                        "seen"));
    }

    // Pins WEB-HANDLER-BODYVALIDATION-12.
    @ParameterizedTest(name = "{0}")
    @MethodSource("deserialized")
    @DisplayName("a value that a parameter's @JsonDeserialize reads is not type-checked")
    void deserializedParameterIsNotTypeChecked(
            @NotNull String shape,
            @NotNull String declarations,
            @NotNull String member,
            @TempDir Path dir)
            throws Exception {
        Route route = route(dir, "Dto", dto(declarations, member));
        String json = "{\"secret\":5}";
        assertThat(read(dir, json)).as("the mapper uses the deserializer").isEqualTo("d:5");

        Harness.CapturedResponse response = route.post(json);

        assertThat(response.status).as(text(response)).isEqualTo(200);
        assertThat(text(response)).isEqualTo("\"d:5\"");
    }

    // Guard: WEB-HANDLER-BODYVALIDATION-12.
    @ParameterizedTest(name = "{0}")
    @MethodSource("deserialized")
    @DisplayName("guard: a parameter with @JsonDeserialize stays required")
    void deserializedParameterStaysRequired(
            @NotNull String shape,
            @NotNull String declarations,
            @NotNull String member,
            @TempDir Path dir)
            throws Exception {
        Route route = route(dir, "Dto", dto(declarations, member));

        Harness.CapturedResponse response = route.post("{}");

        assertThat(response.status).as(text(response)).isEqualTo(422);
        assertThat(text(response)).contains("\"REQUIRED\"").contains("\"secret\"");
    }

    // === the mapper
    // =================================================================================

    /** What the real mapper makes of {@code json} read as the compiled {@code Dto}: its {@code peek()}. */
    @NotNull
    private static String read(@NotNull Path dir, @NotNull String json) throws Exception {
        try (URLClassLoader loader = new URLClassLoader(new URL[] {dir.toUri().toURL()})) {
            Class<?> type = loader.loadClass(DTO);
            Object value = KekropJson.readValue(json, type);
            return String.valueOf(type.getMethod("peek").invoke(value));
        }
    }

    // === harness
    // ====================================================================================

    /** The {@code POST /probe} route over {@code bodyType} that returns {@code body.peek()}. */
    @NotNull
    private static Route route(@NotNull Path dir, @NotNull String bodyType, @NotNull String dto)
            throws Exception {
        Map<String, String> sources = new LinkedHashMap<>(TYPES);
        sources.put(DTO, dto);
        sources.put(
                CONTROLLER,
                controller(
                        "ProbeController",
                        "    @Post(\"/probe\")\n"
                                + "    public static @NotNull String probe(@Body @NotNull "
                                + bodyType
                                + " body) {\n        return body.peek();\n    }\n"));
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

    private record Route(@NotNull Harness harness) {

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
    private static String text(@NotNull Harness.CapturedResponse response) {
        return response.body == null ? "" : new String(response.body, StandardCharsets.UTF_8);
    }

    /** The answer is the one 422 INVALID_BODY with exactly these code and field entries. */
    @SuppressWarnings("unchecked")
    private static void assertEntries(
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
