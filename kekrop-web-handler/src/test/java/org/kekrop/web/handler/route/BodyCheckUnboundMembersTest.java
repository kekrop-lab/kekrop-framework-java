package org.kekrop.web.handler.route;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.kekrop.web.handler.route.OutcomeFixtures.controller;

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
import org.kekrop.web.handler.route.DispatcherGeneratorTest.Harness;

/**
 * Task #1075: the body check judges the members of a plain class that the JSON mapper binds, and no others. Every
 * route answers what the real mapper put into the member, read through {@code peek()} (not an accessor name), so
 * each case shows what the mapper does next to what the check does.
 */
class BodyCheckUnboundMembersTest {

    private static final String CONTROLLER = "com.example.ProbeController";
    private static final String DTO = "com.example.Dto";

    /** A plain class {@code Dto} with a required {@code name} and the given {@code secret} declarations. */
    @NotNull
    private static String dto(@NotNull String annotation, @NotNull String declarations) {
        return """
        package com.example;
        import com.fasterxml.jackson.annotation.*;
        import org.jetbrains.annotations.NotNull;
        %s
        public class Dto {
            public @NotNull String name;
            %s
            public String peek() {
                return String.valueOf(secret);
            }
        }
        """
                .formatted(annotation, declarations);
    }

    // === a member the mapper does not bind
    // ==================================================================

    static Stream<Arguments> unbound() {
        return Stream.of(
                Arguments.of("a private field", dto("", "private @NotNull String secret;")),
                Arguments.of("a package-private field", dto("", "@NotNull String secret;")),
                Arguments.of(
                        "a public transient field",
                        dto("", "public transient @NotNull String secret;")),
                Arguments.of(
                        "a private field with only @JsonAlias",
                        dto("", "@JsonAlias(\"s\") private @NotNull String secret;")),
                Arguments.of(
                        "a private field with only @JsonInclude",
                        dto("", "@JsonInclude private @NotNull String secret;")),
                Arguments.of(
                        "a private field with a package-private getter",
                        dto(
                                "",
                                "private @NotNull String secret; "
                                        + "String getSecret() { return secret; }")),
                Arguments.of(
                        "a public field under @JsonAutoDetect(fieldVisibility = NONE)",
                        """
                        package com.example;
                        import com.fasterxml.jackson.annotation.*;
                        import org.jetbrains.annotations.NotNull;
                        @JsonAutoDetect(fieldVisibility = JsonAutoDetect.Visibility.NONE)
                        public class Dto {
                            private String name;
                            public @NotNull String secret;
                            public void setName(String name) {
                                this.name = name;
                            }
                            public String peek() {
                                return String.valueOf(secret);
                            }
                        }
                        """),
                Arguments.of(
                        "a member listed in a class-level @JsonIgnoreProperties",
                        dto("@JsonIgnoreProperties(\"secret\")", "public @NotNull String secret;")),
                Arguments.of(
                        "a listed member under allowGetters",
                        dto(
                                "@JsonIgnoreProperties(value = \"secret\", allowGetters = true)",
                                "public @NotNull String secret;")),
                Arguments.of(
                        "a public @JsonProperty(access = READ_ONLY) field",
                        dto(
                                "",
                                "@JsonProperty(access = JsonProperty.Access.READ_ONLY) "
                                        + "public @NotNull String secret;")),
                Arguments.of(
                        "a private @JsonProperty(access = READ_ONLY) field",
                        dto(
                                "",
                                "@JsonProperty(access = JsonProperty.Access.READ_ONLY) "
                                        + "private @NotNull String secret;")),
                Arguments.of(
                        "a transient field with a public getter",
                        dto(
                                "",
                                "private transient @NotNull String secret; "
                                        + "public String getSecret() { return secret; }")),
                Arguments.of(
                        "a record component with @JsonProperty(access = READ_ONLY)",
                        record("", "@JsonProperty(access = JsonProperty.Access.READ_ONLY) ")),
                Arguments.of(
                        "a record component listed in @JsonIgnoreProperties",
                        record("@JsonIgnoreProperties(\"secret\")", "")));
    }

    /** A record {@code Dto} whose {@code secret} component carries the annotation. */
    @NotNull
    private static String record(@NotNull String onClass, @NotNull String onSecret) {
        return """
        package com.example;
        import com.fasterxml.jackson.annotation.*;
        import org.jetbrains.annotations.NotNull;
        %s
        public record Dto(@NotNull String name, %s@NotNull String secret) {
            public String peek() {
                return String.valueOf(secret);
            }
        }
        """
                .formatted(onClass, onSecret);
    }

    // Pins WEB-HANDLER-BODYVALIDATION-2, WEB-HANDLER-BODYVALIDATION-8,
    // WEB-HANDLER-BODYVALIDATION-9.
    @ParameterizedTest(name = "{0}")
    @MethodSource("unbound")
    @DisplayName("a body without a member the mapper does not bind is accepted")
    void unboundMemberIsNotRequired(
            @NotNull String place, @NotNull String source, @TempDir Path dir) throws Exception {
        Route route = route(dir, "Dto", "body.peek()", DTO, source);

        Harness.CapturedResponse sent = route.post("{\"name\":\"a\",\"secret\":\"x\"}");
        Harness.CapturedResponse absent = route.post("{\"name\":\"a\"}");

        assertThat(text(sent)).as("the real mapper drops the member").isEqualTo("\"null\"");
        assertThat(absent.status).as(text(absent)).isEqualTo(200);
    }

    // Pins WEB-HANDLER-BODYVALIDATION-9.
    @Test
    @DisplayName(
            "a value of another JSON type, or an incomplete object, for a member the mapper drops is accepted")
    void unboundMemberIsNotTypeCheckedNorEntered(@TempDir Path dir) throws Exception {
        Route route =
                route(
                        dir,
                        "Dto",
                        "body.peek()",
                        DTO,
                        dto("", "private @NotNull String secret; private Inner inner;"),
                        "com.example.Inner",
                        "package com.example; public class Inner { "
                                + "public @org.jetbrains.annotations.NotNull String id; }");

        Harness.CapturedResponse response =
                route.post("{\"name\":\"a\",\"secret\":5,\"inner\":{}}");

        assertThat(response.status).as(text(response)).isEqualTo(200);
    }

    // Pins WEB-HANDLER-BODYVALIDATION-9, WEB-HANDLER-BODYVALIDATION-2.
    @Test
    @DisplayName("an empty body reports the bound required member alone")
    void onlyTheBoundMemberIsReportedMissing(@TempDir Path dir) throws Exception {
        Route route =
                route(dir, "Dto", "body.peek()", DTO, dto("", "private @NotNull String secret;"));

        Harness.CapturedResponse response = route.post("{}");

        assertEntries(response, tuple("REQUIRED", "name"));
    }

    // Pins WEB-HANDLER-BODYVALIDATION-9.
    @Test
    @DisplayName("an unbound member of a nested DTO and of a list element is not required")
    void unboundMemberBelowTheRootIsNotRequired(@TempDir Path dir) throws Exception {
        Route route =
                route(
                        dir,
                        "Outer",
                        "\"ok\"",
                        "com.example.Outer",
                        "package com.example; import org.jetbrains.annotations.NotNull; "
                                + "public class Outer { public @NotNull Dto item; "
                                + "public java.util.@NotNull List<Dto> items; }",
                        DTO,
                        dto("", "private @NotNull String secret;"));

        Harness.CapturedResponse response =
                route.post("{\"item\":{\"name\":\"a\"},\"items\":[{\"name\":\"b\"}]}");

        assertThat(response.status).as(text(response)).isEqualTo(200);
    }

    // Pins WEB-HANDLER-BODYVALIDATION-9.
    @Test
    @DisplayName("an unbound member of an element of a root List body is not required")
    void unboundMemberOfARootListElementIsNotRequired(@TempDir Path dir) throws Exception {
        Route route =
                route(
                        dir,
                        "java.util.List<Dto>",
                        "\"ok\"",
                        DTO,
                        dto("", "private @NotNull String secret;"));

        Harness.CapturedResponse response = route.post("[{\"name\":\"a\"}]");

        assertThat(response.status).as(text(response)).isEqualTo(200);
    }

    // Pins WEB-HANDLER-STRICTBODY-2.
    @Test
    @DisplayName("a strict body reports the name of a member the mapper does not bind as unknown")
    void strictBodyReportsAnUnboundMemberAsUnknown(@TempDir Path dir) throws Exception {
        Route route =
                route(
                        dir,
                        "Dto",
                        "body.peek()",
                        DTO,
                        dto("@org.kekrop.web.StrictBody", "private @NotNull String secret;"));

        Harness.CapturedResponse response = route.post("{\"name\":\"a\",\"secret\":\"x\"}");

        assertEntries(response, tuple("UNKNOWN_MEMBER", "secret"));
    }

    // === a member the mapper binds keeps its check
    // ==========================================================

    static Stream<Arguments> bound() {
        String text = "private @NotNull String secret; ";
        String setter = "public void setSecret(String secret) { this.secret = secret; }";
        return Stream.of(
                Arguments.of("a public setter only", "\"x\"", dto("", text + setter)),
                Arguments.of(
                        "a private setter only",
                        "\"x\"",
                        dto("", text + setter.replace("public", "private"))),
                Arguments.of(
                        "a public getter only",
                        "\"x\"",
                        dto("", text + "public String getSecret() { return secret; }")),
                Arguments.of(
                        "a public is-getter only",
                        "true",
                        dto(
                                "",
                                "private boolean secret; "
                                        + "public boolean isSecret() { return secret; }")),
                Arguments.of("@JsonProperty", "\"x\"", dto("", "@JsonProperty " + text)),
                Arguments.of("@JsonSetter", "\"x\"", dto("", "@JsonSetter " + text)),
                Arguments.of("@JsonFormat", "\"x\"", dto("", "@JsonFormat " + text)),
                Arguments.of("@JsonMerge", "\"x\"", dto("", "@JsonMerge " + text)),
                Arguments.of(
                        "a method of another name with @JsonProperty",
                        "\"x\"",
                        dto(
                                "",
                                text
                                        + "@JsonProperty(\"secret\") "
                                        + "void take(String value) { this.secret = value; }")),
                Arguments.of(
                        "a public final field",
                        "\"x\"",
                        dto("", "public final @NotNull String secret = null;")),
                Arguments.of(
                        "@JsonAutoDetect(fieldVisibility = ANY)",
                        "\"x\"",
                        dto(
                                "@JsonAutoDetect(fieldVisibility = JsonAutoDetect.Visibility.ANY)",
                                text)),
                Arguments.of(
                        "@JsonProperty(access = WRITE_ONLY)",
                        "\"x\"",
                        dto("", "@JsonProperty(access = JsonProperty.Access.WRITE_ONLY) " + text)),
                Arguments.of(
                        "a listed member under allowSetters",
                        "\"x\"",
                        dto(
                                "@JsonIgnoreProperties(value = \"secret\", allowSetters = true)",
                                "public @NotNull String secret;")),
                Arguments.of(
                        "a constructor with @JsonProperty parameters",
                        "\"x\"",
                        constructed(
                                "",
                                "@JsonProperty(\"name\") String name, "
                                        + "@JsonProperty(\"secret\") String secret")),
                Arguments.of(
                        "a @ConstructorProperties constructor",
                        "\"x\"",
                        constructed(
                                "@java.beans.ConstructorProperties({\"name\", \"secret\"})",
                                "String name, String secret")));
    }

    /** A {@code Dto} whose two private members are bound through its constructor alone. */
    @NotNull
    private static String constructed(@NotNull String annotation, @NotNull String parameters) {
        return """
        package com.example;
        import com.fasterxml.jackson.annotation.*;
        import org.jetbrains.annotations.NotNull;
        public class Dto {
            private final @NotNull String name;
            private final @NotNull String secret;
            %s
            public Dto(%s) {
                this.name = name;
                this.secret = secret;
            }
            public String peek() {
                return secret;
            }
        }
        """
                .formatted(annotation, parameters);
    }

    // Guard: WEB-HANDLER-BODYVALIDATION-2, WEB-HANDLER-BODYVALIDATION-8.
    @ParameterizedTest(name = "{0}")
    @MethodSource("bound")
    @DisplayName("guard: a member the mapper binds stays required")
    void boundMemberStaysRequired(
            @NotNull String place, @NotNull String value, @NotNull String source, @TempDir Path dir)
            throws Exception {
        Route route = route(dir, "Dto", "body.peek()", DTO, source);

        Harness.CapturedResponse sent = route.post("{\"name\":\"a\",\"secret\":" + value + "}");
        Harness.CapturedResponse absent = route.post("{\"name\":\"a\"}");

        assertThat(text(sent))
                .as("the real mapper binds the member")
                .isEqualTo("\"" + value.replace("\"", "") + "\"");
        assertEntries(absent, tuple("REQUIRED", "secret"));
    }

    // Guard: WEB-HANDLER-BODYVALIDATION-2.
    @Test
    @DisplayName("guard: a member bound by a setter of another type stays required")
    void memberBoundByASetterOfAnotherTypeStaysRequired(@TempDir Path dir) throws Exception {
        Route route =
                route(
                        dir,
                        "Dto",
                        "body.peek()",
                        DTO,
                        dto(
                                "",
                                "private @NotNull String secret; "
                                        + "public void setSecret(Integer secret) { "
                                        + "this.secret = \"i\" + secret; }"));

        Harness.CapturedResponse absent = route.post("{\"name\":\"a\"}");

        assertEntries(absent, tuple("REQUIRED", "secret"));
    }

    // Guard: WEB-HANDLER-BODYVALIDATION-2.
    @Test
    @DisplayName("guard: a member bound by an inherited setter stays required")
    void memberBoundByAnInheritedSetterStaysRequired(@TempDir Path dir) throws Exception {
        Route route =
                route(
                        dir,
                        "Dto",
                        "body.seen",
                        DTO,
                        "package com.example; public class Dto extends Base { "
                                + "public @org.jetbrains.annotations.NotNull String name; "
                                + "private @org.jetbrains.annotations.NotNull String secret; }",
                        "com.example.Base",
                        "package com.example; public class Base { public transient String seen; "
                                + "public void setSecret(String value) { this.seen = value; } }");

        Harness.CapturedResponse sent = route.post("{\"name\":\"a\",\"secret\":\"x\"}");
        Harness.CapturedResponse absent = route.post("{\"name\":\"a\"}");

        assertThat(text(sent)).as("the real mapper calls the setter").isEqualTo("\"x\"");
        assertEntries(absent, tuple("REQUIRED", "secret"));
    }

    // Pins WEB-HANDLER-BODYVALIDATION-12.
    @Test
    @DisplayName("a member read through a setter of another type is not type-checked")
    void memberBoundByASetterOfAnotherTypeIsNotTypeChecked(@TempDir Path dir) throws Exception {
        Route route =
                route(
                        dir,
                        "Dto",
                        "body.peek()",
                        DTO,
                        dto(
                                "",
                                "private @NotNull String secret; "
                                        + "public void setSecret(Integer secret) { "
                                        + "this.secret = \"i\" + secret; }"));

        Harness.CapturedResponse sent = route.post("{\"name\":\"a\",\"secret\":5}");

        assertThat(sent.status).as(text(sent)).isEqualTo(200);
        assertThat(text(sent)).as("the real mapper calls the setter").isEqualTo("\"i5\"");
    }

    // Pins WEB-HANDLER-BODYVALIDATION-8.
    @Test
    @DisplayName("a member whose inherited setter is @JsonIgnore is not required")
    void memberWithAnIgnoredInheritedSetterIsNotRequired(@TempDir Path dir) throws Exception {
        Route route =
                route(
                        dir,
                        "Dto",
                        "\"ok\"",
                        DTO,
                        "package com.example; public class Dto extends Base { "
                                + "public @org.jetbrains.annotations.NotNull String name; "
                                + "private @org.jetbrains.annotations.NotNull String secret; }",
                        "com.example.Base",
                        "package com.example; public class Base { "
                                + "@com.fasterxml.jackson.annotation.JsonIgnore "
                                + "public void setSecret(String value) {} }");

        Harness.CapturedResponse response = route.post("{\"name\":\"a\"}");

        assertThat(response.status).as(text(response)).isEqualTo(200);
    }

    // Guard: WEB-HANDLER-BODYVALIDATION-2.
    @Test
    @DisplayName("guard: a member a bundled annotation may bind stays required")
    void memberWithABundledAnnotationStaysRequired(@TempDir Path dir) throws Exception {
        Route route =
                route(
                        dir,
                        "Dto",
                        "\"ok\"",
                        DTO,
                        dto("", "@Kept private @NotNull String secret;"),
                        "com.example.Kept",
                        "package com.example; "
                                + "@java.lang.annotation.Retention("
                                + "java.lang.annotation.RetentionPolicy.RUNTIME) "
                                + "@com.fasterxml.jackson.annotation.JacksonAnnotationsInside "
                                + "@com.fasterxml.jackson.annotation.JsonProperty "
                                + "public @interface Kept {}");

        Harness.CapturedResponse response = route.post("{\"name\":\"a\"}");

        assertEntries(response, tuple("REQUIRED", "secret"));
    }

    // Guard: WEB-HANDLER-BODYVALIDATION-2.
    @Test
    @DisplayName("guard: a member an unknown superclass may bind stays required")
    void memberOfAClassWithAnUnknownSuperclassStaysRequired(@TempDir Path dir) throws Exception {
        Route route =
                route(
                        dir,
                        "Dto",
                        "\"ok\"",
                        DTO,
                        dto("", "private @NotNull String secret;")
                                .replace(
                                        "public class Dto {",
                                        "public class Dto extends java.util.Observable {"));

        Harness.CapturedResponse response = route.post("{\"name\":\"a\"}");

        assertEntries(response, tuple("REQUIRED", "secret"));
    }

    // Guard: WEB-HANDLER-STRICTBODY-2.
    @Test
    @DisplayName("guard: a strict body accepts the name of a constructor-bound private member")
    void strictBodyAcceptsAConstructorBoundMember(@TempDir Path dir) throws Exception {
        String source =
                constructed(
                                "",
                                "@JsonProperty(\"name\") String name, "
                                        + "@JsonProperty(\"secret\") String secret")
                        .replace("public class", "@org.kekrop.web.StrictBody public class");
        Route route = route(dir, "Dto", "body.peek()", DTO, source);

        Harness.CapturedResponse response = route.post("{\"name\":\"a\",\"secret\":\"x\"}");

        assertThat(response.status).as(text(response)).isEqualTo(200);
    }

    // Guard: WEB-HANDLER-BODYVALIDATION-2.
    @Test
    @DisplayName("guard: every component of a record stays required")
    void recordComponentStaysRequired(@TempDir Path dir) throws Exception {
        Route route =
                route(
                        dir,
                        "Dto",
                        "body.secret()",
                        DTO,
                        BodyTypeFixtures.record(
                                "Dto", "@NotNull String name, @NotNull String secret"));

        Harness.CapturedResponse response = route.post("{\"name\":\"a\"}");

        assertEntries(response, tuple("REQUIRED", "secret"));
    }

    // === methods named like the field, constructors and inherited accessors
    // =================

    static Stream<Arguments> named() {
        String text = "private @NotNull String secret; ";
        String read = "public String secret() { return secret; }";
        String take = "public void secret(String value) { this.secret = value; }";
        return Stream.of(
                Arguments.of(
                        "a fluent @JsonProperty getter",
                        "secret",
                        dto("", text + "@JsonProperty " + read)),
                Arguments.of(
                        "a fluent @JsonProperty setter",
                        "secret",
                        dto("", text + "@JsonProperty " + take)),
                Arguments.of(
                        "a fluent @JsonSetter", "secret", dto("", text + "@JsonSetter " + take)),
                Arguments.of(
                        "a fluent @JsonGetter", "secret", dto("", text + "@JsonGetter " + read)),
                Arguments.of(
                        "a fluent getter that renames",
                        "x",
                        dto("", text + "@JsonProperty(\"x\") " + read)),
                Arguments.of(
                        "a fluent setter that renames",
                        "x",
                        dto("", text + "@JsonSetter(\"x\") " + take)));
    }

    // Pins WEB-HANDLER-BODYVALIDATION-2, WEB-HANDLER-STRICTBODY-2.
    @ParameterizedTest(name = "{0}")
    @MethodSource("named")
    @DisplayName("a member bound by a method named like it is required and known to a strict body")
    void memberBoundByAMethodNamedLikeIt(
            @NotNull String place, @NotNull String json, @NotNull String source, @TempDir Path dir)
            throws Exception {
        Route route = route(dir, "Dto", "body.peek()", DTO, strict(source));

        Harness.CapturedResponse sent = route.post("{\"name\":\"a\",\"" + json + "\":\"x\"}");
        Harness.CapturedResponse absent = route.post("{\"name\":\"a\"}");

        assertThat(sent.status).as(text(sent)).isEqualTo(200);
        assertThat(text(sent)).as("the real mapper binds the member").isEqualTo("\"x\"");
        assertEntries(absent, tuple("REQUIRED", "secret"));
    }

    // Pins WEB-HANDLER-BODYVALIDATION-12.
    @Test
    @DisplayName("a member read through a fluent setter of another type is not type-checked")
    void memberBoundByAFluentSetterOfAnotherTypeIsNotTypeChecked(@TempDir Path dir)
            throws Exception {
        Route route =
                route(
                        dir,
                        "Dto",
                        "body.peek()",
                        DTO,
                        dto(
                                "",
                                "private @NotNull String secret; "
                                        + "@JsonProperty public void secret(Integer value) { "
                                        + "this.secret = \"i\" + value; }"));

        Harness.CapturedResponse sent = route.post("{\"name\":\"a\",\"secret\":5}");

        assertThat(sent.status).as(text(sent)).isEqualTo(200);
        assertThat(text(sent)).as("the real mapper calls the setter").isEqualTo("\"i5\"");
    }

    // Guard: WEB-HANDLER-BODYVALIDATION-2.
    @Test
    @DisplayName("guard: a member bound by a method an interface annotates stays required")
    void memberNamedByAnInterfaceMethodStaysRequired(@TempDir Path dir) throws Exception {
        Route route =
                route(
                        dir,
                        "Dto",
                        "body.peek()",
                        DTO,
                        dto(
                                        "",
                                        "private @NotNull String secret; "
                                                + "public String secret() { return secret; }")
                                .replace("public class Dto", "public class Dto implements Secret"),
                        "com.example.Secret",
                        "package com.example; public interface Secret { "
                                + "@com.fasterxml.jackson.annotation.JsonProperty "
                                + "String secret(); }");

        Harness.CapturedResponse sent = route.post("{\"name\":\"a\",\"secret\":\"x\"}");
        Harness.CapturedResponse absent = route.post("{\"name\":\"a\"}");

        assertThat(text(sent)).as("the real mapper binds the member").isEqualTo("\"x\"");
        assertEntries(absent, tuple("REQUIRED", "secret"));
    }

    // Guard: WEB-HANDLER-BODYVALIDATION-2.
    @Test
    @DisplayName("guard: a member bound by an inherited fluent setter stays required")
    void memberNamedByAnInheritedMethodStaysRequired(@TempDir Path dir) throws Exception {
        Route route =
                route(
                        dir,
                        "Dto",
                        "body.seen",
                        DTO,
                        "package com.example; public class Dto extends Base { "
                                + "public @org.jetbrains.annotations.NotNull String name; "
                                + "private @org.jetbrains.annotations.NotNull String secret; }",
                        "com.example.Base",
                        "package com.example; public class Base { public transient String seen; "
                                + "@com.fasterxml.jackson.annotation.JsonProperty "
                                + "public void secret(String value) { this.seen = value; } }");

        Harness.CapturedResponse sent = route.post("{\"name\":\"a\",\"secret\":\"x\"}");
        Harness.CapturedResponse absent = route.post("{\"name\":\"a\"}");

        assertThat(text(sent)).as("the real mapper calls the setter").isEqualTo("\"x\"");
        assertEntries(absent, tuple("REQUIRED", "secret"));
    }

    // Guard: WEB-HANDLER-BODYVALIDATION-2.
    @Test
    @DisplayName("guard: @JsonAutoDetect on a superclass binds a private member")
    void memberMadeVisibleByASuperclassStaysRequired(@TempDir Path dir) throws Exception {
        Route route =
                route(
                        dir,
                        "Dto",
                        "body.peek()",
                        DTO,
                        dto("", "private @NotNull String secret;")
                                .replace("public class Dto", "public class Dto extends Base"),
                        "com.example.Base",
                        "package com.example; "
                                + "@com.fasterxml.jackson.annotation.JsonAutoDetect("
                                + "fieldVisibility = com.fasterxml.jackson.annotation."
                                + "JsonAutoDetect.Visibility.ANY) public class Base {}");

        Harness.CapturedResponse sent = route.post("{\"name\":\"a\",\"secret\":\"x\"}");
        Harness.CapturedResponse absent = route.post("{\"name\":\"a\"}");

        assertThat(text(sent)).as("the real mapper binds the member").isEqualTo("\"x\"");
        assertEntries(absent, tuple("REQUIRED", "secret"));
    }

    // Pins WEB-HANDLER-BODYVALIDATION-2, WEB-HANDLER-STRICTBODY-2.
    @Test
    @DisplayName("a member a constructor binds through a supertype is required and known")
    void memberBoundThroughASupertypeParameter(@TempDir Path dir) throws Exception {
        Route route =
                route(
                        dir,
                        "Dto",
                        "body.peek()",
                        DTO,
                        strict(
                                converting(
                                        "",
                                        "java.util.List<String>",
                                        "@JsonProperty(\"name\") String name, "
                                                + "@JsonProperty(\"secret\") "
                                                + "java.util.Collection<String> secret",
                                        "java.util.List.copyOf(secret)")));

        Harness.CapturedResponse sent = route.post("{\"name\":\"a\",\"secret\":[\"x\"]}");
        Harness.CapturedResponse absent = route.post("{\"name\":\"a\"}");

        assertThat(sent.status).as(text(sent)).isEqualTo(200);
        assertThat(text(sent)).isEqualTo("\"[x]\"");
        assertEntries(absent, tuple("REQUIRED", "secret"));
    }

    // Pins WEB-HANDLER-BODYVALIDATION-9.
    @ParameterizedTest(name = "{0}")
    @MethodSource("converters")
    @DisplayName("a member a constructor converts from another type is not type-checked")
    void memberConvertedByAConstructorIsNotTypeChecked(
            @NotNull String place,
            @NotNull String annotation,
            @NotNull String parameters,
            @TempDir Path dir)
            throws Exception {
        Route route =
                route(
                        dir,
                        "Dto",
                        "body.peek()",
                        DTO,
                        converting(
                                annotation,
                                "Integer",
                                parameters,
                                "Integer.valueOf(secret.substring(1))"));

        Harness.CapturedResponse sent = route.post("{\"name\":\"a\",\"secret\":\"#5\"}");

        assertThat(sent.status).as(text(sent)).isEqualTo(200);
        assertThat(text(sent)).as("the real mapper calls the constructor").isEqualTo("\"5\"");
    }

    static Stream<Arguments> converters() {
        return Stream.of(
                Arguments.of(
                        "@JsonProperty parameters",
                        "",
                        "@JsonProperty(\"name\") Object name, "
                                + "@JsonProperty(\"secret\") String secret"),
                Arguments.of(
                        "@ConstructorProperties",
                        "@java.beans.ConstructorProperties({\"name\", \"secret\"})",
                        "String name, String secret"));
    }

    // Guard: WEB-HANDLER-BODYVALIDATION-2, WEB-HANDLER-CONSTRUCTORS-3. The class has a constructor
    // with
    // parameters that names none and no fully named one, so every member is bound, in doubt.
    @Test
    @DisplayName("guard: an unnamed constructor with parameters leaves every member bound")
    void memberBesideAParameterisedConstructorStaysRequired(@TempDir Path dir) throws Exception {
        Route route =
                route(
                        dir,
                        "Dto",
                        "body.peek()",
                        DTO,
                        dto(
                                "",
                                "private @NotNull String secret; public Dto() {} "
                                        + "public Dto(int count) {}"));

        Harness.CapturedResponse response = route.post("{\"name\":\"a\"}");

        assertEntries(response, tuple("REQUIRED", "secret"));
    }

    // Guard: WEB-HANDLER-BODYVALIDATION-12.
    @Test
    @DisplayName("guard: a constructor of another type leaves the type check of public members on")
    void publicMemberBesideAConstructorStaysTypeChecked(@TempDir Path dir) throws Exception {
        Route route =
                route(
                        dir,
                        "Dto",
                        "body.peek()",
                        DTO,
                        dto(
                                "",
                                "public @NotNull String secret; public Dto() {} "
                                        + "public Dto(int count) {}"));

        Harness.CapturedResponse response = route.post("{\"name\":\"a\",\"secret\":5}");

        assertEntries(response, tuple("INVALID_VALUE", "secret"));
    }

    /** The source with its class {@code Dto} made a strict body. */
    @NotNull
    private static String strict(@NotNull String source) {
        return source.replace("public class Dto", "@org.kekrop.web.StrictBody public class Dto");
    }

    /** A {@code Dto} whose private {@code secret} its constructor builds from another type. */
    @NotNull
    private static String converting(
            @NotNull String annotation,
            @NotNull String type,
            @NotNull String parameters,
            @NotNull String value) {
        return """
        package com.example;
        import com.fasterxml.jackson.annotation.*;
        import org.jetbrains.annotations.NotNull;
        public class Dto {
            private final @NotNull Object name;
            private final @NotNull %s secret;
            %s
            public Dto(%s) {
                this.name = name;
                this.secret = %s;
            }
            public String peek() {
                return String.valueOf(secret);
            }
        }
        """
                .formatted(type, annotation, parameters, value);
    }

    // === the check of ordinary shapes beside constructors
    // ======================================================

    static Stream<Arguments> constructors() {
        String full =
                "public Dto(@JsonProperty(\"name\") String name, "
                        + "@JsonProperty(\"address\") Address address, "
                        + "@JsonProperty(\"items\") java.util.List<Address> items, "
                        + "@JsonProperty(\"level\") Level level, "
                        + "@JsonProperty(\"count\") int count) { this.name = name; "
                        + "this.address = address; this.items = items; this.level = level; "
                        + "this.count = count; }";
        return Stream.of(
                Arguments.of("a constructor without parameters", ""),
                Arguments.of(
                        "a convenience constructor beside it",
                        "public Dto() {} public Dto(String name) { this.name = name; }"),
                Arguments.of("one full constructor", full));
    }

    // Guard: WEB-HANDLER-BODYVALIDATION-3, WEB-HANDLER-BODYVALIDATION-11,
    // WEB-HANDLER-BODYVALIDATION-12.
    @ParameterizedTest(name = "{0}")
    @MethodSource("constructors")
    @DisplayName("getter-only members are checked and entered whatever constructors the class has")
    void getterOnlyMembersAreChecked(
            @NotNull String place, @NotNull String constructors, @TempDir Path dir)
            throws Exception {
        Route route =
                route(
                        dir,
                        "Dto",
                        "\"ok\"",
                        DTO,
                        """
                        package com.example;
                        import com.fasterxml.jackson.annotation.*;
                        import org.jetbrains.annotations.NotNull;
                        public class Dto {
                            private @NotNull String name;
                            private @NotNull Address address;
                            private @NotNull java.util.List<Address> items;
                            private @NotNull Level level;
                            private int count;
                            %s
                            public String getName() { return name; }
                            public Address getAddress() { return address; }
                            public java.util.List<Address> getItems() { return items; }
                            public Level getLevel() { return level; }
                            public int getCount() { return count; }
                        }
                        """
                                .formatted(constructors),
                        "com.example.Address",
                        "package com.example; public class Address { "
                                + "public @org.jetbrains.annotations.NotNull String city; }",
                        "com.example.Level",
                        "package com.example; public enum Level { LOW, HIGH }");

        Harness.CapturedResponse missing =
                route.post(
                        "{\"name\":\"a\",\"address\":{},\"items\":[{}],"
                                + "\"level\":\"NOPE\",\"count\":\"x\"}");
        Harness.CapturedResponse shapes =
                route.post(
                        "{\"name\":\"a\",\"address\":5,\"items\":5,"
                                + "\"level\":\"LOW\",\"count\":1}");

        assertEntries(
                missing,
                tuple("REQUIRED", "address.city"),
                tuple("REQUIRED", "items.0.city"),
                tuple("UNKNOWN_VALUE", "level"),
                tuple("INVALID_VALUE", "count"));
        assertEntries(shapes, tuple("INVALID_VALUE", "address"), tuple("INVALID_VALUE", "items"));
    }

    // Guard: WEB-HANDLER-BODYVALIDATION-12.
    @Test
    @DisplayName("a primitive parameter of a boxed member leaves its type check on")
    void primitiveParameterOfABoxedMemberKeepsTheTypeCheck(@TempDir Path dir) throws Exception {
        Route route =
                route(
                        dir,
                        "Dto",
                        "body.peek()",
                        DTO,
                        converting(
                                "",
                                "Integer",
                                "@JsonProperty(\"name\") Object name, "
                                        + "@JsonProperty(\"secret\") int secret",
                                "secret"));

        Harness.CapturedResponse response = route.post("{\"name\":\"a\",\"secret\":\"x\"}");

        assertEntries(response, tuple("INVALID_VALUE", "secret"));
    }

    // === harness
    // ============================================================================================

    /** The {@code POST /probe} route over {@code bodyType} that returns {@code expression}. */
    @NotNull
    private static Route route(
            @NotNull Path dir,
            @NotNull String bodyType,
            @NotNull String expression,
            @NotNull String... qNamesAndSources)
            throws Exception {
        Map<String, String> sources = new LinkedHashMap<>();
        for (int i = 0; i < qNamesAndSources.length; i += 2) {
            sources.put(qNamesAndSources[i], qNamesAndSources[i + 1]);
        }
        sources.put(
                CONTROLLER,
                controller(
                        "ProbeController",
                        "    @Post(\"/probe\")\n"
                                + "    public static @NotNull String probe(@Body @NotNull "
                                + bodyType
                                + " body) {\n"
                                + "        return "
                                + expression
                                + ";\n    }\n"));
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
                .containsExactly(expected);
    }
}
