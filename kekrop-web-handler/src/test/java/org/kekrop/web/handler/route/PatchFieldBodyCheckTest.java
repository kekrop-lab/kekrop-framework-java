package org.kekrop.web.handler.route;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.kekrop.web.handler.route.VariantsFixtures.asList;
import static org.kekrop.web.handler.route.VariantsFixtures.asMap;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.engine.EngineLog;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.web.handler.route.DispatcherGeneratorTest.Harness;
import org.kekrop.web.handler.route.VariantsFixtures.FragmentContext;

/**
 * Task #1000, the generated body check over {@code PatchField<T>} record components (WEB-HANDLER-PATCHFIELD-4, -5,
 * -7): real sources ({@code HeroChanges} as the Task's Oracle, a {@code Deep} record over an enum, a {@code List}
 * and a union, nested and variant records, a skipped DTO) are compiled with the real {@code javac}, the dispatcher
 * is generated, every generated class passes the shared {@code ClassFile.verify} helper (inside the harness) before
 * it is loaded, and bodies are posted through the real runtime. Assertions are on the produced answer.
 */
class PatchFieldBodyCheckTest {

    private static final String CONTROLLER = "com.example.ChangesController";

    // Pins WEB-HANDLER-PATCHFIELD-4, WEB-HANDLER-PATCHFIELD-5, WEB-HANDLER-BODYVALIDATION-2.
    @Test
    @DisplayName(
            "the Oracle HeroChanges body {level: abc, stats: {}} answers one 422 INVALID_BODY with exactly level "
                    + "INVALID_VALUE and stats.strength REQUIRED, and the other members add nothing")
    void oracleBodyReportsInvalidValueAndRequiredInEncounterOrder(@TempDir Path dir)
            throws Exception {
        Route route = route(dir);

        Harness.CapturedResponse response =
                route.post("/hero-changes", "{\"level\":\"abc\",\"stats\":{}}");

        assertThat(entries(response))
                .extracting(e -> e.get("code"), e -> e.get("field"))
                .containsExactly(
                        tuple("INVALID_VALUE", "level"), tuple("REQUIRED", "stats.strength"));
        assertThat(entries(response))
                .allSatisfy(e -> assertThat(e).containsOnlyKeys("code", "field"));
    }

    // Pins WEB-HANDLER-PATCHFIELD-4, WEB-HANDLER-BODYVALIDATION-2, WEB-HANDLER-BODYVALIDATION-6.
    @Test
    @DisplayName(
            "an empty object passes and the route sees every member absent, with no @Nullable on any of them")
    void emptyBodyPassesAndEveryMemberIsAbsent(@TempDir Path dir) throws Exception {
        Route route = route(dir);

        Harness.CapturedResponse response = route.post("/hero-changes", "{}");

        assertThat(response.status).isEqualTo(200);
        assertThat(text(response))
                .isEqualTo("\"name=absent,title=absent,level=absent,stats=absent\"");
    }

    // Pins WEB-HANDLER-PATCHFIELD-4, WEB-HANDLER-BODYVALIDATION-6.
    @Test
    @DisplayName(
            "a JSON null member passes, is not descended into, and the route sees it cleared; the rest stay absent")
    void nullMemberPassesAndIsCleared(@TempDir Path dir) throws Exception {
        Route route = route(dir);

        Harness.CapturedResponse title = route.post("/hero-changes", "{\"title\":null}");
        Harness.CapturedResponse every =
                route.post(
                        "/hero-changes",
                        "{\"name\":null,\"title\":null,\"level\":null,\"stats\":null}");

        assertThat(title.status).isEqualTo(200);
        assertThat(text(title))
                .isEqualTo("\"name=absent,title=cleared,level=absent,stats=absent\"");
        assertThat(every.status).isEqualTo(200);
        assertThat(text(every))
                .isEqualTo("\"name=cleared,title=cleared,level=cleared,stats=cleared\"");
    }

    // Pins WEB-HANDLER-PATCHFIELD-5.
    @Test
    @DisplayName(
            "control: valid present values pass and reach the route, so the answers around it are the check's")
    void validValuesReachTheRoute(@TempDir Path dir) throws Exception {
        Route route = route(dir);

        Harness.CapturedResponse response =
                route.post(
                        "/hero-changes", "{\"name\":\"n\",\"level\":5,\"stats\":{\"strength\":3}}");

        assertThat(response.status).isEqualTo(200);
        assertThat(text(response))
                .isEqualTo("\"name=n,title=absent,level=5,stats=Stats[strength=3]\"");
    }

    // Pins WEB-HANDLER-PATCHFIELD-5.
    @Test
    @DisplayName(
            "a present value of the wrong type is INVALID_VALUE at the member's own path, with no extra segment, "
                    + "for every member, all in one answer in encounter order")
    void wrongTypedPresentValuesAreInvalidValueAtTheMemberPath(@TempDir Path dir) throws Exception {
        Route route = route(dir);

        Harness.CapturedResponse response =
                route.post(
                        "/hero-changes",
                        "{\"name\":5,\"title\":true,\"level\":1.5,\"stats\":\"x\"}");

        assertThat(entries(response))
                .extracting(e -> e.get("code"), e -> e.get("field"))
                .containsExactly(
                        tuple("INVALID_VALUE", "name"),
                        tuple("INVALID_VALUE", "title"),
                        tuple("INVALID_VALUE", "level"),
                        tuple("INVALID_VALUE", "stats"));
    }

    // Pins WEB-HANDLER-PATCHFIELD-5.
    @Test
    @DisplayName(
            "a present DTO value is descended into: a required member missing in it is REQUIRED at stats.strength "
                    + "and a wrong-typed one INVALID_VALUE at its path")
    void presentDtoValueIsDescendedInto(@TempDir Path dir) throws Exception {
        Route route = route(dir);

        Harness.CapturedResponse missing = route.post("/hero-changes", "{\"stats\":{}}");
        Harness.CapturedResponse wrong =
                route.post("/hero-changes", "{\"stats\":{\"strength\":\"abc\"}}");

        assertThat(entries(missing))
                .extracting(e -> e.get("code"), e -> e.get("field"))
                .containsExactly(tuple("REQUIRED", "stats.strength"));
        assertThat(entries(wrong))
                .extracting(e -> e.get("code"), e -> e.get("field"))
                .containsExactly(tuple("INVALID_VALUE", "stats.strength"));
    }

    // Pins WEB-HANDLER-PATCHFIELD-5, WEB-HANDLER-BODYVALIDATION-11.
    @Test
    @DisplayName(
            "an enum value that names no constant inside a PatchField is UNKNOWN_VALUE at the member with allowed")
    void unknownEnumValueInsideAPatchFieldIsUnknownValue(@TempDir Path dir) throws Exception {
        Route route = route(dir);

        Harness.CapturedResponse response = route.post("/deep", "{\"color\":\"PURPLE\"}");
        Harness.CapturedResponse valid = route.post("/deep", "{\"color\":\"GREEN\"}");

        assertThat(entries(response))
                .extracting(e -> e.get("code"), e -> e.get("field"), e -> e.get("allowed"))
                .containsExactly(tuple("UNKNOWN_VALUE", "color", List.of("RED", "GREEN", "BLUE")));
        assertThat(valid.status).isEqualTo(200);
    }

    // Pins WEB-HANDLER-PATCHFIELD-5, WEB-HANDLER-BODYVALIDATION-3.
    @Test
    @DisplayName(
            "a PatchField<List<Item>> value is descended into at items.<index>, and a value that is not an array "
                    + "is INVALID_VALUE at items")
    void listValueInsideAPatchFieldIsDescendedInto(@TempDir Path dir) throws Exception {
        Route route = route(dir);

        Harness.CapturedResponse elements =
                route.post("/deep", "{\"items\":[{\"name\":\"a\",\"qty\":1},{\"qty\":\"z\"}]}");
        Harness.CapturedResponse notAnArray = route.post("/deep", "{\"items\":\"x\"}");

        assertThat(entries(elements))
                .extracting(e -> e.get("code"), e -> e.get("field"))
                .containsExactly(
                        tuple("REQUIRED", "items.1.name"), tuple("INVALID_VALUE", "items.1.qty"));
        assertThat(entries(notAnArray))
                .extracting(e -> e.get("code"), e -> e.get("field"))
                .containsExactly(tuple("INVALID_VALUE", "items"));
    }

    // Pins WEB-HANDLER-PATCHFIELD-5, WEB-HANDLER-VARIANTS-7.
    @Test
    @DisplayName(
            "a PatchField<Change> union value is checked by the discriminator rule and then as its variant, at "
                    + "the member's own path")
    void unionValueInsideAPatchFieldIsDescendedInto(@TempDir Path dir) throws Exception {
        Route route = route(dir);

        Harness.CapturedResponse member =
                route.post("/deep", "{\"change\":{\"type\":\"strength\",\"value\":\"abc\"}}");
        Harness.CapturedResponse valid =
                route.post("/deep", "{\"change\":{\"type\":\"strength\",\"value\":4}}");

        assertThat(entries(member))
                .extracting(e -> e.get("code"), e -> e.get("field"))
                .containsExactly(tuple("INVALID_VALUE", "change.value"));
        assertThat(valid.status).isEqualTo(200);
    }

    // Pins WEB-HANDLER-PATCHFIELD-4.
    @Test
    @DisplayName("an absent or null enum, list and union member passes without descent")
    void absentAndNullDeepMembersPass(@TempDir Path dir) throws Exception {
        Route route = route(dir);

        Harness.CapturedResponse absent = route.post("/deep", "{}");
        Harness.CapturedResponse nulls =
                route.post("/deep", "{\"color\":null,\"items\":null,\"change\":null}");

        assertThat(absent.status).isEqualTo(200);
        assertThat(nulls.status).isEqualTo(200);
    }

    // Pins WEB-HANDLER-PATCHFIELD-1, WEB-HANDLER-PATCHFIELD-5, WEB-HANDLER-BODYVALIDATION-3.
    @Test
    @DisplayName(
            "a PatchField member of a nested record and of a List element record is checked at any depth, with "
                    + "its own path and never REQUIRED")
    void patchFieldMembersOfNestedAndListElementRecordsAreChecked(@TempDir Path dir)
            throws Exception {
        Route route = route(dir);

        Harness.CapturedResponse absent =
                route.post("/outer", "{\"inner\":{},\"inners\":[{},{\"n\":null}]}");
        Harness.CapturedResponse wrong =
                route.post(
                        "/outer", "{\"inner\":{\"n\":\"x\"},\"inners\":[{\"n\":1},{\"n\":\"y\"}]}");

        assertThat(absent.status).isEqualTo(200);
        assertThat(entries(wrong))
                .extracting(e -> e.get("code"), e -> e.get("field"))
                .containsExactly(
                        tuple("INVALID_VALUE", "inner.n"), tuple("INVALID_VALUE", "inners.1.n"));
    }

    // Pins WEB-HANDLER-PATCHFIELD-1, WEB-HANDLER-PATCHFIELD-5, WEB-HANDLER-VARIANTS-7.
    @Test
    @DisplayName(
            "a PatchField member of a @Variant record is never REQUIRED and its present value is type-checked")
    void patchFieldMemberOfAVariantRecordIsChecked(@TempDir Path dir) throws Exception {
        Route route = route(dir);

        Harness.CapturedResponse absent = route.post("/op", "{\"type\":\"edit\"}");
        Harness.CapturedResponse cleared = route.post("/op", "{\"type\":\"edit\",\"value\":null}");
        Harness.CapturedResponse wrong = route.post("/op", "{\"type\":\"edit\",\"value\":\"x\"}");

        assertThat(absent.status).isEqualTo(200);
        assertThat(cleared.status).isEqualTo(200);
        assertThat(entries(wrong))
                .extracting(e -> e.get("code"), e -> e.get("field"))
                .containsExactly(tuple("INVALID_VALUE", "value"));
    }

    // Pins WEB-HANDLER-PATCHFIELD-4, WEB-HANDLER-BODYVALIDATION-9.
    @Test
    @DisplayName(
            "a DTO with a @JsonCreator stays unchecked, its PatchField members included: a wrong-typed value is "
                    + "no INVALID_VALUE, the body fails to bind as a 400")
    void skippedDtoStaysUnchecked(@TempDir Path dir) throws Exception {
        Route route = route(dir);

        Harness.CapturedResponse response = route.post("/skipped", "{\"count\":\"abc\"}");

        assertThat(response.status).isEqualTo(400);
    }

    // Pins WEB-HANDLER-PATCHFIELD-7, WEB-HANDLER-BODYVALIDATION-12.
    @Test
    @DisplayName(
            "a route whose body holds only PatchField members lists INVALID_BODY and a 422 in its OpenAPI and "
                    + "its failure codes; a skipped DTO of PatchField members lists neither")
    void patchFieldBodyListsInvalidBodyAnd422(@TempDir Path dir) throws Exception {
        Map<String, KekropClass<?>> compiled = VariantsFixtures.compile(dir, sources());
        FragmentContext ctx =
                new FragmentContext(
                        VariantsFixtures.plainClassOf(compiled, CONTROLLER),
                        VariantsFixtures.neighborsOf(compiled, CONTROLLER));

        OpenApiFragmentGenerator.generate(ctx, HttpVerb.POST);
        RouteTable table =
                RouteTableBuilder.build(new ArrayList<>(compiled.values()), EngineLog.console());

        Map<String, Object> paths = asMap(ctx.fragment().get("paths"));
        assertThat(invalidBodyCodes(paths, "/level-only")).containsExactly("INVALID_BODY");
        assertThat(invalidBodyCodes(paths, "/hero-changes")).containsExactly("INVALID_BODY");
        assertThat(asMap(asMap(asMap(paths.get("/skipped")).get("post")).get("responses")))
                .doesNotContainKey("422");
        assertThat(table.entries())
                .filteredOn(entry -> entry.path().equals("/level-only"))
                .singleElement()
                .satisfies(entry -> assertThat(entry.failureCodes()).contains(400, 422));
        assertThat(table.entries())
                .filteredOn(entry -> entry.path().equals("/skipped"))
                .singleElement()
                .satisfies(entry -> assertThat(entry.failureCodes()).doesNotContain(422));
    }

    // === fixtures
    // ========================================================================================

    @NotNull
    private static List<Object> invalidBodyCodes(
            @NotNull Map<String, Object> paths, @NotNull String path) {
        Map<String, Object> responses =
                asMap(asMap(asMap(paths.get(path)).get("post")).get("responses"));
        assertThat(responses).as("%s responses", path).containsKey("422");
        Map<String, Object> content =
                asMap(asMap(asMap(responses.get("422")).get("content")).get("application/json"));
        return asList(
                asMap(asMap(asMap(content.get("schema")).get("properties")).get("code"))
                        .get("enum"));
    }

    @NotNull
    static Map<String, String> sources() {
        Map<String, String> sources = new LinkedHashMap<>(VariantsFixtures.unionSources());
        sources.put(
                "com.example.Stats",
                """
                package com.example;
                public record Stats(int strength) {
                }
                """);
        sources.put(
                "com.example.HeroChanges",
                """
                package com.example;
                import org.kekrop.web.PatchField;
                public record HeroChanges(PatchField<String> name, PatchField<String> title,
                                          PatchField<Integer> level, PatchField<Stats> stats) {
                }
                """);
        sources.put(
                "com.example.LevelOnly",
                """
                package com.example;
                import org.kekrop.web.PatchField;
                public record LevelOnly(PatchField<Integer> level) {
                }
                """);
        sources.put(
                "com.example.Color",
                """
                package com.example;
                public enum Color {
                    RED, GREEN, BLUE
                }
                """);
        sources.put(
                "com.example.Item",
                """
                package com.example;
                import org.jetbrains.annotations.NotNull;
                public record Item(@NotNull String name, int qty) {
                }
                """);
        sources.put(
                "com.example.Deep",
                """
                package com.example;
                import org.kekrop.web.PatchField;
                import java.util.List;
                public record Deep(PatchField<Color> color, PatchField<List<Item>> items,
                                   PatchField<Change> change) {
                }
                """);
        sources.put(
                "com.example.Inner",
                """
                package com.example;
                import org.kekrop.web.PatchField;
                public record Inner(PatchField<Integer> n) {
                }
                """);
        sources.put(
                "com.example.Outer",
                """
                package com.example;
                import org.jetbrains.annotations.NotNull;
                import java.util.List;
                public record Outer(@NotNull Inner inner, @NotNull List<Inner> inners) {
                }
                """);
        sources.put(
                "com.example.Op",
                """
                package com.example;
                import org.kekrop.web.Variants;
                @Variants(by = "type")
                public sealed interface Op permits Edit, Drop {
                }
                """);
        sources.put(
                "com.example.Edit",
                """
                package com.example;
                import org.kekrop.web.PatchField;
                import org.kekrop.web.Variant;
                @Variant("edit")
                public record Edit(PatchField<Integer> value) implements Op {
                }
                """);
        sources.put(
                "com.example.Drop",
                """
                package com.example;
                import org.jetbrains.annotations.NotNull;
                import org.kekrop.web.Variant;
                @Variant("drop")
                public record Drop(@NotNull String why) implements Op {
                }
                """);
        sources.put(
                "com.example.SkippedPatch",
                """
                package com.example;
                import com.fasterxml.jackson.annotation.JsonCreator;
                import com.fasterxml.jackson.annotation.JsonProperty;
                import org.kekrop.web.PatchField;
                public record SkippedPatch(PatchField<Integer> count) {
                    @JsonCreator
                    public SkippedPatch(@JsonProperty("count") PatchField<Integer> count) {
                        this.count = count;
                    }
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
                        "ChangesController",
                        """
                            @Post("/hero-changes")
                            public static @NotNull String heroChanges(@Body @NotNull HeroChanges body) {
                                return "name=" + States.of(body.name()) + ",title=" + States.of(body.title())
                                        + ",level=" + States.of(body.level()) + ",stats=" + States.of(body.stats());
                            }
                        """,
                        VariantsFixtures.postRoute("levelOnly", "/level-only", "LevelOnly"),
                        VariantsFixtures.postRoute("deep", "/deep", "Deep"),
                        VariantsFixtures.postRoute("outer", "/outer", "Outer"),
                        VariantsFixtures.postRoute("op", "/op", "Op"),
                        VariantsFixtures.postRoute("skipped", "/skipped", "SkippedPatch")));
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

    @SuppressWarnings("unchecked")
    @NotNull
    private static List<Map<String, Object>> entries(@NotNull Harness.CapturedResponse response)
            throws Exception {
        assertThat(response.status).isEqualTo(422);
        assertThat(DispatcherGeneratorTest.bodyOf(response).get("code")).isEqualTo("INVALID_BODY");
        return (List<Map<String, Object>>) DispatcherGeneratorTest.bodyOf(response).get("errors");
    }
}
