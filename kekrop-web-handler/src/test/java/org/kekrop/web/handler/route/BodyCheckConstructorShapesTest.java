package org.kekrop.web.handler.route;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.kekrop.web.handler.route.ConstructorShapeFixtures.STRICT;
import static org.kekrop.web.handler.route.ConstructorShapeFixtures.assertAccepted;
import static org.kekrop.web.handler.route.ConstructorShapeFixtures.assertEntries;
import static org.kekrop.web.handler.route.ConstructorShapeFixtures.dto;
import static org.kekrop.web.handler.route.ConstructorShapeFixtures.read;
import static org.kekrop.web.handler.route.ConstructorShapeFixtures.route;
import static org.kekrop.web.handler.route.ConstructorShapeFixtures.text;

import java.nio.file.Path;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.kekrop.web.handler.route.ConstructorShapeFixtures.Route;
import org.kekrop.web.handler.route.DispatcherGeneratorTest.Harness;

/**
 * Task #1081: the body check on three shapes of named constructor parameters: a link through an alias only,
 * several constructors, and a name the mapper ignores. Each shape is measured with the real mapper ({@code read})
 * next to what the check answers.
 */
class BodyCheckConstructorShapesTest {

    // === a parameter linked to a member through an alias only
    // ======================================

    static Stream<Arguments> aliasLinks() {
        return Stream.of(
                Arguments.of(
                        "the parameter's name is the member's alias",
                        "@JsonAlias(\"s\") public @NotNull String secret; "
                                + "public Dto(@JsonProperty(\"s\") String x) { secret = x; }"),
                Arguments.of(
                        "the parameter's alias is the member's name",
                        "private @NotNull String secret; public Dto("
                                + "@JsonProperty(\"s\") @JsonAlias(\"secret\") String x) "
                                + "{ secret = x; }"));
    }

    // Pins WEB-HANDLER-CONSTRUCTORS-1, WEB-HANDLER-BODYVALIDATION-8, WEB-HANDLER-STRICTBODY-2.
    @ParameterizedTest(name = "{0}")
    @MethodSource("aliasLinks")
    @DisplayName("a link through an alias accepts both names and either makes the member present")
    void aliasLinkAcceptsBothNames(
            @NotNull String shape, @NotNull String declarations, @TempDir Path dir)
            throws Exception {
        Route route = route(dir, dto(STRICT, declarations, "String.valueOf(secret)"));
        assertThat(read(dir, "{\"s\":\"x\"}")).isEqualTo("x");
        assertThat(read(dir, "{\"secret\":\"y\"}")).isEqualTo("y");

        Harness.CapturedResponse parameterName = route.post("{\"s\":\"x\"}");
        Harness.CapturedResponse memberName = route.post("{\"secret\":\"y\"}");
        Harness.CapturedResponse absent = route.post("{}");

        assertAccepted(parameterName);
        assertAccepted(memberName);
        assertEntries(absent, tuple("REQUIRED", "secret"));
    }

    // === only the constructor the mapper uses
    // =======================================================

    // A class with a @JsonCreator is not checked at all, so those shapes are pinned on the schema,
    // in
    // SchemaConstructorShapesTest.
    static Stream<Arguments> usedConstructor() {
        return Stream.of(
                Arguments.of(
                        "@ConstructorProperties beside @JsonProperty",
                        "@ConstructorProperties(\"a\") public Dto(String x) { seen = x; } "
                                + "public Dto(@JsonProperty(\"b\") String y, "
                                + "@JsonProperty(\"c\") String z) { seen = y + z; }"),
                Arguments.of(
                        "a private @ConstructorProperties beside a public @JsonProperty one",
                        "@ConstructorProperties(\"a\") private Dto(String x) { seen = x; } "
                                + "public Dto(@JsonProperty(\"b\") String y, "
                                + "@JsonProperty(\"c\") String z) { seen = y + z; }"));
    }

    // Pins WEB-HANDLER-CONSTRUCTORS-2, WEB-HANDLER-CONSTRUCTORS-3, WEB-HANDLER-STRICTBODY-2.
    @ParameterizedTest(name = "{0}")
    @MethodSource("usedConstructor")
    @DisplayName("only the constructor the mapper uses adds properties")
    void onlyTheUsedConstructorAddsProperties(
            @NotNull String shape, @NotNull String constructors, @TempDir Path dir)
            throws Exception {
        Route route = route(dir, dto(STRICT, "private String seen; " + constructors, "seen"));
        assertThat(read(dir, "{\"a\":\"x\"}")).as("the mapper uses it").isEqualTo("x");

        Harness.CapturedResponse used = route.post("{\"a\":\"x\"}");
        Harness.CapturedResponse absent = route.post("{}");
        Harness.CapturedResponse other = route.post("{\"a\":\"x\",\"b\":\"y\"}");

        assertAccepted(used);
        assertEntries(absent, tuple("REQUIRED", "a"));
        assertEntries(other, tuple("UNKNOWN_MEMBER", "b"));
    }

    // Guard: WEB-HANDLER-CONSTRUCTORS-2, WEB-HANDLER-CONSTRUCTORS-3.
    @Test
    @DisplayName("guard: a named constructor beside an unnamed one is the used one")
    void namedConstructorBesideAnUnnamedOne(@TempDir Path dir) throws Exception {
        Route route =
                route(
                        dir,
                        dto(
                                STRICT,
                                "private String seen; "
                                        + "public Dto(@JsonProperty(\"a\") String x) { seen = x; } "
                                        + "public Dto(int p, int q) {}",
                                "seen"));
        assertThat(read(dir, "{\"a\":\"x\"}")).isEqualTo("x");

        Harness.CapturedResponse sent = route.post("{\"a\":\"x\"}");
        Harness.CapturedResponse absent = route.post("{}");

        assertAccepted(sent);
        assertEntries(absent, tuple("REQUIRED", "a"));
    }

    // Pins WEB-HANDLER-CONSTRUCTORS-3, WEB-HANDLER-STRICTBODY-2.
    @Test
    @DisplayName("another constructor's parameter gives a member no name")
    void unusedConstructorGivesNoName(@TempDir Path dir) throws Exception {
        Route route =
                route(
                        dir,
                        dto(
                                STRICT,
                                "private @NotNull String secret; "
                                        + "@ConstructorProperties(\"secret\") "
                                        + "public Dto(String x) { secret = x; } "
                                        + "public Dto(@JsonProperty(\"sec\") String s, int i) {}",
                                "secret"));
        assertThat(read(dir, "{\"sec\":\"x\"}")).as("the mapper drops sec").isEqualTo("null");

        Harness.CapturedResponse sent = route.post("{\"secret\":\"x\",\"sec\":\"x\"}");

        assertEntries(sent, tuple("UNKNOWN_MEMBER", "sec"));
    }

    // Pins WEB-HANDLER-CONSTRUCTORS-3, WEB-HANDLER-BODYVALIDATION-8.
    @Test
    @DisplayName("another constructor's parameter excludes no member")
    void unusedConstructorExcludesNothing(@TempDir Path dir) throws Exception {
        Route route =
                route(
                        dir,
                        dto(
                                STRICT,
                                "private @NotNull String secret; "
                                        + "@ConstructorProperties(\"secret\") "
                                        + "public Dto(String x) { secret = x; } "
                                        + "public Dto(@JsonProperty(value = \"secret\", "
                                        + "access = JsonProperty.Access.READ_ONLY) String s, "
                                        + "int i) {}",
                                "String.valueOf(secret)"));
        assertThat(read(dir, "{\"secret\":\"x\"}")).isEqualTo("x");

        Harness.CapturedResponse sent = route.post("{\"secret\":\"x\"}");
        Harness.CapturedResponse absent = route.post("{}");

        assertAccepted(sent);
        assertEntries(absent, tuple("REQUIRED", "secret"));
    }

    // Pins WEB-HANDLER-CONSTRUCTORS-4.
    @Test
    @DisplayName("another constructor's parameter type turns no type check off")
    void unusedConstructorTurnsNoTypeCheckOff(@TempDir Path dir) throws Exception {
        Route route =
                route(
                        dir,
                        dto(
                                "",
                                "private @NotNull String secret; "
                                        + "@ConstructorProperties(\"secret\") "
                                        + "public Dto(String x) { secret = x; } "
                                        + "public Dto(@JsonProperty(\"secret\") Integer s, int i) {}",
                                "secret"));

        Harness.CapturedResponse wrong = route.post("{\"secret\":5}");

        assertEntries(wrong, tuple("INVALID_VALUE", "secret"));
    }

    // Pins WEB-HANDLER-BODYVALIDATION-8, WEB-HANDLER-CONSTRUCTORS-3, WEB-HANDLER-STRICTBODY-2.
    @Test
    @DisplayName("another constructor's @JsonProperty does not take an @JsonIgnore member")
    void unusedConstructorTakesNoIgnoredMember(@TempDir Path dir) throws Exception {
        Route route =
                route(
                        dir,
                        dto(
                                STRICT,
                                "private String name; @JsonIgnore private @NotNull String secret; "
                                        + "@ConstructorProperties(\"name\") "
                                        + "public Dto(String x) { name = x; } "
                                        + "public Dto(@JsonProperty(\"secret\") String s, int i) {}",
                                "name + \"|\" + secret"));
        String json = "{\"name\":\"a\",\"secret\":\"x\"}";
        assertThat(read(dir, json)).as("the mapper drops secret").isEqualTo("a|null");

        Harness.CapturedResponse absent = route.post("{\"name\":\"a\"}");
        Harness.CapturedResponse sent = route.post(json);

        assertAccepted(absent);
        assertEntries(sent, tuple("UNKNOWN_MEMBER", "secret"));
    }

    // Pins WEB-HANDLER-CONSTRUCTORS-2, WEB-HANDLER-CONSTRUCTORS-3, WEB-HANDLER-STRICTBODY-2.
    @Test
    @DisplayName("among constructors of equal rank each parameter is accepted and not required")
    void equalRankAcceptedAndNotRequired(@TempDir Path dir) throws Exception {
        Route route =
                route(
                        dir,
                        dto(
                                STRICT,
                                "public Dto(@JsonProperty(\"a\") String x) {} "
                                        + "public Dto(@JsonProperty(\"b\") String y, "
                                        + "@JsonProperty(\"c\") String z) {}",
                                "\"ok\""));

        // The mapper refuses two constructors of equal rank altogether, so only the check is asked.
        Harness.CapturedResponse absent = route.post("{}");
        Harness.CapturedResponse sent = route.post("{\"a\":\"x\",\"b\":\"y\",\"c\":\"z\"}");

        assertThat(text(absent)).doesNotContain("INVALID_BODY");
        assertThat(text(sent)).doesNotContain("INVALID_BODY");
    }

    // === a name the mapper ignores through @JsonIgnore
    // ==============================================

    static Stream<Arguments> ignoredAccessors() {
        return Stream.of(
                Arguments.of("a getter", "@JsonIgnore public String getSecret() { return seen; }"),
                Arguments.of("a setter", "@JsonIgnore public void setSecret(String s) {}"));
    }

    // Pins WEB-HANDLER-CONSTRUCTORS-2, WEB-HANDLER-STRICTBODY-2.
    @ParameterizedTest(name = "{0}")
    @MethodSource("ignoredAccessors")
    @DisplayName("a @ConstructorProperties name an accessor excludes is no property")
    void ignoredNameIsNoProperty(@NotNull String shape, @NotNull String accessor, @TempDir Path dir)
            throws Exception {
        Route route =
                route(
                        dir,
                        dto(
                                STRICT,
                                "private String name; private String seen; "
                                        + "@ConstructorProperties({\"name\", \"secret\"}) "
                                        + "public Dto(String n, String s) { name = n; seen = s; } "
                                        + accessor,
                                "name + \"|\" + seen"));
        String json = "{\"name\":\"a\",\"secret\":\"x\"}";
        assertThat(read(dir, json)).as("the mapper drops secret").isEqualTo("a|null");

        Harness.CapturedResponse absent = route.post("{\"name\":\"a\"}");
        Harness.CapturedResponse sent = route.post(json);

        assertAccepted(absent);
        assertEntries(sent, tuple("UNKNOWN_MEMBER", "secret"));
    }

    static Stream<Arguments> keptByJsonProperty() {
        String getter = "@JsonIgnore public String getSecret() { return secret; } ";
        return Stream.of(
                Arguments.of(
                        "on the field", "@JsonProperty private @NotNull String secret; " + getter),
                Arguments.of(
                        "on the setter",
                        "private @NotNull String secret; @JsonProperty "
                                + "public void setSecret(String s) { secret = s; } "
                                + getter),
                Arguments.of(
                        "on the field, beside a @ConstructorProperties parameter",
                        "@JsonProperty private @NotNull String secret; "
                                + "@ConstructorProperties(\"secret\") "
                                + "public Dto(String s) { secret = s; } "
                                + getter));
    }

    // Pins WEB-HANDLER-BODYVALIDATION-8, WEB-HANDLER-STRICTBODY-2.
    @ParameterizedTest(name = "{0}")
    @MethodSource("keptByJsonProperty")
    @DisplayName("@JsonProperty on the field or setter keeps a member whose getter is @JsonIgnore")
    void ignoredGetterBesideJsonProperty(
            @NotNull String shape, @NotNull String declarations, @TempDir Path dir)
            throws Exception {
        Route route = route(dir, dto(STRICT, declarations, "String.valueOf(secret)"));
        assertThat(read(dir, "{\"secret\":\"x\"}")).as("the mapper reads it").isEqualTo("x");

        Harness.CapturedResponse sent = route.post("{\"secret\":\"x\"}");
        Harness.CapturedResponse absent = route.post("{}");

        assertAccepted(sent);
        assertEntries(absent, tuple("REQUIRED", "secret"));
    }

    // === the ordinary shapes keep their required members
    // ============================================

    static Stream<Arguments> ordinary() {
        return Stream.of(
                Arguments.of(
                        "one named constructor",
                        dto(
                                STRICT,
                                "private @NotNull String a; private @NotNull String b; "
                                        + "public Dto(@JsonProperty(\"a\") String a, "
                                        + "@JsonProperty(\"b\") String b) "
                                        + "{ this.a = a; this.b = b; }",
                                "a + b")),
                Arguments.of(
                        "a no-argument constructor",
                        dto(
                                STRICT,
                                "public @NotNull String a; public @NotNull String b;",
                                "a + b")),
                Arguments.of(
                        "a record",
                        """
                        package com.example;
                        import org.jetbrains.annotations.NotNull;
                        @org.kekrop.web.StrictBody
                        public record Dto(@NotNull String a, @NotNull String b) {
                            public String peek() {
                                return a + b;
                            }
                        }
                        """));
    }

    // Guard: WEB-HANDLER-CONSTRUCTORS-2, WEB-HANDLER-CONSTRUCTORS-3, WEB-HANDLER-BODYVALIDATION-8.
    @ParameterizedTest(name = "{0}")
    @MethodSource("ordinary")
    @DisplayName("guard: the members of an ordinary shape stay required")
    void ordinaryShapesStayRequired(
            @NotNull String shape, @NotNull String source, @TempDir Path dir) throws Exception {
        Route route = route(dir, source);
        assertThat(read(dir, "{\"a\":\"x\",\"b\":\"y\"}")).isEqualTo("xy");

        Harness.CapturedResponse sent = route.post("{\"a\":\"x\",\"b\":\"y\"}");
        Harness.CapturedResponse absent = route.post("{}");

        assertAccepted(sent);
        assertEntries(absent, tuple("REQUIRED", "a"), tuple("REQUIRED", "b"));
    }
}
