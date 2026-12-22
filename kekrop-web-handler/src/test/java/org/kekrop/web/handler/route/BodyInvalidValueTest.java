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
 * Task #996, the generated body check over a member whose JSON value has the wrong type
 * (WEB-HANDLER-BODYVALIDATION-12): real sources ({@code Hero} holding {@code AbilityScores} and a list of
 * {@code Item}, a scalar matrix, an all-{@code @Nullable} DTO, a skipped DTO and the {@code Change} union) are
 * compiled with the real {@code javac}, the dispatcher is generated, every generated class passes the shared
 * {@code ClassFile.verify} helper (inside the harness) before it is loaded, and bodies are posted through the real
 * runtime. Assertions are on the produced answer (status, code, field, no in/allowed), never on how the runtime
 * records the entry.
 */
class BodyInvalidValueTest {

    private static final String CONTROLLER = "com.example.HeroController";

    private static final String HERO_BODY =
            "{\"abilityScores\":{\"strength\":\"abc\",\"dexterity\":1},"
                    + "\"items\":[{\"name\":\"a\",\"qty\":1},{\"name\":\"b\",\"qty\":2},{\"name\":\"x\",\"qty\":1.5}]}";

    // Pins WEB-HANDLER-BODYVALIDATION-12, WEB-HANDLER-BODYVALIDATION-4,
    // WEB-HANDLER-BODYVALIDATION-3.
    @Test
    @DisplayName(
            "the Oracle Hero body answers one 422 INVALID_BODY with exactly name REQUIRED, abilityScores.strength "
                    + "INVALID_VALUE and items.2.qty INVALID_VALUE, in encounter order, with no in and no allowed")
    void heroBodyReportsRequiredAndInvalidValueInEncounterOrder(@TempDir Path dir)
            throws Exception {
        Route route = route(dir);

        Harness.CapturedResponse response = route.post("/hero", HERO_BODY);

        assertThat(entries(response))
                .extracting(e -> e.get("code"), e -> e.get("field"))
                .containsExactly(
                        tuple("REQUIRED", "name"),
                        tuple("INVALID_VALUE", "abilityScores.strength"),
                        tuple("INVALID_VALUE", "items.2.qty"));
        assertThat(entries(response))
                .allSatisfy(e -> assertThat(e).containsOnlyKeys("code", "field"));
    }

    // Pins WEB-HANDLER-BODYVALIDATION-12.
    @Test
    @DisplayName(
            "control: a fully valid Hero body reaches the route, so the answers above are the check's")
    void validHeroBodyPasses(@TempDir Path dir) throws Exception {
        Route route = route(dir);

        Harness.CapturedResponse response =
                route.post(
                        "/hero",
                        "{\"name\":\"n\",\"abilityScores\":"
                                + "{\"strength\":10,\"dexterity\":12},\"items\":[{\"name\":\"a\",\"qty\":3}]}");

        assertThat(response.status).isEqualTo(200);
        assertThat(new String(response.body, StandardCharsets.UTF_8)).isEqualTo("\"ok\"");
    }

    // Pins WEB-HANDLER-BODYVALIDATION-12, WEB-HANDLER-BODYVALIDATION-5.
    @Test
    @DisplayName(
            "a nested DTO member that is a string, a number or an array is INVALID_VALUE at abilityScores "
                    + "alone, with no entry below it")
    void nestedDtoOfTheWrongShapeIsInvalidValueWithoutDescent(@TempDir Path dir) throws Exception {
        Route route = route(dir);

        Harness.CapturedResponse string =
                route.post("/hero", "{\"name\":\"n\",\"abilityScores\":\"x\",\"items\":[]}");
        Harness.CapturedResponse number =
                route.post("/hero", "{\"name\":\"n\",\"abilityScores\":5,\"items\":[]}");
        Harness.CapturedResponse array =
                route.post("/hero", "{\"name\":\"n\",\"abilityScores\":[],\"items\":[]}");

        assertThat(List.of(string, number, array))
                .allSatisfy(response ->
                        assertThat(entries(response))
                                .extracting(e -> e.get("code"), e -> e.get("field"))
                                .containsExactly(tuple("INVALID_VALUE", "abilityScores")));
    }

    // Pins WEB-HANDLER-BODYVALIDATION-12, WEB-HANDLER-BODYVALIDATION-5.
    @Test
    @DisplayName(
            "a List member that is not an array is INVALID_VALUE at items; a list element that is not an object "
                    + "is INVALID_VALUE at its index and the other elements are still checked")
    void listMemberOfTheWrongShapeIsInvalidValue(@TempDir Path dir) throws Exception {
        Route route = route(dir);

        Harness.CapturedResponse object =
                route.post(
                        "/hero",
                        "{\"name\":\"n\","
                                + "\"abilityScores\":{\"strength\":1,\"dexterity\":1},\"items\":{}}");
        Harness.CapturedResponse element =
                route.post(
                        "/hero",
                        "{\"name\":\"n\","
                                + "\"abilityScores\":{\"strength\":1,\"dexterity\":1},\"items\":[5,{\"qty\":1}]}");

        assertThat(entries(object))
                .extracting(e -> e.get("code"), e -> e.get("field"))
                .containsExactly(tuple("INVALID_VALUE", "items"));
        assertThat(entries(element))
                .extracting(e -> e.get("code"), e -> e.get("field"))
                .containsExactly(
                        tuple("INVALID_VALUE", "items.0"), tuple("REQUIRED", "items.1.name"));
    }

    // Pins WEB-HANDLER-BODYVALIDATION-12.
    @Test
    @DisplayName(
            "every scalar kind is checked by the strict rules: a number for a String, a string for a boolean, a "
                    + "fraction for a long, a non-number for a double, a non-date string for a LocalDate and a 2-char "
                    + "string for a char are each INVALID_VALUE, all in one answer")
    void scalarMismatchesAreAllReportedTogether(@TempDir Path dir) throws Exception {
        Route route = route(dir);

        Harness.CapturedResponse response =
                route.post(
                        "/scalars",
                        "{\"text\":5,\"flag\":\"true\",\"big\":1.5,"
                                + "\"ratio\":\"x\",\"day\":\"not-a-date\",\"letter\":\"ab\"}");

        assertThat(entries(response))
                .extracting(e -> e.get("code"), e -> e.get("field"))
                .containsExactly(
                        tuple("INVALID_VALUE", "text"),
                        tuple("INVALID_VALUE", "flag"),
                        tuple("INVALID_VALUE", "big"),
                        tuple("INVALID_VALUE", "ratio"),
                        tuple("INVALID_VALUE", "day"),
                        tuple("INVALID_VALUE", "letter"));
    }

    // Pins WEB-HANDLER-BODYVALIDATION-12.
    @Test
    @DisplayName(
            "an integer out of the range of its type is INVALID_VALUE, and values in range, an integer for a "
                    + "double and a valid date and character reach the route")
    void integerRangeIsCheckedAndValidScalarsPass(@TempDir Path dir) throws Exception {
        Route route = route(dir);

        Harness.CapturedResponse overflow =
                route.post(
                        "/scalars",
                        "{\"text\":\"t\",\"flag\":true,\"big\":3,"
                                + "\"ratio\":1,\"day\":\"2020-01-02\",\"letter\":\"c\",\"small\":300}");
        Harness.CapturedResponse valid =
                route.post(
                        "/scalars",
                        "{\"text\":\"t\",\"flag\":false,\"big\":9000000000,"
                                + "\"ratio\":1,\"day\":\"2020-01-02\",\"letter\":\"c\",\"small\":127}");

        assertThat(entries(overflow))
                .extracting(e -> e.get("code"), e -> e.get("field"))
                .containsExactly(tuple("INVALID_VALUE", "small"));
        assertThat(valid.status).isEqualTo(200);
    }

    // Pins WEB-HANDLER-BODYVALIDATION-12, WEB-HANDLER-BODYVALIDATION-3.
    @Test
    @DisplayName(
            "a List<String> element of the wrong type is INVALID_VALUE at tags.<index>; valid elements add "
                    + "nothing")
    void listElementOfTheWrongScalarTypeIsAtItsIndex(@TempDir Path dir) throws Exception {
        Route route = route(dir);

        Harness.CapturedResponse response = route.post("/tagged", "{\"tags\":[1,\"b\",true]}");

        assertThat(entries(response))
                .extracting(e -> e.get("code"), e -> e.get("field"))
                .containsExactly(
                        tuple("INVALID_VALUE", "tags.0"), tuple("INVALID_VALUE", "tags.2"));
    }

    // Pins WEB-HANDLER-BODYVALIDATION-12, WEB-HANDLER-BODYVALIDATION-3.
    @Test
    @DisplayName(
            "a List body reports a wrong-typed member of an element at its index path in the one answer")
    void listBodyElementMemberIsCheckedAtItsIndexPath(@TempDir Path dir) throws Exception {
        Route route = route(dir);

        Harness.CapturedResponse response =
                route.post("/items", "[{\"name\":\"a\",\"qty\":1},{\"name\":\"b\",\"qty\":\"z\"}]");

        assertThat(entries(response))
                .extracting(e -> e.get("code"), e -> e.get("field"))
                .containsExactly(tuple("INVALID_VALUE", "1.qty"));
    }

    // Pins WEB-HANDLER-BODYVALIDATION-12, WEB-HANDLER-VARIANTS-7.
    @Test
    @DisplayName(
            "a variant member of the wrong type and a nested union that is not an object are INVALID_VALUE at "
                    + "their path")
    void variantMembersAreTypeChecked(@TempDir Path dir) throws Exception {
        Route route = route(dir);

        Harness.CapturedResponse member =
                route.post("/change", "{\"type\":\"strength\",\"value\":\"abc\"}");
        Harness.CapturedResponse nested =
                route.post("/change", "{\"type\":\"inventory.add\",\"item\":\"x\"}");

        assertThat(entries(member))
                .extracting(e -> e.get("code"), e -> e.get("field"))
                .containsExactly(tuple("INVALID_VALUE", "value"));
        assertThat(entries(nested))
                .extracting(e -> e.get("code"), e -> e.get("field"))
                .containsExactly(tuple("INVALID_VALUE", "item"));
    }

    // Pins WEB-HANDLER-BODYVALIDATION-12, WEB-HANDLER-BODYVALIDATION-4.
    @Test
    @DisplayName(
            "an all-@Nullable DTO answers 422 INVALID_VALUE for a present wrong-typed member, and still accepts "
                    + "an absent or null member")
    void allNullableDtoIsTypeChecked(@TempDir Path dir) throws Exception {
        Route route = route(dir);

        Harness.CapturedResponse wrong =
                route.post("/prefs", "{\"theme\":\"dark\",\"volume\":\"loud\"}");
        Harness.CapturedResponse absent = route.post("/prefs", "{}");
        Harness.CapturedResponse nulls = route.post("/prefs", "{\"theme\":null,\"volume\":null}");

        assertThat(entries(wrong))
                .extracting(e -> e.get("code"), e -> e.get("field"))
                .containsExactly(tuple("INVALID_VALUE", "volume"));
        assertThat(absent.status).isEqualTo(200);
        assertThat(nulls.status).isEqualTo(200);
    }

    // Pins WEB-HANDLER-BODYVALIDATION-12.
    @Test
    @DisplayName(
            "a String and an int member with a member-level @JsonDeserialize are not type-checked: a number for "
                    + "the String and a string for the int are accepted and the route sees the deserializer's values")
    void customDeserializedMembersAreNotTypeChecked(@TempDir Path dir) throws Exception {
        Route route = route(dir);

        Harness.CapturedResponse response = route.post("/legacy", "{\"code\":5,\"count\":\"7\"}");

        assertThat(response.status).isEqualTo(200);
        assertThat(new String(response.body, StandardCharsets.UTF_8)).isEqualTo("\"n5:7\"");
    }

    // Pins WEB-HANDLER-BODYVALIDATION-12, WEB-HANDLER-BODYVALIDATION-4.
    @Test
    @DisplayName(
            "a member with a member-level @JsonDeserialize keeps its presence check: a missing required one is "
                    + "REQUIRED, a JSON null too")
    void customDeserializedMembersKeepThePresenceCheck(@TempDir Path dir) throws Exception {
        Route route = route(dir);

        Harness.CapturedResponse absent = route.post("/legacy", "{\"count\":\"7\"}");
        Harness.CapturedResponse explicitNull =
                route.post("/legacy", "{\"code\":null,\"count\":\"7\"}");

        assertThat(entries(absent))
                .extracting(e -> e.get("code"), e -> e.get("field"))
                .containsExactly(tuple("REQUIRED", "code"));
        assertThat(entries(explicitNull))
                .extracting(e -> e.get("code"), e -> e.get("field"))
                .containsExactly(tuple("REQUIRED", "code"));
    }

    // Pins WEB-HANDLER-BODYVALIDATION-12.
    @Test
    @DisplayName(
            "the int, short, BigInteger, Instant and long branches each answer INVALID_VALUE for a mismatch "
                    + "(a fraction, an out-of-range value, a non-date string) and accept a valid value")
    void integerAndInstantBranchesAreChecked(@TempDir Path dir) throws Exception {
        Route route = route(dir);
        String instant = "\"2020-01-02T03:04:05Z\"";

        Harness.CapturedResponse valid =
                route.post(
                        "/wide",
                        wide(
                                "1",
                                "2",
                                "123456789012345678901234567890",
                                instant,
                                "9223372036854775807"));

        assertThat(valid.status).isEqualTo(200);
        assertInvalidValueAt(route, wide("1.5", "2", "3", instant, "1"), "i");
        assertInvalidValueAt(route, wide("\"x\"", "2", "3", instant, "1"), "i");
        assertInvalidValueAt(route, wide("1", "40000", "3", instant, "1"), "s");
        assertInvalidValueAt(route, wide("1", "true", "3", instant, "1"), "s");
        assertInvalidValueAt(route, wide("1", "2", "1.5", instant, "1"), "big");
        assertInvalidValueAt(route, wide("1", "2", "\"3\"", instant, "1"), "big");
        assertInvalidValueAt(route, wide("1", "2", "3", "\"yesterday\"", "1"), "at");
        assertInvalidValueAt(route, wide("1", "2", "3", "5", "1"), "at");
        assertInvalidValueAt(route, wide("1", "2", "3", instant, "9223372036854775808"), "l");
    }

    @NotNull
    private static String wide(
            @NotNull String i,
            @NotNull String s,
            @NotNull String big,
            @NotNull String at,
            @NotNull String l) {
        return "{\"i\":"
                + i
                + ",\"s\":"
                + s
                + ",\"big\":"
                + big
                + ",\"at\":"
                + at
                + ",\"l\":"
                + l
                + "}";
    }

    private static void assertInvalidValueAt(
            @NotNull Route route, @NotNull String json, @NotNull String field) throws Exception {
        assertThat(entries(route.post("/wide", json)))
                .as(json)
                .extracting(e -> e.get("code"), e -> e.get("field"))
                .containsExactly(tuple("INVALID_VALUE", field));
    }

    // Guard: WEB-HANDLER-BODYVALIDATION-5.
    @Test
    @DisplayName(
            "guard: a top-level body of the wrong JSON shape stays 400 MALFORMED_REQUEST, for a DTO, a union "
                    + "and a List body")
    void topLevelWrongShapeStaysBadRequest(@TempDir Path dir) throws Exception {
        Route route = route(dir);

        Harness.CapturedResponse array = route.post("/hero", "[]");
        Harness.CapturedResponse string = route.post("/hero", "\"x\"");
        Harness.CapturedResponse number = route.post("/hero", "5");
        Harness.CapturedResponse object = route.post("/items", "{}");
        Harness.CapturedResponse union = route.post("/change", "[]");

        assertThat(List.of(array, string, number, object, union))
                .allSatisfy(response -> {
                    assertThat(response.status).isEqualTo(400);
                    assertThat(DispatcherGeneratorTest.bodyOf(response).get("code"))
                            .isEqualTo("MALFORMED_REQUEST");
                });
    }

    // Guard: WEB-HANDLER-BODYVALIDATION-5.
    @Test
    @DisplayName(
            "guard: malformed JSON stays 400 MALFORMED_REQUEST, even when it names a wrong-typed member")
    void malformedJsonStaysBadRequest(@TempDir Path dir) throws Exception {
        Route route = route(dir);

        Harness.CapturedResponse truncated =
                route.post("/hero", "{\"abilityScores\":{\"strength\":\"abc\"");
        Harness.CapturedResponse garbage = route.post("/hero", "not json");

        assertThat(List.of(truncated, garbage))
                .allSatisfy(response -> {
                    assertThat(response.status).isEqualTo(400);
                    assertThat(DispatcherGeneratorTest.bodyOf(response).get("code"))
                            .isEqualTo("MALFORMED_REQUEST");
                });
    }

    // Guard: WEB-HANDLER-BODYVALIDATION-9, WEB-HANDLER-BODYVALIDATION-12.
    @Test
    @DisplayName(
            "guard: a skipped DTO is not type-checked: a wrong-typed member is no INVALID_VALUE, the body fails "
                    + "to bind as a 400")
    void skippedDtoIsNotTypeChecked(@TempDir Path dir) throws Exception {
        Route route = route(dir);

        Harness.CapturedResponse response = route.post("/skipped", "{\"count\":\"abc\"}");

        assertThat(response.status).isEqualTo(400);
    }

    // Guard: WEB-HANDLER-BODYVALIDATION-12, WEB-HANDLER-FAILURECODES-4,
    // WEB-HANDLER-BODYVALIDATION-9 (the code already
    // lists INVALID_BODY for every checked DTO body, so this holds today and must stay).
    @Test
    @DisplayName(
            "guard: a route whose body DTO has only @Nullable members lists 422 among its failure codes and an "
                    + "INVALID_BODY 422 in its OpenAPI, as a Hero route does; the skipped DTO route lists neither")
    void allNullableDtoListsInvalidBodyAnd422(@TempDir Path dir) throws Exception {
        Map<String, KekropClass<?>> compiled = VariantsFixtures.compile(dir, sources());
        FragmentContext ctx =
                new FragmentContext(
                        VariantsFixtures.plainClassOf(compiled, CONTROLLER),
                        VariantsFixtures.neighborsOf(compiled, CONTROLLER));

        OpenApiFragmentGenerator.generate(ctx, HttpVerb.POST);
        RouteTable table =
                RouteTableBuilder.build(new ArrayList<>(compiled.values()), EngineLog.console());

        Map<String, Object> paths = asMap(ctx.fragment().get("paths"));
        assertThat(invalidBodyCodes(paths, "/prefs")).containsExactly("INVALID_BODY");
        assertThat(invalidBodyCodes(paths, "/hero")).containsExactly("INVALID_BODY");
        assertThat(asMap(asMap(asMap(paths.get("/skipped")).get("post")).get("responses")))
                .doesNotContainKey("422");
        assertThat(table.entries())
                .filteredOn(entry -> entry.path().equals("/prefs"))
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
    private static Map<String, String> sources() {
        Map<String, String> sources = new LinkedHashMap<>(VariantsFixtures.unionSources());
        sources.put(
                "com.example.AbilityScores",
                """
                package com.example;
                public record AbilityScores(int strength, int dexterity) {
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
                "com.example.Hero",
                """
                package com.example;
                import org.jetbrains.annotations.NotNull;
                import java.util.List;
                public record Hero(@NotNull String name, @NotNull AbilityScores abilityScores,
                                   @NotNull List<Item> items) {
                }
                """);
        sources.put(
                "com.example.Scalars",
                """
                package com.example;
                import org.jetbrains.annotations.NotNull;
                import org.jetbrains.annotations.Nullable;
                import java.time.LocalDate;
                public record Scalars(@NotNull String text, boolean flag, long big, double ratio,
                                      @NotNull LocalDate day, char letter, @Nullable Byte small) {
                }
                """);
        sources.put(
                "com.example.Tagged",
                """
                package com.example;
                import org.jetbrains.annotations.NotNull;
                import java.util.List;
                public record Tagged(@NotNull List<String> tags) {
                }
                """);
        sources.put(
                "com.example.Prefs",
                """
                package com.example;
                import org.jetbrains.annotations.Nullable;
                public record Prefs(@Nullable String theme, @Nullable Integer volume) {
                }
                """);
        sources.put(
                "com.example.Skipped",
                """
                package com.example;
                import com.fasterxml.jackson.annotation.JsonCreator;
                import com.fasterxml.jackson.annotation.JsonProperty;
                public record Skipped(int count) {
                    @JsonCreator
                    public Skipped(@JsonProperty("count") int count) {
                        this.count = count;
                    }
                }
                """);
        sources.put(
                "com.example.NumberAsText",
                """
                package com.example;
                import com.fasterxml.jackson.core.JsonParser;
                import com.fasterxml.jackson.databind.DeserializationContext;
                import com.fasterxml.jackson.databind.JsonDeserializer;
                public final class NumberAsText extends JsonDeserializer<String> {
                    @Override
                    public String deserialize(JsonParser p, DeserializationContext ctxt) throws java.io.IOException {
                        return "n" + p.getValueAsString();
                    }
                }
                """);
        sources.put(
                "com.example.TextAsInt",
                """
                package com.example;
                import com.fasterxml.jackson.core.JsonParser;
                import com.fasterxml.jackson.databind.DeserializationContext;
                import com.fasterxml.jackson.databind.JsonDeserializer;
                public final class TextAsInt extends JsonDeserializer<Integer> {
                    @Override
                    public Integer deserialize(JsonParser p, DeserializationContext ctxt) throws java.io.IOException {
                        return Integer.valueOf(p.getValueAsString());
                    }
                }
                """);
        sources.put(
                "com.example.Legacy",
                """
                package com.example;
                import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
                import org.jetbrains.annotations.NotNull;
                public record Legacy(@NotNull @JsonDeserialize(using = NumberAsText.class) String code,
                                     @JsonDeserialize(using = TextAsInt.class) int count) {
                }
                """);
        sources.put(
                "com.example.Wide",
                """
                package com.example;
                import org.jetbrains.annotations.NotNull;
                public record Wide(int i, short s, @NotNull java.math.BigInteger big, @NotNull java.time.Instant at,
                                   long l) {
                }
                """);
        sources.put(
                CONTROLLER,
                VariantsFixtures.controller(
                        "HeroController",
                        VariantsFixtures.postRoute("hero", "/hero", "Hero"),
                        VariantsFixtures.postRoute("scalars", "/scalars", "Scalars"),
                        VariantsFixtures.postRoute("tagged", "/tagged", "Tagged"),
                        VariantsFixtures.postRoute("items", "/items", "java.util.List<Item>"),
                        VariantsFixtures.postRoute("change", "/change", "Change"),
                        VariantsFixtures.postRoute("prefs", "/prefs", "Prefs"),
                        VariantsFixtures.postRoute("skipped", "/skipped", "Skipped"),
                        VariantsFixtures.postRoute("wide", "/wide", "Wide"),
                        """
                            @Post("/legacy")
                            public static @NotNull String legacy(@Body @NotNull Legacy body) {
                                return body.code() + ":" + body.count();
                            }
                        """));
        return sources;
    }

    @NotNull
    private static Route route(@NotNull Path dir) throws Exception {
        Map<String, KekropClass<?>> compiled = VariantsFixtures.compile(dir, sources());
        Harness harness = new Harness(dir);
        harness.addRealClassToUniverse(org.kekrop.web.core.json.KekropJsonParseException.class);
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

    @SuppressWarnings("unchecked")
    @NotNull
    private static List<Map<String, Object>> entries(@NotNull Harness.CapturedResponse response)
            throws Exception {
        assertThat(response.status).isEqualTo(422);
        assertThat(DispatcherGeneratorTest.bodyOf(response).get("code")).isEqualTo("INVALID_BODY");
        return (List<Map<String, Object>>) DispatcherGeneratorTest.bodyOf(response).get("errors");
    }
}
