package org.kekrop.web.handler.route;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.web.handler.route.DispatcherGeneratorTest.Harness;

/**
 * Task #1010, a {@code PatchField} member inside a {@code @StrictBody} node (WEB-HANDLER-PATCHFIELD-2,
 * WEB-HANDLER-STRICTBODY-2, WEB-HANDLER-STRICTBODY-3): real sources are compiled with the real {@code javac}, the
 * dispatcher is generated, every generated class passes the shared {@code ClassFile.verify} helper (inside the
 * harness) before it is loaded, and bodies are posted through the real runtime. Assertions are on the produced answer.
 */
class StrictPatchFieldBodyCheckTest {

    private static final String CONTROLLER = "com.example.StrictPatchController";

    // Pins WEB-HANDLER-PATCHFIELD-2, WEB-HANDLER-STRICTBODY-2.
    @Test
    @DisplayName(
            "a PatchField member that is absent, null or present is never UNKNOWN_MEMBER in a strict node")
    void patchFieldMemberIsNeverUnknownInAStrictNode(@TempDir Path dir) throws Exception {
        Route route = route(dir);

        Harness.CapturedResponse absent = route.post("/patch", "{}");
        Harness.CapturedResponse cleared = route.post("/patch", "{\"name\":null,\"stats\":null}");
        Harness.CapturedResponse present =
                route.post("/patch", "{\"name\":\"n\",\"stats\":{\"strength\":3}}");

        assertThat(absent.status).isEqualTo(200);
        assertThat(text(absent)).isEqualTo("\"name=absent,stats=absent\"");
        assertThat(cleared.status).isEqualTo(200);
        assertThat(text(cleared)).isEqualTo("\"name=cleared,stats=cleared\"");
        assertThat(present.status).isEqualTo(200);
        assertThat(text(present)).isEqualTo("\"name=n,stats=Stats[strength=3]\"");
    }

    // Pins WEB-HANDLER-PATCHFIELD-2, WEB-HANDLER-STRICTBODY-2.
    @Test
    @DisplayName(
            "an unknown sibling of PatchField members is still UNKNOWN_MEMBER, and the PatchField members are not")
    void unknownSiblingIsStillReported(@TempDir Path dir) throws Exception {
        Route route = route(dir);

        Harness.CapturedResponse response =
                route.post("/patch", "{\"name\":\"n\",\"nmae\":1,\"stats\":null,\"extra\":true}");

        assertUnknownMembers(response, "nmae", "extra");
    }

    // Pins WEB-HANDLER-PATCHFIELD-2, WEB-HANDLER-STRICTBODY-1, WEB-HANDLER-STRICTBODY-2.
    @Test
    @DisplayName(
            "a present PatchField<Dto> value inherits strictness: an undeclared member of it is UNKNOWN_MEMBER "
                    + "at the nested path")
    void presentDtoValueInheritsStrictness(@TempDir Path dir) throws Exception {
        Route route = route(dir);

        Harness.CapturedResponse response =
                route.post("/patch", "{\"stats\":{\"strength\":3,\"zip\":1}}");

        assertUnknownMembers(response, "stats.zip");
    }

    // Pins WEB-HANDLER-PATCHFIELD-2, WEB-HANDLER-STRICTBODY-3.
    @Test
    @DisplayName(
            "a wrong-typed present PatchField value is INVALID_VALUE before the node's UNKNOWN_MEMBER entries, "
                    + "and the nested node's own entries follow them")
    void wrongTypedPresentValueFollowsTheStrictOrder(@TempDir Path dir) throws Exception {
        Route route = route(dir);

        Harness.CapturedResponse scalars =
                route.post("/patch", "{\"zzz\":1,\"name\":5,\"stats\":\"x\"}");
        Harness.CapturedResponse nested =
                route.post("/patch", "{\"extra\":1,\"stats\":{\"bad\":1,\"strength\":\"x\"}}");

        assertThat(entries(scalars))
                .extracting(e -> e.get("code"), e -> e.get("field"))
                .containsExactly(
                        tuple("INVALID_VALUE", "name"),
                        tuple("INVALID_VALUE", "stats"),
                        tuple("UNKNOWN_MEMBER", "zzz"));
        assertThat(entries(nested))
                .extracting(e -> e.get("code"), e -> e.get("field"))
                .containsExactly(
                        tuple("UNKNOWN_MEMBER", "extra"),
                        tuple("INVALID_VALUE", "stats.strength"),
                        tuple("UNKNOWN_MEMBER", "stats.bad"));
    }

    // === fixtures
    // ========================================================================================

    @NotNull
    private static Map<String, String> sources() {
        Map<String, String> sources = new LinkedHashMap<>(VariantsFixtures.unionSources());
        sources.put(
                "com.example.Stats",
                """
                package com.example;
                public record Stats(int strength) {
                }
                """);
        sources.put(
                "com.example.StrictPatch",
                """
                package com.example;
                import org.kekrop.web.PatchField;
                import org.kekrop.web.StrictBody;
                @StrictBody
                public record StrictPatch(PatchField<String> name, PatchField<Stats> stats) {
                }
                """);
        sources.put(
                "com.example.States",
                """
                package com.example;
                import org.jetbrains.annotations.NotNull;
                import org.kekrop.web.PatchField;
                public final class States {
                    private States() {
                    }
                    public static @NotNull String of(@NotNull PatchField<?> field) {
                        if (field.isAbsent()) {
                            return "absent";
                        }
                        return field.isCleared() ? "cleared" : String.valueOf(field.value());
                    }
                }
                """);
        sources.put(
                CONTROLLER,
                VariantsFixtures.controller(
                        "StrictPatchController",
                        """
                            @Post("/patch")
                            public static @NotNull String patch(@Body @NotNull StrictPatch body) {
                                return "name=" + States.of(body.name()) + ",stats=" + States.of(body.stats());
                            }
                        """));
        return sources;
    }

    @NotNull
    private static Route route(@NotNull Path dir) throws Exception {
        Map<String, KekropClass<?>> compiled = VariantsFixtures.compile(dir, sources());
        Harness harness = new Harness(dir);
        harness.addRealClassToUniverse(org.kekrop.web.core.json.KekropJsonParseException.class);
        harness.addRealClassToUniverse(org.kekrop.web.PatchField.class);
        harness.generate(
                VariantsFixtures.plainClassOf(compiled, CONTROLLER),
                HttpVerb.POST,
                VariantsFixtures.neighborsOf(compiled, CONTROLLER));
        harness.buildWriteAndVerifyGenerated();
        harness.loadAll();
        return new Route(harness, CONTROLLER + "$PostKekropRegistrar");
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

    @NotNull
    private static String text(@NotNull Harness.CapturedResponse response) {
        return new String(response.body, StandardCharsets.UTF_8);
    }

    /** The answer is the one 422 INVALID_BODY whose entries are exactly the UNKNOWN_MEMBER of {@code fields}. */
    private static void assertUnknownMembers(
            @NotNull Harness.CapturedResponse response, @NotNull String... fields)
            throws Exception {
        List<Map<String, Object>> entries = entries(response);
        assertThat(entries).extracting(e -> e.get("code")).containsOnly("UNKNOWN_MEMBER");
        assertThat(entries)
                .extracting(e -> e.get("field"))
                .containsExactlyElementsOf(List.of(fields));
    }

    @SuppressWarnings("unchecked")
    @NotNull
    private static List<Map<String, Object>> entries(@NotNull Harness.CapturedResponse response)
            throws Exception {
        assertThat(response.status).isEqualTo(422);
        assertThat(DispatcherGeneratorTest.bodyOf(response).get("code")).isEqualTo("INVALID_BODY");
        return (List<Map<String, Object>>) DispatcherGeneratorTest.bodyOf(response).get("errors");
    }
}
