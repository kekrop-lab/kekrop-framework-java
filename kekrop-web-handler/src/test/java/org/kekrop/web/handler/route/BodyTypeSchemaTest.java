package org.kekrop.web.handler.route;

import static org.assertj.core.api.Assertions.assertThat;
import static org.kekrop.web.handler.route.BodyTypeFixtures.record;
import static org.kekrop.web.handler.route.BodyTypeFixtures.sources;
import static org.kekrop.web.handler.route.OutcomeFixtures.controller;
import static org.kekrop.web.handler.route.VariantsFixtures.asMap;
import static org.kekrop.web.handler.route.VariantsFixtures.resolve;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.web.handler.route.VariantsFixtures.FragmentContext;

/** Task #1070: how OpenAPI and AsyncAPI describe a member of a JDK class. */
class BodyTypeSchemaTest {

    private static final String PROBE = "com.example.ProbeController";
    private static final String SOCKET = "com.example.ProbeSocket";

    private static final List<String> STRINGS =
            List.of("id", "link", "locale", "currency", "since");

    private static final String VALUES =
            record(
                    "Values",
                    "@NotNull UUID id, @NotNull URI link, @NotNull Locale locale, @NotNull Currency currency, "
                            + "@NotNull Date since");

    // Pins WEB-HANDLER-BODYTYPES-10.
    @Test
    @DisplayName("OpenAPI describes each JDK value member of a request and a response as a string")
    void openApiDescribesJdkValuesAsStrings(@TempDir Path dir) throws Exception {
        Map<String, String> sources = sources("com.example.Values", VALUES);
        sources.put(
                PROBE,
                controller(
                        "ProbeController",
                        """
                            @Post("/probe")
                            public static @NotNull Values probe(@Body @NotNull Values body) {
                                return body;
                            }
                        """));
        Map<String, KekropClass<?>> compiled = VariantsFixtures.compile(dir, sources);
        FragmentContext ctx = BodyTypeFixtures.context(compiled, PROBE);

        OpenApiFragmentGenerator.generate(ctx, HttpVerb.POST);

        assertStringMembers(ctx.fragment(), "com.example.Values", STRINGS);
        assertNoJdkSchema(ctx.fragment());
    }

    // Pins WEB-HANDLER-BODYTYPES-10.
    @Test
    @DisplayName("OpenAPI describes a UUID member of a refusal record as a string")
    void openApiRefusalRecordMemberIsAString(@TempDir Path dir) throws Exception {
        Map<String, String> sources = OutcomeFixtures.twoConflictSources();
        sources.put(
                "com.example.PriceChanged",
                OutcomeFixtures.refusalRecord(
                        "PriceChanged",
                        "Refusal",
                        "@StatusCode(409) @ErrorCode(\"PRICE_CHANGED\")",
                        "@NotNull java.util.UUID offer",
                        "\"changed\""));
        sources.put(
                PROBE,
                controller(
                        "ProbeController",
                        BodyTypeFixtures.returningRoute("Outcome<Item, Refusal>")));
        Map<String, KekropClass<?>> compiled = VariantsFixtures.compile(dir, sources);
        FragmentContext ctx = BodyTypeFixtures.context(compiled, PROBE);

        OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET);

        assertThat(ctx.rawFragment()).contains("offer").doesNotContain("java.util.UUID");
    }

    // Pins WEB-HANDLER-BODYTYPES-10.
    @Test
    @DisplayName(
            "OpenAPI describes no other JDK class as an object with the fields of the JDK class")
    void openApiHoldsNoJdkInternals(@TempDir Path dir) throws Exception {
        Map<String, String> sources =
                sources(
                        "com.example.Others",
                        record(
                                "Others",
                                "@NotNull java.util.regex.Pattern pattern, "
                                        + "@NotNull java.nio.charset.Charset charset, @NotNull TimeZone zone"));
        sources.put(PROBE, controller("ProbeController", BodyTypeFixtures.bodyRoute("Others")));
        Map<String, KekropClass<?>> compiled = VariantsFixtures.compile(dir, sources);
        FragmentContext ctx = BodyTypeFixtures.context(compiled, PROBE);

        OpenApiFragmentGenerator.generate(ctx, HttpVerb.POST);

        assertNoJdkSchema(ctx.fragment());
        Map<String, Object> others =
                resolve(ctx.fragment(), Map.of("$ref", "#/components/schemas/com.example.Others"));
        for (Object member : asMap(others.get("properties")).values()) {
            assertThat(resolve(ctx.fragment(), member)).doesNotContainKey("properties");
        }
    }

    // Pins WEB-HANDLER-BODYTYPES-10.
    @Test
    @DisplayName(
            "AsyncAPI describes each JDK value member of an incoming and an outgoing message as a string")
    void asyncApiDescribesJdkValuesAsStrings(@TempDir Path dir) throws Exception {
        Map<String, String> sources =
                sources(
                        "com.example.Values",
                        VALUES,
                        SOCKET,
                        """
                        package com.example;
                        import org.jetbrains.annotations.NotNull;
                        @org.kekrop.web.Socket("/probe")
                        public class ProbeSocket {
                            @org.kekrop.web.OnMessage("values")
                            @org.kekrop.web.ToSender
                            public static @NotNull Values onValues(@NotNull Values values) {
                                return values;
                            }
                        }
                        """);
        Map<String, KekropClass<?>> compiled = VariantsFixtures.compile(dir, sources);
        FragmentContext ctx = BodyTypeFixtures.context(compiled, SOCKET);

        SocketAsyncApiGenerator.generate(ctx);

        assertStringMembers(ctx.fragment(), "com.example.Values", STRINGS);
        assertNoJdkSchema(ctx.fragment());
    }

    private static void assertStringMembers(
            @NotNull Map<String, Object> fragment,
            @NotNull String dto,
            @NotNull List<String> members) {
        Map<String, Object> schema =
                resolve(fragment, Map.of("$ref", "#/components/schemas/" + dto));
        for (String member : members) {
            assertThat(resolve(fragment, asMap(schema.get("properties")).get(member)).get("type"))
                    .as(member)
                    .isEqualTo("string");
        }
    }

    private static void assertNoJdkSchema(@NotNull Map<String, Object> fragment) {
        assertThat(asMap(asMap(fragment.get("components")).get("schemas")).keySet())
                .noneMatch(name -> name.startsWith("java."));
    }
}
