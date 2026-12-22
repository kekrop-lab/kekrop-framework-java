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
 * Task #1079: the body check names a constructor parameter as the JSON mapper does. What the mapper does with a
 * body is measured on the compiled class with the real mapper ({@code read}), next to what the check answers.
 * {@code peek()} shows what reached the object.
 */
class BodyCheckConstructorNamesTest {

    private static final String CONTROLLER = "com.example.ProbeController";
    private static final String DTO = "com.example.Dto";

    private static final String ADDRESS = "com.example.Address";
    private static final String ADDRESS_SOURCE =
            "package com.example; public class Address { "
                    + "public @org.jetbrains.annotations.NotNull String city; }";

    private static final String STRICT = "@org.kekrop.web.StrictBody";
    private static final String SNAKE =
            "@com.fasterxml.jackson.databind.annotation.JsonNaming("
                    + "com.fasterxml.jackson.databind.PropertyNamingStrategies"
                    + ".SnakeCaseStrategy.class)";

    /** A plain class {@code Dto} with the given members and constructors. */
    @NotNull
    private static String dto(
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

    /** A strict {@code Dto} whose {@code secret} field is filled by the parameter named {@code sec}. */
    @NotNull
    private static String renamed(@NotNull String annotations) {
        return dto(
                annotations,
                "private @NotNull String name; private @NotNull String secret; "
                        + "public Dto(@JsonProperty(\"name\") String name, "
                        + "@JsonProperty(\"sec\") String s) { this.name = name; this.secret = s; }",
                "name + \"|\" + secret");
    }

    // === a renamed parameter that no member is one property with
    // ============================

    // Pins WEB-HANDLER-CONSTRUCTORS-2, WEB-HANDLER-STRICTBODY-2, WEB-HANDLER-STRICTBODY-4.
    @Test
    @DisplayName("a strict body accepts the name a parameter's @JsonProperty gives")
    void strictBodyAcceptsTheRenamedParameter(@TempDir Path dir) throws Exception {
        Route route = route(dir, renamed(STRICT));
        String json = "{\"name\":\"a\",\"sec\":\"x\"}";
        assertThat(read(dir, json).peek).as("the real mapper reads sec").isEqualTo("a|x");

        Harness.CapturedResponse response = route.post(json);

        assertThat(response.status).as(text(response)).isEqualTo(200);
        assertThat(text(response)).isEqualTo("\"a|x\"");
    }

    // Pins WEB-HANDLER-CONSTRUCTORS-2, WEB-HANDLER-BODYVALIDATION-2.
    @Test
    @DisplayName("an absent renamed parameter is required under its JSON name, the field is not")
    void renamedParameterIsRequiredUnderItsJsonName(@TempDir Path dir) throws Exception {
        Route route = route(dir, renamed(""));

        Harness.CapturedResponse response = route.post("{\"name\":\"a\"}");

        assertEntries(response, tuple("REQUIRED", "sec"));
    }

    // Pins WEB-HANDLER-CONSTRUCTORS-2, WEB-HANDLER-BODYVALIDATION-12.
    @Test
    @DisplayName("a renamed parameter is type-checked by the parameter's type")
    void renamedParameterIsTypeChecked(@TempDir Path dir) throws Exception {
        Route route = route(dir, renamed(""));

        Harness.CapturedResponse response = route.post("{\"name\":\"a\",\"sec\":5}");

        assertEntries(response, tuple("INVALID_VALUE", "sec"));
    }

    // Pins WEB-HANDLER-CONSTRUCTORS-3, WEB-HANDLER-STRICTBODY-2.
    @Test
    @DisplayName("the field a renamed parameter fills is an unknown name of a strict body")
    void fieldFilledByARenamedParameterIsUnknown(@TempDir Path dir) throws Exception {
        Route route = route(dir, renamed(STRICT));
        String json = "{\"name\":\"a\",\"sec\":\"x\",\"secret\":\"y\"}";
        assertThat(read(dir, json).peek).as("the real mapper drops secret").isEqualTo("a|x");

        Harness.CapturedResponse response = route.post(json);

        assertEntries(response, tuple("UNKNOWN_MEMBER", "secret"));
    }

    // Pins WEB-HANDLER-CONSTRUCTORS-2, WEB-HANDLER-BODYVALIDATION-12.
    @Test
    @DisplayName("a renamed parameter of a DTO type or a list of one is descended into")
    void renamedParameterIsDescendedInto(@TempDir Path dir) throws Exception {
        Route route =
                route(
                        dir,
                        dto(
                                "",
                                "private Address address; private java.util.List<Address> all; "
                                        + "public Dto(@JsonProperty(\"home\") Address a, "
                                        + "@JsonProperty(\"more\") java.util.List<Address> m) "
                                        + "{ address = a; all = m; }",
                                "address.city + all.size()"),
                        ADDRESS,
                        ADDRESS_SOURCE);

        Harness.CapturedResponse response = route.post("{\"home\":{},\"more\":[{}]}");

        assertEntries(response, tuple("REQUIRED", "home.city"), tuple("REQUIRED", "more.0.city"));
    }

    static Stream<Arguments> optional() {
        return Stream.of(
                Arguments.of("a @Nullable parameter", "@Nullable String"),
                Arguments.of("a PatchField parameter", "org.kekrop.web.PatchField<String>"));
    }

    // Pins WEB-HANDLER-CONSTRUCTORS-2.
    @ParameterizedTest(name = "{0}")
    @MethodSource("optional")
    @DisplayName("an optional renamed parameter is not required and its name is known")
    void optionalRenamedParameterIsNotRequired(
            @NotNull String shape, @NotNull String type, @TempDir Path dir) throws Exception {
        Route route =
                route(
                        dir,
                        dto(
                                STRICT,
                                "private String secret; public Dto(@JsonProperty(\"sec\") "
                                        + type
                                        + " s) { secret = String.valueOf(s); }",
                                "\"ok\""));

        Harness.CapturedResponse absent = route.post("{}");
        Harness.CapturedResponse sent = route.post("{\"sec\":\"x\"}");

        assertThat(absent.status).as(text(absent)).isEqualTo(200);
        assertThat(sent.status).as(text(sent)).isEqualTo(200);
    }

    // Pins WEB-HANDLER-CONSTRUCTORS-2, WEB-HANDLER-CONSTRUCTORS-3.
    @Test
    @DisplayName("a READ_ONLY parameter is not bound, so its name is unknown")
    void readOnlyParameterIsNotBound(@TempDir Path dir) throws Exception {
        Route route =
                route(
                        dir,
                        dto(
                                STRICT,
                                "private String secret; public Dto(@JsonProperty(value = \"sec\", "
                                        + "access = JsonProperty.Access.READ_ONLY) String s) "
                                        + "{ secret = s; }",
                                "String.valueOf(secret)"));
        assertThat(read(dir, "{\"sec\":\"x\"}").peek).as("the mapper drops it").isEqualTo("null");

        Harness.CapturedResponse response = route.post("{\"sec\":\"x\"}");

        assertEntries(response, tuple("UNKNOWN_MEMBER", "sec"));
    }

    static Stream<Arguments> excluded() {
        return Stream.of(
                Arguments.of(
                        "access = READ_ONLY",
                        "",
                        "@JsonProperty(value = \"sec\", access = JsonProperty.Access.READ_ONLY)"),
                Arguments.of(
                        "a class-level @JsonIgnoreProperties",
                        "@JsonIgnoreProperties(\"sec\")",
                        "@JsonProperty(\"sec\")"));
    }

    // Pins WEB-HANDLER-CONSTRUCTORS-2, WEB-HANDLER-CONSTRUCTORS-3.
    @ParameterizedTest(name = "{0}")
    @MethodSource("excluded")
    @DisplayName("an excluded parameter is not required, nor is the field it fills")
    void excludedParameterIsNotRequired(
            @NotNull String shape,
            @NotNull String onClass,
            @NotNull String onParameter,
            @TempDir Path dir)
            throws Exception {
        Route route =
                route(
                        dir,
                        dto(
                                onClass,
                                "private @NotNull String secret; public Dto("
                                        + onParameter
                                        + " String s) { secret = s; }",
                                "String.valueOf(secret)"));
        assertThat(read(dir, "{\"sec\":\"x\"}").peek).as("the mapper drops it").isEqualTo("null");

        Harness.CapturedResponse response = route.post("{}");

        assertThat(response.status).as(text(response)).isEqualTo(200);
    }

    // Pins WEB-HANDLER-CONSTRUCTORS-2.
    @Test
    @DisplayName("a renamed parameter beside a no-argument constructor is a property too")
    void renamedParameterBesideANoArgumentConstructor(@TempDir Path dir) throws Exception {
        Route route =
                route(
                        dir,
                        dto(
                                STRICT,
                                "private String secret; public Dto() {} "
                                        + "public Dto(@JsonProperty(\"sec\") String s) "
                                        + "{ secret = s; }",
                                "String.valueOf(secret)"));
        assertThat(read(dir, "{\"sec\":\"x\"}").peek).as("the mapper reads sec").isEqualTo("x");

        Harness.CapturedResponse sent = route.post("{\"sec\":\"x\"}");
        Harness.CapturedResponse absent = route.post("{}");

        assertThat(sent.status).as(text(sent)).isEqualTo(200);
        assertEntries(absent, tuple("REQUIRED", "sec"));
    }

    // === a parameter and a member that are one property
    // ==========================================

    // Pins WEB-HANDLER-CONSTRUCTORS-1, WEB-HANDLER-BODYVALIDATION-8.
    @Test
    @DisplayName("a parameter's @JsonAlias is accepted and satisfies the member's presence")
    void parameterAliasIsAccepted(@TempDir Path dir) throws Exception {
        Route route =
                route(
                        dir,
                        dto(
                                STRICT,
                                "private @NotNull String secret; public Dto("
                                        + "@JsonProperty(\"secret\") @JsonAlias(\"s2\") String s) "
                                        + "{ secret = s; }",
                                "String.valueOf(secret)"));
        assertThat(read(dir, "{\"s2\":\"x\"}").peek).as("the mapper reads s2").isEqualTo("x");

        Harness.CapturedResponse sent = route.post("{\"s2\":\"x\"}");
        Harness.CapturedResponse absent = route.post("{}");

        assertThat(sent.status).as(text(sent)).isEqualTo(200);
        assertEntries(absent, tuple("REQUIRED", "secret"));
    }

    // Guard: WEB-HANDLER-CONSTRUCTORS-1.
    @Test
    @DisplayName("guard: the member's own annotations decide its nullability")
    void memberDecidesItsNullability(@TempDir Path dir) throws Exception {
        Route route =
                route(
                        dir,
                        dto(
                                "",
                                "private @Nullable String a; private @NotNull String b; "
                                        + "public Dto(@JsonProperty(\"a\") @NotNull String a, "
                                        + "@JsonProperty(\"b\") @Nullable String b) "
                                        + "{ this.a = a; this.b = b; }",
                                "a + b"));

        Harness.CapturedResponse response = route.post("{}");

        assertEntries(response, tuple("REQUIRED", "b"));
    }

    // Pins WEB-HANDLER-BODYVALIDATION-8, WEB-HANDLER-STRICTBODY-2.
    @Test
    @DisplayName("an @JsonIgnore member that a @JsonProperty parameter takes is bound")
    void ignoredMemberTakenByANamedParameterIsBound(@TempDir Path dir) throws Exception {
        Route route =
                route(
                        dir,
                        dto(
                                STRICT,
                                "@JsonIgnore private @NotNull String secret; public Dto("
                                        + "@JsonProperty(\"secret\") String s) { secret = s; }",
                                "String.valueOf(secret)"));
        assertThat(read(dir, "{\"secret\":\"x\"}").peek).as("the mapper reads it").isEqualTo("x");

        Harness.CapturedResponse sent = route.post("{\"secret\":\"x\"}");
        Harness.CapturedResponse absent = route.post("{}");

        assertThat(sent.status).as(text(sent)).isEqualTo(200);
        assertEntries(absent, tuple("REQUIRED", "secret"));
    }

    // Pins WEB-HANDLER-BODYVALIDATION-8, WEB-HANDLER-STRICTBODY-2.
    @ParameterizedTest(name = "{0}")
    @MethodSource("twoNames")
    @DisplayName("a member and its parameter named apart are both accepted by a strict body")
    void memberAndParameterNamesAreBothAccepted(
            @NotNull String name, @NotNull String json, @TempDir Path dir) throws Exception {
        Route route =
                route(
                        dir,
                        dto(
                                STRICT,
                                "@JsonProperty(\"sec\") private @NotNull String secret; public Dto("
                                        + "@JsonProperty(\"secret\") String s) { secret = s; }",
                                "String.valueOf(secret)"));
        assertThat(read(dir, json).peek).as("the mapper reads %s", name).isEqualTo("x");

        Harness.CapturedResponse response = route.post(json);

        assertThat(response.status).as(text(response)).isEqualTo(200);
    }

    static Stream<Arguments> twoNames() {
        return Stream.of(
                Arguments.of("the member's name", "{\"sec\":\"x\"}"),
                Arguments.of("the parameter's name", "{\"secret\":\"x\"}"));
    }

    // Guard: WEB-HANDLER-CONSTRUCTORS-1.
    @Test
    @DisplayName(
            "guard: a @ConstructorProperties entry is a Java name the member's rename replaces")
    void constructorPropertiesEntryIsAJavaName(@TempDir Path dir) throws Exception {
        Route route =
                route(
                        dir,
                        dto(
                                STRICT,
                                "@JsonProperty(\"sec\") private @NotNull String secret; "
                                        + "@ConstructorProperties(\"secret\") "
                                        + "public Dto(String s) { secret = s; }",
                                "String.valueOf(secret)"));
        assertThat(read(dir, "{\"secret\":\"x\"}").peek).as("dropped").isEqualTo("null");

        Harness.CapturedResponse sent = route.post("{\"sec\":\"x\"}");
        Harness.CapturedResponse javaName = route.post("{\"sec\":\"x\",\"secret\":\"x\"}");

        assertThat(sent.status).as(text(sent)).isEqualTo(200);
        assertEntries(javaName, tuple("UNKNOWN_MEMBER", "secret"));
    }

    // Pins WEB-HANDLER-CONSTRUCTORS-1.
    @Test
    @DisplayName("a canonical constructor's parameter renames its component, by position")
    void recordCanonicalParameterRenamesTheComponent(@TempDir Path dir) throws Exception {
        String source =
                """
                package com.example;
                import com.fasterxml.jackson.annotation.JsonProperty;
                import org.jetbrains.annotations.NotNull;
                @org.kekrop.web.StrictBody
                public record Dto(@NotNull String secret) {
                    public Dto(@JsonProperty("sec") String secret) {
                        this.secret = secret;
                    }
                    public String peek() {
                        return secret;
                    }
                }
                """;
        Route route = route(dir, source);
        assertThat(read(dir, "{\"sec\":\"x\"}").peek).as("the mapper reads sec").isEqualTo("x");

        Harness.CapturedResponse sent = route.post("{\"sec\":\"x\"}");
        Harness.CapturedResponse absent = route.post("{}");

        assertThat(sent.status).as(text(sent)).isEqualTo(200);
        assertEntries(absent, tuple("REQUIRED", "secret"));
    }

    // Pins WEB-HANDLER-CONSTRUCTORS-3, WEB-HANDLER-STRICTBODY-2.
    @Test
    @DisplayName("an @JsonIgnore member that only @ConstructorProperties names is not bound")
    void ignoredMemberListedByConstructorPropertiesIsNotBound(@TempDir Path dir) throws Exception {
        Route route =
                route(
                        dir,
                        dto(
                                STRICT,
                                "private String name; @JsonIgnore private @NotNull String secret; "
                                        + "@ConstructorProperties({\"name\", \"secret\"}) "
                                        + "public Dto(String n, String s) { name = n; secret = s; }",
                                "name + \"|\" + secret"));
        String json = "{\"name\":\"a\",\"secret\":\"x\"}";
        assertThat(read(dir, json).peek).as("the mapper drops secret").isEqualTo("a|null");

        Harness.CapturedResponse absent = route.post("{\"name\":\"a\"}");
        Harness.CapturedResponse sent = route.post(json);

        assertThat(absent.status).as(text(absent)).isEqualTo(200);
        assertEntries(sent, tuple("UNKNOWN_MEMBER", "secret"));
    }

    // === a fully named constructor
    // =================================================================

    static Stream<Arguments> fullyNamed() {
        return Stream.of(
                Arguments.of(
                        "@JsonProperty",
                        "public Dto(@JsonProperty(\"name\") String n) { name = n; }"),
                Arguments.of(
                        "@ConstructorProperties beside an unnamed constructor",
                        "@ConstructorProperties(\"name\") public Dto(String n) { name = n; } "
                                + "public Dto(int a, int b) {}"),
                Arguments.of(
                        "@JsonProperty beside an unnamed constructor",
                        "public Dto(@JsonProperty(\"name\") String n) { name = n; } "
                                + "public Dto(int a, int b) {}"));
    }

    // Pins WEB-HANDLER-CONSTRUCTORS-3, WEB-HANDLER-BODYVALIDATION-2, WEB-HANDLER-STRICTBODY-2.
    @ParameterizedTest(name = "{0}")
    @MethodSource("fullyNamed")
    @DisplayName("a member no parameter takes is not required and unknown to a strict body")
    void memberNoParameterTakesIsNotBound(
            @NotNull String shape, @NotNull String constructors, @TempDir Path dir)
            throws Exception {
        Route route =
                route(
                        dir,
                        dto(
                                STRICT,
                                "private String name; private @NotNull String secret = \"init\"; "
                                        + constructors,
                                "name + \"|\" + secret"));
        String json = "{\"name\":\"a\",\"secret\":\"x\"}";
        assertThat(read(dir, json).peek).as("the mapper drops secret").isEqualTo("a|init");

        Harness.CapturedResponse absent = route.post("{\"name\":\"a\"}");
        Harness.CapturedResponse sent = route.post(json);

        assertThat(absent.status).as(text(absent)).isEqualTo(200);
        assertEntries(sent, tuple("UNKNOWN_MEMBER", "secret"));
    }

    static Stream<Arguments> filledByTheMapper() {
        return Stream.of(
                Arguments.of(
                        "@JsonProperty",
                        "public Dto(@JsonProperty(\"name\") String n) { name = n; }"),
                Arguments.of(
                        "@ConstructorProperties",
                        "@ConstructorProperties(\"name\") public Dto(String n) { name = n; }"));
    }

    // Pins WEB-HANDLER-CONSTRUCTORS-4, WEB-HANDLER-BODYVALIDATION-12.
    @ParameterizedTest(name = "{0}")
    @MethodSource("filledByTheMapper")
    @DisplayName(
            "a nested body the constructor does not take but the mapper fills is checked inside")
    void nestedBodyOutsideTheConstructorIsChecked(
            @NotNull String shape, @NotNull String constructor, @TempDir Path dir)
            throws Exception {
        Route route =
                route(
                        dir,
                        dto(
                                "",
                                "private String name; private Address address; "
                                        + "private java.util.List<Address> items; "
                                        + constructor
                                        + " public Address getAddress() { return address; } "
                                        + "public java.util.List<Address> getItems() "
                                        + "{ return items; }",
                                "address.city + items.get(0).city"),
                        ADDRESS,
                        ADDRESS_SOURCE);
        String full = "{\"name\":\"a\",\"address\":{\"city\":\"c\"},\"items\":[{\"city\":\"d\"}]}";
        assertThat(read(dir, full).peek).as("the mapper fills both").isEqualTo("cd");

        Harness.CapturedResponse missing =
                route.post("{\"name\":\"a\",\"address\":{},\"items\":[{}]}");
        Harness.CapturedResponse shapes = route.post("{\"name\":\"a\",\"address\":5,\"items\":5}");

        assertEntries(
                missing, tuple("REQUIRED", "address.city"), tuple("REQUIRED", "items.0.city"));
        assertEntries(shapes, tuple("INVALID_VALUE", "address"), tuple("INVALID_VALUE", "items"));
    }

    // === a named parameter of another type
    // =========================================================

    static Stream<Arguments> anotherType() {
        return Stream.of(
                Arguments.of("a scalar field", "String", "{\"secret\":5}"),
                Arguments.of("a DTO field", "Address", "{\"secret\":5}"));
    }

    // Pins WEB-HANDLER-CONSTRUCTORS-4, WEB-HANDLER-BODYVALIDATION-12.
    @ParameterizedTest(name = "{0}")
    @MethodSource("anotherType")
    @DisplayName(
            "a named parameter of another type beside a no-argument constructor turns the type check off")
    void namedParameterOfAnotherTypeIsNotTypeChecked(
            @NotNull String shape, @NotNull String type, @NotNull String json, @TempDir Path dir)
            throws Exception {
        Route route =
                route(
                        dir,
                        dto(
                                "",
                                "public "
                                        + type
                                        + " secret; private Integer seen; public Dto() {} "
                                        + "public Dto(@JsonProperty(\"secret\") Integer s) "
                                        + "{ seen = s; }",
                                "String.valueOf(seen)"),
                        ADDRESS,
                        ADDRESS_SOURCE);
        assertThat(read(dir, json).peek).as("the mapper calls the constructor").isEqualTo("5");

        Harness.CapturedResponse response = route.post(json);

        assertThat(response.status).as(text(response)).isEqualTo(200);
        assertThat(text(response)).isEqualTo("\"5\"");
    }

    // === partly named and unnamed constructors
    // =====================================================

    static Stream<Arguments> inDoubt() {
        return Stream.of(
                Arguments.of(
                        "a partly named constructor",
                        "public Dto(@JsonProperty(\"name\") String n, String other) {}"),
                Arguments.of(
                        "a partly named constructor beside a fully named one",
                        "public Dto(@JsonProperty(\"name\") String n) {} "
                                + "public Dto(@JsonProperty(\"name\") String n, int other) {}"),
                Arguments.of("an unnamed constructor", "public Dto(String a, String b) {}"),
                Arguments.of(
                        "@JsonProperty without a value",
                        "public Dto(@JsonProperty String a, @JsonProperty String b) {}"));
    }

    // Guard: WEB-HANDLER-CONSTRUCTORS-3, WEB-HANDLER-CONSTRUCTORS-1.
    @ParameterizedTest(name = "{0}")
    @MethodSource("inDoubt")
    @DisplayName("guard: every member stays bound where a constructor is not fully named")
    void everyMemberIsBoundInDoubt(
            @NotNull String shape, @NotNull String constructors, @TempDir Path dir)
            throws Exception {
        Route route =
                route(
                        dir,
                        dto(
                                "",
                                "private @NotNull String name; private @NotNull String secret; "
                                        + constructors,
                                "name + secret"));

        Harness.CapturedResponse response = route.post("{}");

        assertEntries(response, tuple("REQUIRED", "name"), tuple("REQUIRED", "secret"));
    }

    // === @JsonProperty against @ConstructorProperties
    // ==============================================

    // Pins WEB-HANDLER-CONSTRUCTORS-1, WEB-HANDLER-CONSTRUCTORS-2, WEB-HANDLER-CONSTRUCTORS-3.
    @Test
    @DisplayName("@JsonProperty names the parameter, whatever @ConstructorProperties lists")
    void jsonPropertyWinsOverConstructorProperties(@TempDir Path dir) throws Exception {
        Route route =
                route(
                        dir,
                        dto(
                                STRICT,
                                "private @NotNull String name; private @NotNull String secret; "
                                        + "@ConstructorProperties({\"name\", \"secret\"}) "
                                        + "public Dto(String n, @JsonProperty(\"sec\") String s) "
                                        + "{ name = n; secret = s; }",
                                "name + \"|\" + secret"));
        String json = "{\"name\":\"a\",\"sec\":\"x\"}";
        assertThat(read(dir, json).peek).as("the mapper reads sec").isEqualTo("a|x");

        Harness.CapturedResponse sent = route.post(json);
        Harness.CapturedResponse absent = route.post("{\"name\":\"a\"}");
        Harness.CapturedResponse listed =
                route.post("{\"name\":\"a\",\"sec\":\"x\",\"secret\":\"y\"}");

        assertThat(sent.status).as(text(sent)).isEqualTo(200);
        assertEntries(absent, tuple("REQUIRED", "sec"));
        assertEntries(listed, tuple("UNKNOWN_MEMBER", "secret"));
    }

    // Guard: WEB-HANDLER-CONSTRUCTORS-1.
    @Test
    @DisplayName("guard: @JsonProperty without a value leaves the @ConstructorProperties name")
    void jsonPropertyWithoutAValueNamesNothing(@TempDir Path dir) throws Exception {
        Route route =
                route(
                        dir,
                        dto(
                                STRICT,
                                "private @NotNull String secret; @ConstructorProperties(\"secret\") "
                                        + "public Dto(@JsonProperty String s) { secret = s; }",
                                "String.valueOf(secret)"));

        Harness.CapturedResponse sent = route.post("{\"secret\":\"x\"}");
        Harness.CapturedResponse absent = route.post("{}");

        assertThat(sent.status).as(text(sent)).isEqualTo(200);
        assertEntries(absent, tuple("REQUIRED", "secret"));
    }

    // === @JsonNaming
    // ===============================================================================

    static Stream<Arguments> naming() {
        return Stream.of(
                Arguments.of(
                        "a @JsonProperty value of a member is not translated",
                        "@JsonProperty(\"firstName\")",
                        "firstName",
                        "firstName",
                        "firstName"),
                Arguments.of(
                        "a @ConstructorProperties entry of a member is translated",
                        "",
                        "firstName",
                        "first_name",
                        "firstName"),
                Arguments.of(
                        "a @JsonProperty value of no member is not translated",
                        "@JsonProperty(\"secretCode\")",
                        "firstName",
                        "secretCode",
                        "secretCode"),
                Arguments.of(
                        "a @ConstructorProperties entry of no member is translated",
                        "",
                        "secretCode",
                        "secret_code",
                        "secret_code"));
    }

    // Pins WEB-HANDLER-CONSTRUCTORS-1, WEB-HANDLER-CONSTRUCTORS-2, WEB-HANDLER-STRICTBODY-2.
    @ParameterizedTest(name = "{0}")
    @MethodSource("naming")
    @DisplayName("@JsonNaming translates a @ConstructorProperties entry, not a @JsonProperty value")
    void namingAndParameterNames(
            @NotNull String shape,
            @NotNull String onParameter,
            @NotNull String listed,
            @NotNull String jsonName,
            @NotNull String path,
            @TempDir Path dir)
            throws Exception {
        String constructor =
                onParameter.isEmpty()
                        ? "@ConstructorProperties(\"" + listed + "\") public Dto(String s)"
                        : "public Dto(" + onParameter + " String s)";
        Route route =
                route(
                        dir,
                        dto(
                                SNAKE + " " + STRICT,
                                "private String firstName; private String seen; "
                                        + constructor
                                        + " { firstName = s; seen = s; }",
                                "String.valueOf(seen)"));
        String json = "{\"" + jsonName + "\":\"x\"}";
        assertThat(read(dir, json).peek).as("the mapper reads %s", jsonName).isEqualTo("x");

        Harness.CapturedResponse sent = route.post(json);
        Harness.CapturedResponse absent = route.post("{}");

        assertThat(sent.status).as(text(sent)).isEqualTo(200);
        assertEntries(absent, tuple("REQUIRED", path));
    }

    // === the mapper
    // =================================================================================

    private record Read(@NotNull String peek) {}

    /** What the real mapper makes of {@code json} read as the compiled {@code Dto}. */
    @NotNull
    private static Read read(@NotNull Path dir, @NotNull String json) throws Exception {
        try (URLClassLoader loader = new URLClassLoader(new URL[] {dir.toUri().toURL()})) {
            Class<?> type = loader.loadClass(DTO);
            Object value = KekropJson.readValue(json, type);
            var peek = type.getMethod("peek");
            peek.setAccessible(true);
            return new Read(String.valueOf(peek.invoke(value)));
        }
    }

    // === harness
    // ====================================================================================

    /** The {@code POST /probe} route over {@code Dto} that returns {@code body.peek()}. */
    @NotNull
    private static Route route(
            @NotNull Path dir, @NotNull String source, @NotNull String... qNamesAndSources)
            throws Exception {
        Map<String, String> sources = new LinkedHashMap<>();
        sources.put(DTO, source);
        for (int i = 0; i < qNamesAndSources.length; i += 2) {
            sources.put(qNamesAndSources[i], qNamesAndSources[i + 1]);
        }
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
        return new String(response.body, StandardCharsets.UTF_8);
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
