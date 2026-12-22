package org.kekrop.web.handler.route;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.kekrop.web.handler.route.BodyTypeFixtures.bodyRoute;
import static org.kekrop.web.handler.route.BodyTypeFixtures.record;
import static org.kekrop.web.handler.route.BodyTypeFixtures.returningRoute;
import static org.kekrop.web.handler.route.BodyTypeFixtures.sources;
import static org.kekrop.web.handler.route.OutcomeFixtures.controller;

import java.nio.file.Path;
import java.util.Map;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;

/** Task #1070: which members of a body count as bound by Jackson when refused types are looked for. */
class BodyTypeRefusalMembersTest {

    private static final String PROBE = "com.example.ProbeController";

    @NotNull
    private static String plainClass(@NotNull String annotation, @NotNull String members) {
        return "package com.example; import com.fasterxml.jackson.annotation.*; "
                + "import java.time.Duration; "
                + annotation
                + " public class Root { "
                + members
                + " }";
    }

    @NotNull
    private static Arguments request(
            @NotNull String place, @NotNull String annotation, @NotNull String members) {
        return Arguments.of(
                place, plainClass(annotation, members), bodyRoute("Root"), HttpVerb.POST);
    }

    @NotNull
    private static Arguments response(@NotNull String place, @NotNull String members) {
        return Arguments.of(place, plainClass("", members), returningRoute("Root"), HttpVerb.GET);
    }

    static Stream<Arguments> unbound() {
        return Stream.of(
                Arguments.of(
                        "a READ_ONLY member of a request",
                        record(
                                "Root",
                                "@JsonProperty(access = JsonProperty.Access.READ_ONLY) Duration span"),
                        bodyRoute("Root"),
                        HttpVerb.POST),
                Arguments.of(
                        "a WRITE_ONLY member of a response",
                        record(
                                "Root",
                                "@JsonProperty(access = JsonProperty.Access.WRITE_ONLY) Duration span"),
                        returningRoute("Root"),
                        HttpVerb.GET),
                Arguments.of(
                        "a name listed by @JsonIgnoreProperties",
                        record("Root", "Duration span")
                                .replace(
                                        "public record",
                                        "@JsonIgnoreProperties(\"span\") public record"),
                        bodyRoute("Root"),
                        HttpVerb.POST),
                request("a private field with no accessor", "", "private Duration span;"),
                request(
                        "a private getter",
                        "",
                        "private Duration span; private Duration getSpan() { return span; }"),
                request(
                        "an is getter",
                        "",
                        "private Duration span; public Duration isSpan() { return span; }"),
                request(
                        "a transient field with only a getter",
                        "",
                        "private transient Duration span; public Duration getSpan() { return span; }"),
                request(
                        "a setter of another type",
                        "",
                        "private Duration span; public void setSpan(String s) {} public Duration getSpan() { return span; }"),
                request("@JsonAlias alone", "", "@JsonAlias(\"s\") private Duration span;"),
                request(
                        "fields visible only when not private",
                        "@JsonAutoDetect(fieldVisibility = JsonAutoDetect.Visibility.NON_PRIVATE)",
                        "private Duration span;"),
                request(
                        "getters switched off",
                        "@JsonAutoDetect(getterVisibility = JsonAutoDetect.Visibility.NONE)",
                        "private Duration span; public Duration getSpan() { return span; }"),
                request(
                        "setters switched off",
                        "@JsonAutoDetect(setterVisibility = JsonAutoDetect.Visibility.NONE)",
                        "private Duration span; public void setSpan(Duration s) { span = s; }"),
                response(
                        "only a setter in a response",
                        "private Duration span; public void setSpan(Duration s) { span = s; }"),
                response(
                        "a getter of another type in a response",
                        "@JsonProperty private Duration span; public String getSpan() { return \"x\"; }"),
                response(
                        "@JsonSetter alone in a response",
                        "@JsonSetter(\"span\") private Duration span;"),
                request("a public transient field", "", "public transient Duration span;"),
                request(
                        "a public field whose setter has another type",
                        "",
                        "public Duration span; public void setSpan(String s) {}"),
                response(
                        "a public field whose getter has another type in a response",
                        "public Duration span; public String getSpan() { return \"x\"; }"));
    }

    // Pins WEB-HANDLER-BODYTYPES-12, WEB-HANDLER-BODYTYPES-4, WEB-HANDLER-BODYTYPES-7.
    @ParameterizedTest(name = "{0}")
    @MethodSource("unbound")
    @DisplayName("a member Jackson does not bind is not judged")
    void unboundMemberBuilds(
            @NotNull String place,
            @NotNull String root,
            @NotNull String route,
            @NotNull HttpVerb verb,
            @TempDir Path dir) {
        Map<String, String> sources = sources("com.example.Root", root);
        sources.put(PROBE, controller("ProbeController", route));

        assertThatCode(() -> BodyTypeFixtures.buildRoutes(dir, sources, PROBE, verb))
                .doesNotThrowAnyException();
    }

    static Stream<Arguments> bound() {
        return Stream.of(
                response(
                        "a transient field with a getter in a response",
                        "private transient Duration span; public Duration getSpan() { return span; }"),
                request("a public field with no accessor", "", "public Duration span;"),
                request(
                        "a package field when not private fields are visible",
                        "@JsonAutoDetect(fieldVisibility = JsonAutoDetect.Visibility.NON_PRIVATE)",
                        "Duration span;"),
                request(
                        "a public getter",
                        "",
                        "private Duration span; public Duration getSpan() { return span; }"),
                request(
                        "a private setter",
                        "",
                        "private Duration span; private void setSpan(Duration s) { span = s; }"),
                request("@JsonProperty", "", "@JsonProperty private Duration span;"),
                request("@JsonFormat", "", "@JsonFormat private Duration span;"),
                request("@JsonView", "", "@JsonView(Object.class) private Duration span;"),
                request("@JsonSetter", "", "@JsonSetter(\"span\") private Duration span;"),
                request(
                        "every field visible",
                        "@JsonAutoDetect(fieldVisibility = JsonAutoDetect.Visibility.ANY)",
                        "private Duration span;"),
                request(
                        "every getter visible",
                        "@JsonAutoDetect(getterVisibility = JsonAutoDetect.Visibility.ANY)",
                        "private Duration span; private Duration getSpan() { return span; }"),
                response(
                        "@JsonGetter on a private getter",
                        "private Duration span; @JsonGetter(\"span\") private Duration getSpan() { return span; }"),
                Arguments.of(
                        "an upper-bounded wildcard element",
                        record("Root", "@NotNull List<? extends Duration> spans"),
                        bodyRoute("Root"),
                        HttpVerb.POST),
                Arguments.of(
                        "the elements of a collection subclass",
                        "package com.example; public class Root "
                                + "extends java.util.ArrayList<java.time.Duration> {}",
                        returningRoute("Root"),
                        HttpVerb.GET),
                response("a public field in a response", "public Duration span;"),
                Arguments.of(
                        "a READ_ONLY member of a response",
                        record(
                                "Root",
                                "@JsonProperty(access = JsonProperty.Access.READ_ONLY) Duration span"),
                        returningRoute("Root"),
                        HttpVerb.GET),
                Arguments.of(
                        "a WRITE_ONLY member of a request",
                        record(
                                "Root",
                                "@JsonProperty(access = JsonProperty.Access.WRITE_ONLY) Duration span"),
                        bodyRoute("Root"),
                        HttpVerb.POST));
    }

    // Pins WEB-HANDLER-BODYTYPES-12, WEB-HANDLER-BODYTYPES-3.
    @ParameterizedTest(name = "{0}")
    @MethodSource("bound")
    @DisplayName("ERROR: a member Jackson binds is judged")
    void boundMemberFailsTheBuild(
            @NotNull String place,
            @NotNull String root,
            @NotNull String route,
            @NotNull HttpVerb verb,
            @TempDir Path dir) {
        Map<String, String> sources = sources("com.example.Root", root);
        sources.put(PROBE, controller("ProbeController", route));

        assertThatThrownBy(() -> BodyTypeFixtures.buildRoutes(dir, sources, PROBE, verb))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("java.time.Duration");
    }

    // Pins WEB-HANDLER-BODYTYPES-4, WEB-HANDLER-BODYTYPES-7.
    @ParameterizedTest
    @EnumSource(
            value = HttpVerb.class,
            names = {"GET", "POST"})
    @DisplayName(
            "a member whose type carries @JsonIgnoreType is not judged, in a request and in a response")
    void memberOfAnIgnoredTypeBuilds(@NotNull HttpVerb verb, @TempDir Path dir) {
        Map<String, String> sources =
                sources(
                        "com.example.Root",
                        record("Root", "@NotNull Hidden hidden"),
                        "com.example.Hidden",
                        record("Hidden", "@NotNull Duration span")
                                .replace("public record", "@JsonIgnoreType public record"));
        sources.put(
                PROBE,
                controller(
                        "ProbeController",
                        verb == HttpVerb.GET ? returningRoute("Root") : bodyRoute("Root")));

        assertThatCode(() -> BodyTypeFixtures.buildRoutes(dir, sources, PROBE, verb))
                .doesNotThrowAnyException();
    }
}
