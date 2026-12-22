package org.kekrop.web.handler.route;

import static org.assertj.core.api.Assertions.assertThat;
import static org.kekrop.web.handler.route.ConstructorShapeFixtures.CONTROLLER;
import static org.kekrop.web.handler.route.ConstructorShapeFixtures.DTO;
import static org.kekrop.web.handler.route.ConstructorShapeFixtures.dto;
import static org.kekrop.web.handler.route.VariantsFixtures.asList;
import static org.kekrop.web.handler.route.VariantsFixtures.asMap;
import static org.kekrop.web.handler.route.VariantsFixtures.resolve;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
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
 * Task #1081: the object schema of a JSON body on three shapes of named constructor parameters. The names the
 * real mapper reads for the same sources are measured in {@code BodyCheckConstructorShapesTest}.
 */
class SchemaConstructorShapesTest {

    static Stream<Arguments> schemas() {
        String secretGetter = "@JsonIgnore public String getSecret() { return secret; } ";
        return Stream.of(
                Arguments.of(
                        "the parameter's name is the member's alias",
                        "@JsonAlias(\"s\") public @NotNull String secret; "
                                + "public Dto(@JsonProperty(\"s\") String x) { secret = x; }",
                        List.of("secret"),
                        List.of("secret")),
                Arguments.of(
                        "the parameter's alias is the member's name",
                        "private @NotNull String secret; public Dto("
                                + "@JsonProperty(\"s\") @JsonAlias(\"secret\") String x) "
                                + "{ secret = x; }",
                        List.of("secret"),
                        List.of("secret")),
                Arguments.of(
                        "@ConstructorProperties beside @JsonProperty",
                        "@ConstructorProperties(\"a\") public Dto(String x) {} "
                                + "public Dto(@JsonProperty(\"b\") String y, "
                                + "@JsonProperty(\"c\") String z) {}",
                        List.of("a"),
                        List.of("a")),
                Arguments.of(
                        "a DISABLED @JsonCreator",
                        "@JsonCreator(mode = JsonCreator.Mode.DISABLED) "
                                + "public Dto(@JsonProperty(\"b\") String x) {} "
                                + "public Dto(@JsonProperty(\"a\") String y, "
                                + "@JsonProperty(\"c\") @Nullable String z) {}",
                        List.of("a", "c"),
                        List.of("a")),
                Arguments.of(
                        "a private @JsonCreator",
                        "@JsonCreator private Dto(@JsonProperty(\"a\") String x) {} "
                                + "public Dto(@JsonProperty(\"b\") String y, "
                                + "@JsonProperty(\"c\") String z) {}",
                        List.of("a"),
                        List.of("a")),
                Arguments.of(
                        "two constructors of equal rank",
                        "public Dto(@JsonProperty(\"a\") String x) {} "
                                + "public Dto(@JsonProperty(\"b\") String y, "
                                + "@JsonProperty(\"c\") String z) {}",
                        List.of("a", "b", "c"),
                        List.of()),
                Arguments.of(
                        "a @JsonCreator factory",
                        "public Dto(@JsonProperty(\"b\") String y) {} "
                                + "private Dto(String z, int i) {} "
                                + "@JsonCreator public static Dto of("
                                + "@JsonProperty(\"z\") String z) { return new Dto(z, 0); }",
                        List.of("b"),
                        List.of()),
                Arguments.of(
                        "a delegating constructor",
                        "public Dto(@JsonProperty(\"b\") String y) {} "
                                + "@JsonCreator(mode = JsonCreator.Mode.DELEGATING) "
                                + "public Dto(java.util.Map<String, Object> m) {}",
                        List.of("b"),
                        List.of()),
                Arguments.of(
                        "another constructor's @JsonProperty does not take an @JsonIgnore member",
                        "public @NotNull String name; @JsonIgnore private @NotNull String secret; "
                                + "@JsonCreator public Dto(@JsonProperty(\"name\") String x) {} "
                                + "public Dto(@JsonProperty(\"secret\") String s, int i) {}",
                        List.of("name"),
                        List.of("name")),
                Arguments.of(
                        "another constructor's READ_ONLY excludes no member",
                        "private @NotNull String secret; "
                                + "@JsonCreator public Dto(@JsonProperty(\"secret\") String x) {} "
                                + "public Dto(@JsonProperty(value = \"secret\", "
                                + "access = JsonProperty.Access.READ_ONLY) String s, int i) {}",
                        List.of("secret"),
                        List.of("secret")),
                Arguments.of(
                        "a @ConstructorProperties name whose getter is @JsonIgnore",
                        "public @NotNull String name; private String secret; "
                                + "@ConstructorProperties({\"name\", \"secret\"}) "
                                + "public Dto(String n, String s) {} "
                                + secretGetter,
                        List.of("name"),
                        List.of("name")),
                Arguments.of(
                        "a @ConstructorProperties name whose setter is @JsonIgnore",
                        "public @NotNull String name; "
                                + "@ConstructorProperties({\"name\", \"secret\"}) "
                                + "public Dto(String n, String s) {} "
                                + "@JsonIgnore public void setSecret(String s) {}",
                        List.of("name"),
                        List.of("name")),
                Arguments.of(
                        "@JsonProperty on the field beside an ignored getter",
                        "public @NotNull String name; @JsonProperty private @NotNull String secret; "
                                + secretGetter,
                        List.of("name", "secret"),
                        List.of("name", "secret")),
                Arguments.of(
                        "@JsonProperty on the setter beside an ignored getter",
                        "public @NotNull String name; private @NotNull String secret; "
                                + "@JsonProperty public void setSecret(String s) { secret = s; } "
                                + secretGetter,
                        List.of("name", "secret"),
                        List.of("name", "secret")));
    }

    // Pins WEB-HANDLER-RECORDS-12, WEB-HANDLER-CONSTRUCTORS-1, WEB-HANDLER-CONSTRUCTORS-2,
    // WEB-HANDLER-CONSTRUCTORS-3, WEB-HANDLER-BODYVALIDATION-8.
    @ParameterizedTest(name = "{0}")
    @MethodSource("schemas")
    @DisplayName("the schema lists and requires what the mapper can use")
    void schema(
            @NotNull String shape,
            @NotNull String declarations,
            @NotNull List<String> properties,
            @NotNull List<String> required,
            @TempDir Path dir)
            throws Exception {
        Map<String, String> sources = new LinkedHashMap<>();
        sources.put(DTO, dto("", declarations, "\"ok\""));
        sources.put(
                CONTROLLER,
                VariantsFixtures.controller(
                        "ProbeController", VariantsFixtures.postRoute("probe", "/probe", "Dto")));
        Map<String, KekropClass<?>> compiled = VariantsFixtures.compile(dir, sources);
        FragmentContext ctx = BodyTypeFixtures.context(compiled, CONTROLLER);

        OpenApiFragmentGenerator.generate(ctx, HttpVerb.POST);

        Map<String, Object> schema =
                resolve(ctx.fragment(), Map.of("$ref", "#/components/schemas/" + DTO));
        assertThat(asMap(schema.get("properties")).keySet())
                .map(String::valueOf)
                .containsExactlyInAnyOrderElementsOf(properties);
        List<?> listed =
                schema.containsKey("required") ? asList(schema.get("required")) : List.of();
        assertThat(listed).map(String::valueOf).containsExactlyInAnyOrderElementsOf(required);
    }
}
