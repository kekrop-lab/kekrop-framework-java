package org.kekrop.web.handler.route;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.kekrop.web.handler.route.BodyTypeFixtures.bodyRoute;
import static org.kekrop.web.handler.route.BodyTypeFixtures.record;
import static org.kekrop.web.handler.route.BodyTypeFixtures.returningRoute;
import static org.kekrop.web.handler.route.BodyTypeFixtures.sources;
import static org.kekrop.web.handler.route.OutcomeFixtures.controller;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Task #1070: members that Jackson hides or replaces through an annotation elsewhere than on the member itself,
 * and type arguments inside arrays and wildcards.
 */
class BodyTypeHiddenMembersTest {

    private static final String PROBE = "com.example.ProbeController";
    private static final String ITEM = record("Item", "Duration at");
    private static final String BEAN =
            "package com.example; public class Bean { public java.time.Duration at; }";

    /** A {@code Root} record over {@code components}, carrying {@code annotation}. */
    @NotNull
    private static String root(@NotNull String annotation, @NotNull String components) {
        return record("Root", components).replace("public record", annotation + " public record");
    }

    /** One case per verb: the route takes {@code Root} for {@code POST}, returns it for {@code GET}. */
    @NotNull
    private static Stream<Arguments> cases(
            @NotNull String place,
            @NotNull List<HttpVerb> verbs,
            @NotNull String... qNamesAndSources) {
        List<Arguments> cases = new ArrayList<>();
        for (HttpVerb verb : verbs) {
            cases.add(Arguments.of(place, verb, sources(qNamesAndSources)));
        }
        return cases.stream();
    }

    static Stream<Arguments> hidden() {
        List<HttpVerb> both = List.of(HttpVerb.GET, HttpVerb.POST);
        List<HttpVerb> get = List.of(HttpVerb.GET);
        List<HttpVerb> post = List.of(HttpVerb.POST);
        return Stream.of(
                        cases(
                                "a class carrying an annotation that bundles @JsonSerialize",
                                both,
                                "com.example.Root",
                                root("@Written", "Duration at"),
                                "com.example.Written",
                                "package com.example; "
                                        + "@com.fasterxml.jackson.annotation.JacksonAnnotationsInside "
                                        + "@com.fasterxml.jackson.databind.annotation.JsonSerialize "
                                        + "@java.lang.annotation.Retention(java.lang.annotation.RetentionPolicy.RUNTIME) "
                                        + "public @interface Written {}"),
                        cases(
                                "a class the body check cannot model",
                                both,
                                "com.example.Root",
                                root("@JsonTypeInfo(use = JsonTypeInfo.Id.NAME)", "Duration at")),
                        cases(
                                "a member outside the class's @JsonIncludeProperties",
                                both,
                                "com.example.Root",
                                root("@JsonIncludeProperties(\"id\")", "String id, Duration at")),
                        cases(
                                "a member-level @JsonIgnoreProperties over a record, in a response",
                                get,
                                "com.example.Root",
                                record("Root", "@JsonIgnoreProperties(\"at\") Item item"),
                                "com.example.Item",
                                ITEM),
                        cases(
                                "a member-level @JsonIgnoreProperties over the elements of a list",
                                both,
                                "com.example.Root",
                                record("Root", "@JsonIgnoreProperties(\"at\") List<Bean> items"),
                                "com.example.Bean",
                                BEAN),
                        cases(
                                "a member-level @JsonIgnoreProperties over map values and arrays",
                                get,
                                "com.example.Root",
                                record(
                                        "Root",
                                        "@JsonIgnoreProperties(\"at\") Map<String, Item[]> items"),
                                "com.example.Item",
                                ITEM),
                        cases(
                                "a member-level @JsonIncludeProperties",
                                both,
                                "com.example.Root",
                                record("Root", "@JsonIncludeProperties(\"id\") Bean item"),
                                "com.example.Bean",
                                BEAN),
                        cases(
                                "a @JsonValue method an interface declares",
                                get,
                                "com.example.Root",
                                "package com.example; public record Root(java.time.Duration at) implements Text { "
                                        + "public String text() { return \"v\"; } }",
                                "com.example.Text",
                                "package com.example; public interface Text { "
                                        + "@com.fasterxml.jackson.annotation.JsonValue String text(); }"),
                        cases(
                                "a @JsonValue of a superclass",
                                get,
                                "com.example.Root",
                                "package com.example; public class Root extends Base { "
                                        + "public java.time.Duration at; }",
                                "com.example.Base",
                                "package com.example; public class Base { "
                                        + "@com.fasterxml.jackson.annotation.JsonValue public String text() "
                                        + "{ return \"v\"; } }"),
                        cases(
                                "a class-level @JsonSerialize of a @Variants interface",
                                get,
                                "com.example.Root",
                                "package com.example; @org.kekrop.web.Variants(by = \"type\") "
                                        + "@com.fasterxml.jackson.databind.annotation.JsonSerialize "
                                        + "public sealed interface Root permits Edit {}",
                                "com.example.Edit",
                                "package com.example; @org.kekrop.web.Variant(\"edit\") "
                                        + "public record Edit(java.time.Duration at) implements Root {}"),
                        cases(
                                "a @JsonIgnoreProperties of an interface",
                                both,
                                "com.example.Root",
                                "package com.example; public record Root(String id, java.time.Duration at) "
                                        + "implements Hiding {}",
                                "com.example.Hiding",
                                "package com.example; @com.fasterxml.jackson.annotation.JsonIgnoreProperties(\"at\") "
                                        + "public interface Hiding {}"),
                        cases(
                                "a @JsonIgnore on the accessor an interface declares",
                                both,
                                "com.example.Root",
                                "package com.example; public record Root(String id, java.time.Duration at) "
                                        + "implements Hiding {}",
                                "com.example.Hiding",
                                "package com.example; public interface Hiding { "
                                        + "@com.fasterxml.jackson.annotation.JsonIgnore java.time.Duration at(); }"),
                        cases(
                                "a @JsonAutoDetect of a superclass",
                                both,
                                "com.example.Root",
                                "package com.example; public class Root extends Base { "
                                        + "public java.time.Duration at; public String getId() { return \"1\"; } }",
                                "com.example.Base",
                                "package com.example; import com.fasterxml.jackson.annotation.JsonAutoDetect; "
                                        + "@JsonAutoDetect(fieldVisibility = JsonAutoDetect.Visibility.NONE) "
                                        + "public class Base {}"),
                        cases(
                                "a class-level @JsonDeserialize of a superclass",
                                post,
                                "com.example.Root",
                                "package com.example; public class Root extends Base { "
                                        + "public java.time.Duration at; }",
                                "com.example.Base",
                                "package com.example; "
                                        + "@com.fasterxml.jackson.databind.annotation.JsonDeserialize "
                                        + "public class Base {}"),
                        cases(
                                "an annotation that bundles @JsonIgnore",
                                both,
                                "com.example.Root",
                                record("Root", "String id, @Hide Duration at"),
                                "com.example.Hide",
                                "package com.example; "
                                        + "@com.fasterxml.jackson.annotation.JacksonAnnotationsInside "
                                        + "@com.fasterxml.jackson.annotation.JsonIgnore "
                                        + "@java.lang.annotation.Retention(java.lang.annotation.RetentionPolicy.RUNTIME) "
                                        + "public @interface Hide {}"),
                        cases(
                                "a @JsonIdentityReference member written as its id",
                                get,
                                "com.example.Root",
                                record(
                                        "Root",
                                        "@JsonIdentityReference(alwaysAsId = true) Ident item"),
                                "com.example.Ident",
                                record("Ident", "String id, Duration at")),
                        cases(
                                "a @JsonBackReference member",
                                both,
                                "com.example.Root",
                                "package com.example; public class Root { "
                                        + "@com.fasterxml.jackson.annotation.JsonBackReference "
                                        + "public Bean item; }",
                                "com.example.Bean",
                                BEAN),
                        cases(
                                "a type that grows through arrays",
                                both,
                                "com.example.Root",
                                record("Root", "@Nullable Grow<String> grow"),
                                "com.example.Grow",
                                "package com.example; public record Grow<T>(Grow<T[]> next, T value) {}"),
                        cases(
                                "a type that grows through arrays and lists, in a response",
                                get,
                                "com.example.Root",
                                record("Root", "@Nullable Grow<String> grow"),
                                "com.example.Grow",
                                "package com.example; public record Grow<T>(Grow<java.util.List<T>[]> next) {}"))
                .flatMap(stream -> stream);
    }

    static Stream<Arguments> judged() {
        List<HttpVerb> both = List.of(HttpVerb.GET, HttpVerb.POST);
        return Stream.of(
                        cases(
                                "a member-level @JsonIgnoreProperties over a record the mapper still reads",
                                List.of(HttpVerb.POST),
                                "com.example.Root",
                                record("Root", "@JsonIgnoreProperties(\"at\") Item item"),
                                "com.example.Item",
                                ITEM),
                        cases(
                                "a member-level @JsonIgnoreProperties naming another member",
                                both,
                                "com.example.Root",
                                record("Root", "@JsonIgnoreProperties(\"other\") Bean item"),
                                "com.example.Bean",
                                BEAN),
                        cases(
                                "a wildcard argument over a type parameter",
                                both,
                                "com.example.Root",
                                record("Root", "@NotNull Box<Duration> box"),
                                "com.example.Box",
                                "package com.example; public record Box<T>(java.util.List<? extends T> items) {}"),
                        cases(
                                "an array argument over a type parameter",
                                both,
                                "com.example.Root",
                                record("Root", "@NotNull Box<Duration> box"),
                                "com.example.Box",
                                "package com.example; public record Box<T>(java.util.List<T[]> parts) {}"),
                        cases(
                                "an array map value over a type parameter",
                                both,
                                "com.example.Root",
                                record("Root", "@NotNull Box<Duration> box"),
                                "com.example.Box",
                                "package com.example; public record Box<T>(java.util.Map<String, T[]> byKey) {}"),
                        cases(
                                "a DTO argument inside an array",
                                both,
                                "com.example.Root",
                                record("Root", "@NotNull Box<Duration> box"),
                                "com.example.Box",
                                "package com.example; public record Box<T>(Wrap<T[]> wrapped) {}",
                                "com.example.Wrap",
                                "package com.example; public record Wrap<U>(U value) {}"),
                        cases(
                                "a refused argument of a type that grows through arrays",
                                both,
                                "com.example.Root",
                                record("Root", "@Nullable Grow<Duration> grow"),
                                "com.example.Grow",
                                "package com.example; public record Grow<T>(Grow<T[]> next, T value) {}"))
                .flatMap(stream -> stream);
    }

    // Jackson hides or replaces these members, so they are not judged.
    // Pins WEB-HANDLER-BODYTYPES-4, WEB-HANDLER-BODYTYPES-7, WEB-HANDLER-BODYTYPES-12.
    @ParameterizedTest(name = "{0} {1}")
    @MethodSource("hidden")
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("a member Jackson hides or replaces builds")
    void hiddenMemberBuilds(
            @NotNull String place,
            @NotNull HttpVerb verb,
            @NotNull Map<String, String> sources,
            @TempDir Path dir) {
        withRoute(sources, verb);

        assertThatCode(() -> BodyTypeFixtures.buildRoutes(dir, sources, PROBE, verb))
                .doesNotThrowAnyException();
    }

    // Pins WEB-HANDLER-BODYTYPES-3, WEB-HANDLER-BODYTYPES-4.
    @ParameterizedTest(name = "{0} {1}")
    @MethodSource("judged")
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("ERROR: a refused type the mapper reaches fails the build")
    void reachedTypeFailsTheBuild(
            @NotNull String place,
            @NotNull HttpVerb verb,
            @NotNull Map<String, String> sources,
            @TempDir Path dir) {
        withRoute(sources, verb);

        assertThatThrownBy(() -> BodyTypeFixtures.buildRoutes(dir, sources, PROBE, verb))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("java.time.Duration");
    }

    private static void withRoute(@NotNull Map<String, String> sources, @NotNull HttpVerb verb) {
        sources.put(
                PROBE,
                controller(
                        "ProbeController",
                        verb == HttpVerb.GET ? returningRoute("Root") : bodyRoute("Root")));
    }
}
