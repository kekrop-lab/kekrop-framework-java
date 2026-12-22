package org.kekrop.web.handler.route;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.tuple;
import static org.kekrop.web.handler.route.BodyTypeFixtures.record;
import static org.kekrop.web.handler.route.BodyTypeFixtures.sources;
import static org.kekrop.web.handler.route.OutcomeFixtures.controller;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.web.handler.route.DispatcherGeneratorTest.Harness;

/**
 * Task #1070: the generated body check never takes a JDK class for a DTO; bodies are posted through the real
 * runtime against the generated, verified dispatcher.
 */
class BodyTypeJdkValueBindingTest {

    private static final String CONTROLLER = "com.example.ValueController";
    private static final String ID = "123e4567-e89b-12d3-a456-426614174000";

    private static final String VALID =
            "{\"id\":\""
                    + ID
                    + "\",\"link\":\"https://example.org/a\",\"locale\":\"fr_FR\",\"currency\":\"EUR\","
                    + "\"since\":\"2020-01-02T03:04:05Z\"}";

    // Pins WEB-HANDLER-BODYTYPES-8, WEB-CORE-JSON-26.
    @Test
    @DisplayName(
            "a UUID, URI, Locale, Currency and Date member reach the route with the values bound")
    void jdkValueMembersBind(@TempDir Path dir) throws Exception {
        Route route = route(dir);

        Harness.CapturedResponse response = route.post("/values", VALID);

        assertThat(response.status).as(text(response)).isEqualTo(200);
        assertThat(text(response))
                .isEqualTo("\"" + ID + "|https://example.org/a|fr_FR|EUR|1577934245000\"");
    }

    // Pins WEB-HANDLER-BODYTYPES-8.
    @Test
    @DisplayName(
            "a missing or null non-@Nullable UUID and Currency member stays REQUIRED, also before a bad value")
    void presenceRuleStays(@TempDir Path dir) throws Exception {
        Route route = route(dir);

        Harness.CapturedResponse response =
                route.post(
                        "/values", "{\"id\":\"abc\",\"link\":null,\"locale\":\"fr\",\"since\":0}");

        assertThat(entries(response))
                .extracting(e -> e.get("code"), e -> e.get("field"))
                .containsExactly(tuple("REQUIRED", "link"), tuple("REQUIRED", "currency"));
    }

    // Pins WEB-HANDLER-BODYTYPES-8.
    @Test
    @DisplayName(
            "List elements and a variant member of a JDK class bind, and a null List element is a violation")
    void listElementsAndVariantMembersBind(@TempDir Path dir) throws Exception {
        Route route = route(dir);

        Harness.CapturedResponse list = route.post("/list", "{\"ids\":[\"" + ID + "\"]}");
        Harness.CapturedResponse nullElement = route.post("/list", "{\"ids\":[null]}");
        Harness.CapturedResponse variant =
                route.post("/op", "{\"type\":\"pick\",\"id\":\"" + ID + "\"}");

        assertThat(list.status).as(text(list)).isEqualTo(200);
        assertThat(entries(nullElement)).extracting(e -> e.get("field")).containsExactly("ids.0");
        assertThat(variant.status).as(text(variant)).isEqualTo(200);
    }

    // Pins WEB-HANDLER-BODYTYPES-8.
    @Test
    @DisplayName(
            "another JDK class that is no DTO (Pattern, Charset, TimeZone) binds as the mapper binds it")
    void otherJdkClassesBind(@TempDir Path dir) throws Exception {
        Route route = route(dir);

        Harness.CapturedResponse response =
                route.post(
                        "/others", "{\"pattern\":\"a+\",\"charset\":\"UTF-8\",\"zone\":\"UTC\"}");

        assertThat(response.status).as(text(response)).isEqualTo(200);
        assertThat(text(response)).isEqualTo("\"a+|UTF-8|UTC\"");
    }

    // Pins WEB-HANDLER-BODYTYPES-8.
    @Test
    @DisplayName("a body type that is itself a JDK class is not checked")
    void jdkBodyTypeIsNotChecked(@TempDir Path dir) throws Exception {
        Route route = route(dir);

        Harness.CapturedResponse valid = route.post("/id", "\"" + ID + "\"");
        Harness.CapturedResponse object = route.post("/id", "{}");

        assertThat(valid.status).as(text(valid)).isEqualTo(200);
        assertMalformed(object, "{}");
    }

    // Pins WEB-HANDLER-BODYTYPES-9, WEB-CORE-JSON-26.
    @ParameterizedTest(name = "{0} = {1}")
    @CsvSource(
            delimiter = '|',
            value = {
                "id|\"abc\"",
                "id|\"\"",
                "id|\"  \"",
                "id|{}",
                "link|\"::\"",
                "link|{}",
                "locale|{}",
                "currency|\"abc\"",
                "currency|\"eur\"",
                "currency|\"  \"",
                "currency|{}",
                "since|\"abc\"",
                "since|\"  \"",
                "since|{}"
            })
    @DisplayName("a value that does not bind to a JDK value type answers 400 MALFORMED_REQUEST")
    void malformedValueIsBadRequest(
            @NotNull String member, @NotNull String value, @TempDir Path dir) throws Exception {
        Route route = route(dir);
        String body =
                VALID.replaceFirst("\"" + member + "\":\"[^\"]*\"", "\"" + member + "\":" + value);

        Harness.CapturedResponse response = route.post("/values", body);

        assertMalformed(response, body);
    }

    // Pins WEB-HANDLER-BODYTYPES-9.
    @Test
    @DisplayName(
            "an interceptor's body with a value that does not bind answers 400, a valid one reaches the route")
    void interceptorBodyFollowsTheSameRule(@TempDir Path dir) throws Exception {
        Route route = route(dir, "com.example.TrackedController");

        Harness.CapturedResponse valid = route.post("/tracked", "{\"id\":\"" + ID + "\"}");
        Harness.CapturedResponse bad = route.post("/tracked", "{\"id\":\"abc\"}");

        assertThat(valid.status).as(text(valid)).isEqualTo(200);
        assertMalformed(bad, "abc");
    }

    // Pins WEB-HANDLER-BODYTYPES-8.
    @Test
    @DisplayName("a @StrictBody record with a UUID member builds and binds it")
    void strictBodyDoesNotFailOnAJdkMember(@TempDir Path dir) {
        Map<String, String> sources =
                sources("com.example.Strict", record("Strict", "@NotNull UUID id"));
        sources.put(
                "com.example.Strict",
                sources.get("com.example.Strict")
                        .replace("public record", "@StrictBody public record"));
        sources.put(CONTROLLER, controller("ValueController", post("strict", "Strict", "\"ok\"")));

        assertThatCode(
                        () -> {
                            Route route = build(dir, sources, CONTROLLER);
                            Harness.CapturedResponse response =
                                    route.post("/strict", "{\"id\":\"" + ID + "\"}");
                            assertThat(response.status).as(text(response)).isEqualTo(200);
                        })
                .doesNotThrowAnyException();
    }

    private static void assertMalformed(
            @NotNull Harness.CapturedResponse response, @NotNull String sent) throws Exception {
        assertThat(response.status).as("%s -> %s", sent, text(response)).isEqualTo(400);
        assertThat(DispatcherGeneratorTest.bodyOf(response).get("code"))
                .isEqualTo("MALFORMED_REQUEST");
    }

    @NotNull
    private static String text(@NotNull Harness.CapturedResponse response) {
        return new String(response.body, StandardCharsets.UTF_8);
    }

    @SuppressWarnings("unchecked")
    @NotNull
    private static List<Map<String, Object>> entries(@NotNull Harness.CapturedResponse response)
            throws Exception {
        assertThat(response.status).as(text(response)).isEqualTo(422);
        return (List<Map<String, Object>>) DispatcherGeneratorTest.bodyOf(response).get("errors");
    }

    @NotNull
    private static String post(
            @NotNull String name, @NotNull String bodyType, @NotNull String result) {
        return "    @Post(\"/"
                + name
                + "\")\n"
                + "    public static @NotNull String "
                + name
                + "(@Body @NotNull "
                + bodyType
                + " body) {\n"
                + "        return "
                + result
                + ";\n    }\n";
    }

    @NotNull
    private static Route route(@NotNull Path dir) throws Exception {
        return route(dir, CONTROLLER);
    }

    @NotNull
    private static Route route(@NotNull Path dir, @NotNull String controllerName) throws Exception {
        Map<String, String> sources =
                sources(
                        "com.example.Values",
                        record(
                                "Values",
                                "@NotNull UUID id, @NotNull URI link, @NotNull Locale locale, "
                                        + "@NotNull Currency currency, @NotNull Date since"),
                        "com.example.Ids",
                        record("Ids", "@NotNull List<UUID> ids"),
                        "com.example.Others",
                        record(
                                "Others",
                                "@NotNull java.util.regex.Pattern pattern, "
                                        + "@NotNull java.nio.charset.Charset charset, "
                                        + "@NotNull TimeZone zone"),
                        "com.example.Op",
                        """
                        package com.example;
                        @org.kekrop.web.Variants(by = "type")
                        public sealed interface Op permits Pick {
                        }
                        """,
                        "com.example.Pick",
                        """
                        package com.example;
                        @org.kekrop.web.Variant("pick")
                        public record Pick(@org.jetbrains.annotations.NotNull java.util.UUID id) implements Op {
                        }
                        """,
                        "com.example.Tracked",
                        """
                        package com.example;
                        import java.lang.annotation.Retention;
                        import java.lang.annotation.RetentionPolicy;
                        @Retention(RetentionPolicy.RUNTIME)
                        @org.kekrop.web.Intercepts(IdInterceptor.class)
                        public @interface Tracked {
                        }
                        """,
                        "com.example.Id",
                        record("Id", "@NotNull UUID id"),
                        "com.example.IdInterceptor",
                        """
                        package com.example;
                        import org.jetbrains.annotations.NotNull;
                        import org.kekrop.web.Body;
                        public class IdInterceptor implements org.kekrop.web.Interceptor<String> {
                            public @NotNull String before(@Body @NotNull Id id) {
                                return "seen";
                            }
                        }
                        """);
        sources.put(
                CONTROLLER,
                controller(
                        "ValueController",
                        post(
                                "values",
                                "Values",
                                "body.id() + \"|\" + body.link() + \"|\" + body.locale() + \"|\" "
                                        + "+ body.currency() + \"|\" + body.since().getTime()"),
                        post("list", "Ids", "\"ok\""),
                        post("op", "Op", "\"ok\""),
                        post(
                                "others",
                                "Others",
                                "body.pattern().pattern() + \"|\" + body.charset().name() + \"|\" "
                                        + "+ body.zone().getID()"),
                        post("id", "java.util.UUID", "\"ok\"")));
        sources.put(
                "com.example.TrackedController",
                """
                package com.example;
                import org.jetbrains.annotations.NotNull;
                @Tracked
                public class TrackedController {
                    @org.kekrop.web.Post("/tracked")
                    public static @NotNull String tracked() {
                        return "ok";
                    }
                }
                """);
        return build(dir, sources, controllerName);
    }

    @NotNull
    private static Route build(
            @NotNull Path dir, @NotNull Map<String, String> sources, @NotNull String controllerName)
            throws Exception {
        Map<String, KekropClass<?>> compiled = VariantsFixtures.compile(dir, sources);
        Harness harness = BodyTypeFixtures.harness(dir);
        harness.generate(
                VariantsFixtures.plainClassOf(compiled, controllerName),
                HttpVerb.POST,
                VariantsFixtures.neighborsOf(compiled, controllerName));
        harness.buildWriteAndVerifyGenerated();
        harness.loadAll();
        return new Route(harness, controllerName + "$PostKekropRegistrar");
    }

    private record Route(@NotNull Harness harness, @NotNull String registrar) {

        @NotNull
        Harness.CapturedResponse post(@NotNull String path, @NotNull String json) throws Exception {
            return harness.invokeRegistrar(
                    registrar,
                    harness.newRequest(
                            "POST",
                            path,
                            Map.of(),
                            Map.of(),
                            Map.of("content-type", List.of("application/json")),
                            Map.of(),
                            json.getBytes(StandardCharsets.UTF_8)));
        }
    }
}
