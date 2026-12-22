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
import org.kekrop.web.handler.route.VariantsFixtures.FragmentContext;

/**
 * Task #964, the generated body check over enum-typed body members (WEB-HANDLER-BODYVALIDATION-11): real sources
 * with a coded enum {@code Skill} and an uncoded enum {@code Color} are compiled with the real {@code javac}, the
 * dispatcher is generated, every generated class passes the shared {@code ClassFile.verify} helper (inside the
 * harness) before it is loaded, and bodies are posted through the real runtime. Assertions are on the produced
 * answer (status, code, field, allowed, absence of {@code in}), never on how the runtime records the entry.
 */
class BodyEnumUnknownValueTest {

    private static final String CONTROLLER = "com.example.SkillController";
    private static final String EXTRA_CONTROLLER = "com.example.ExtraController";
    private static final List<String> SKILL_CODES =
            List.of("sleightOfHand", "skill.athletics", "PERCEPTION");
    private static final List<String> COLOR_NAMES = List.of("RED", "GREEN", "BLUE");

    // Pins WEB-HANDLER-BODYVALIDATION-11, WEB-HANDLER-BODYVALIDATION-4.
    @Test
    @DisplayName(
            "a body enum field with an unknown code answers 422 INVALID_BODY with UNKNOWN_VALUE at the field "
                    + "and the codes in declaration order, no in, and the route does not run")
    void unknownCodeInAFieldIsUnknownValue(@TempDir Path dir) throws Exception {
        Route route = route(dir);

        Harness.CapturedResponse response = route.post("/pick", "{\"skill\":\"juggling\"}");

        assertUnknownValue(response, "skill", SKILL_CODES);
    }

    // Pins WEB-HANDLER-BODYVALIDATION-11.
    @Test
    @DisplayName(
            "the Java name of a coded constant is not accepted: UNKNOWN_VALUE at the field, allowed lists codes")
    void javaNameOfACodedConstantIsUnknownValue(@TempDir Path dir) throws Exception {
        Route route = route(dir);

        Harness.CapturedResponse byName = route.post("/pick", "{\"skill\":\"SLEIGHT_OF_HAND\"}");
        Harness.CapturedResponse dottedByName = route.post("/pick", "{\"skill\":\"ATHLETICS\"}");

        assertUnknownValue(byName, "skill", SKILL_CODES);
        assertUnknownValue(dottedByName, "skill", SKILL_CODES);
    }

    // Pins WEB-HANDLER-BODYVALIDATION-11.
    @Test
    @DisplayName(
            "an unknown name of an enum without @Code is UNKNOWN_VALUE with allowed = the constant names")
    void unknownNameOfAnUncodedEnumListsTheNames(@TempDir Path dir) throws Exception {
        Route route = route(dir);

        Harness.CapturedResponse response = route.post("/shade", "{\"shade\":\"PURPLE\"}");

        assertUnknownValue(response, "shade", COLOR_NAMES);
    }

    // Pins WEB-HANDLER-BODYVALIDATION-11.
    @Test
    @DisplayName(
            "a JSON number, boolean, object or array in a body enum field is UNKNOWN_VALUE, never an ordinal")
    void nonStringValueIsUnknownValue(@TempDir Path dir) throws Exception {
        Route route = route(dir);

        Harness.CapturedResponse number = route.post("/pick", "{\"skill\":1}");
        Harness.CapturedResponse bool = route.post("/pick", "{\"skill\":true}");
        Harness.CapturedResponse object = route.post("/pick", "{\"skill\":{\"a\":1}}");
        Harness.CapturedResponse array = route.post("/pick", "{\"skill\":[\"sleightOfHand\"]}");
        Harness.CapturedResponse uncodedNumber = route.post("/shade", "{\"shade\":0}");

        assertUnknownValue(number, "skill", SKILL_CODES);
        assertUnknownValue(bool, "skill", SKILL_CODES);
        assertUnknownValue(object, "skill", SKILL_CODES);
        assertUnknownValue(array, "skill", SKILL_CODES);
        assertUnknownValue(uncodedNumber, "shade", COLOR_NAMES);
    }

    // Pins WEB-HANDLER-BODYVALIDATION-11, WEB-HANDLER-BODYVALIDATION-3.
    @Test
    @DisplayName(
            "an unknown value in a List element of enums is UNKNOWN_VALUE at the index path; valid elements add "
                    + "nothing")
    void unknownValueInAListOfEnumsIsAtTheIndexPath(@TempDir Path dir) throws Exception {
        Route route = route(dir);

        Harness.CapturedResponse response =
                route.post(
                        "/deck",
                        "{\"skills\":[\"sleightOfHand\",\"juggling\",\"PERCEPTION\",4],\"cards\":[]}");

        assertThat(entries(response))
                .extracting(e -> e.get("code"), e -> e.get("field"), e -> e.get("allowed"))
                .containsExactly(
                        tuple("UNKNOWN_VALUE", "skills.1", SKILL_CODES),
                        tuple("UNKNOWN_VALUE", "skills.3", SKILL_CODES));
        assertThat(entries(response)).noneMatch(e -> e.containsKey("in"));
    }

    // Pins WEB-HANDLER-BODYVALIDATION-11, WEB-HANDLER-BODYVALIDATION-3.
    @Test
    @DisplayName(
            "an unknown value in an enum field of a List element DTO is UNKNOWN_VALUE at items.1.kind")
    void unknownValueInAListElementDtoFieldIsAtTheIndexPath(@TempDir Path dir) throws Exception {
        Route route = route(dir);

        Harness.CapturedResponse response =
                route.post(
                        "/deck",
                        "{\"skills\":[],\"cards\":["
                                + "{\"kind\":\"sleightOfHand\",\"label\":\"a\"},"
                                + "{\"kind\":\"SLEIGHT_OF_HAND\",\"label\":\"b\"}]}");

        assertUnknownValue(response, "cards.1.kind", SKILL_CODES);
    }

    // Pins WEB-HANDLER-BODYVALIDATION-11, WEB-HANDLER-BODYVALIDATION-3.
    @Test
    @DisplayName(
            "an unknown value in an enum field of a nested DTO is UNKNOWN_VALUE at the nested path")
    void unknownValueInANestedDtoFieldIsAtTheNestedPath(@TempDir Path dir) throws Exception {
        Route route = route(dir);

        Harness.CapturedResponse response =
                route.post(
                        "/sheet",
                        "{\"main\":{\"kind\":\"sleightOfHand\",\"label\":\"a\"},\"pick\":{\"skill\":\"juggling\"}}");

        assertUnknownValue(response, "pick.skill", SKILL_CODES);
    }

    // Pins WEB-HANDLER-BODYVALIDATION-11, WEB-HANDLER-VARIANTS-7.
    @Test
    @DisplayName(
            "an unknown value in an enum member of a @Variants variant is UNKNOWN_VALUE at that member")
    void unknownValueInAVariantMemberIsUnknownValue(@TempDir Path dir) throws Exception {
        Route route = route(dir);

        Harness.CapturedResponse unknown =
                route.post("/edit", "{\"type\":\"skill\",\"skill\":\"juggling\"}");
        Harness.CapturedResponse number = route.post("/edit", "{\"type\":\"skill\",\"skill\":2}");
        Harness.CapturedResponse valid =
                route.post("/edit", "{\"type\":\"skill\",\"skill\":\"skill.athletics\"}");

        assertUnknownValue(unknown, "skill", SKILL_CODES);
        assertUnknownValue(number, "skill", SKILL_CODES);
        assertThat(valid.status).isEqualTo(200);
    }

    // Pins WEB-HANDLER-BODYVALIDATION-11, WEB-HANDLER-BODYVALIDATION-4.
    @Test
    @DisplayName(
            "a REQUIRED and two UNKNOWN_VALUE violations of one body answer together in encounter order")
    void requiredAndUnknownValueAnswerTogetherInEncounterOrder(@TempDir Path dir) throws Exception {
        Route route = route(dir);

        Harness.CapturedResponse response =
                route.post("/mixed", "{\"skill\":\"juggling\",\"shade\":7}");

        assertThat(entries(response))
                .extracting(e -> e.get("code"), e -> e.get("field"), e -> e.get("allowed"))
                .containsExactly(
                        tuple("REQUIRED", "name", null),
                        tuple("UNKNOWN_VALUE", "skill", SKILL_CODES),
                        tuple("UNKNOWN_VALUE", "shade", COLOR_NAMES),
                        tuple("REQUIRED", "note", null));
        assertThat(entries(response)).noneMatch(e -> e.containsKey("in"));
    }

    // Guard: WEB-HANDLER-BODYVALIDATION-5.
    @Test
    @DisplayName(
            "guard: a body that is not valid JSON stays 400, even when it names an unknown code")
    void malformedJsonStaysBadRequest(@TempDir Path dir) throws Exception {
        Route route = route(dir);

        Harness.CapturedResponse truncated = route.post("/pick", "{\"skill\":\"juggling\"");
        Harness.CapturedResponse garbage = route.post("/pick", "not json");

        assertThat(truncated.status).isEqualTo(400);
        assertThat(garbage.status).isEqualTo(400);
    }

    // Guard: WEB-HANDLER-BODYVALIDATION-11, WEB-HANDLER-BINDING-12.
    @Test
    @DisplayName(
            "guard: a valid code binds, by code for a coded constant and by name for an uncoded one")
    void aValidCodeBinds(@TempDir Path dir) throws Exception {
        Route route = route(dir);

        Harness.CapturedResponse coded = route.post("/pick", "{\"skill\":\"skill.athletics\"}");
        Harness.CapturedResponse byName = route.post("/pick", "{\"skill\":\"PERCEPTION\"}");
        Harness.CapturedResponse uncoded = route.post("/shade", "{\"shade\":\"GREEN\"}");

        assertThat(coded.status).isEqualTo(200);
        assertThat(new String(coded.body, StandardCharsets.UTF_8)).isEqualTo("\"ATHLETICS\"");
        assertThat(new String(byName.body, StandardCharsets.UTF_8)).isEqualTo("\"PERCEPTION\"");
        assertThat(new String(uncoded.body, StandardCharsets.UTF_8)).isEqualTo("\"GREEN\"");
    }

    // Guard: WEB-HANDLER-BODYVALIDATION-11, WEB-HANDLER-BODYVALIDATION-2.
    @Test
    @DisplayName(
            "guard: JSON null keeps today's rule: REQUIRED for a required enum member, accepted for @Nullable")
    void jsonNullKeepsTheNullabilityRule(@TempDir Path dir) throws Exception {
        Route route = route(dir);

        Harness.CapturedResponse required = route.post("/pick", "{\"skill\":null}");
        Harness.CapturedResponse nullable = route.post("/maybe", "{\"skill\":null}");
        Harness.CapturedResponse absent = route.post("/maybe", "{}");

        assertThat(entries(required))
                .extracting(e -> e.get("code"), e -> e.get("field"), e -> e.get("allowed"))
                .containsExactly(tuple("REQUIRED", "skill", null));
        assertThat(nullable.status).isEqualTo(200);
        assertThat(absent.status).isEqualTo(200);
    }

    // Pins WEB-HANDLER-BODYVALIDATION-11.
    @Test
    @DisplayName(
            "a present @Nullable enum member with an unknown value is UNKNOWN_VALUE: nullability only excuses "
                    + "absence and JSON null")
    void unknownValueInANullableMemberIsUnknownValue(@TempDir Path dir) throws Exception {
        Route route = route(dir);

        Harness.CapturedResponse response = route.post("/maybe", "{\"skill\":\"juggling\"}");

        assertUnknownValue(response, "skill", SKILL_CODES);
    }

    // Guard: WEB-HANDLER-BODYVALIDATION-11 (the OpenAPI enum is unchanged).
    @Test
    @DisplayName(
            "guard: the OpenAPI fragment of a body with enum members is byte-identical to the golden, so each "
                    + "member keeps its enum")
    void openApiFragmentOfEnumMembersIsUnchanged(@TempDir Path dir) throws Exception {
        Map<String, KekropClass<?>> compiled = VariantsFixtures.compile(dir, sources());
        FragmentContext ctx =
                new FragmentContext(
                        VariantsFixtures.plainClassOf(compiled, CONTROLLER),
                        VariantsFixtures.neighborsOf(compiled, CONTROLLER));

        OpenApiFragmentGenerator.generate(ctx, HttpVerb.POST);

        assertThat(ctx.rawFragment())
                .isEqualTo(VariantsOpenApiTest.golden("body-enum-openapi-fragment.json"));
    }

    // Pins WEB-HANDLER-BODYVALIDATION-11, WEB-HANDLER-BODYVALIDATION-3.
    @Test
    @DisplayName(
            "a List of enums as the root body: an unknown element is UNKNOWN_VALUE at its index; valid binds")
    void unknownElementOfARootListOfEnumsIsAtTheIndex(@TempDir Path dir) throws Exception {
        Route route = extraRoute(dir);

        Harness.CapturedResponse unknown =
                route.post("/skills", "[\"sleightOfHand\",\"juggling\",\"PERCEPTION\"]");
        Harness.CapturedResponse number = route.post("/skills", "[\"sleightOfHand\",3]");
        Harness.CapturedResponse valid =
                route.post("/skills", "[\"sleightOfHand\",\"skill.athletics\"]");

        assertUnknownValue(unknown, "1", SKILL_CODES);
        assertUnknownValue(number, "1", SKILL_CODES);
        assertThat(valid.status).isEqualTo(200);
        assertThat(new String(valid.body, StandardCharsets.UTF_8)).isEqualTo("\"ok\"");
    }

    // Pins WEB-HANDLER-BODYVALIDATION-11, WEB-HANDLER-BODYVALIDATION-3.
    @Test
    @DisplayName(
            "an enum reached through a generic DTO Page<Skill> is checked: unknown code at items.0")
    void unknownValueInAGenericDtoMemberIsAtItsPath(@TempDir Path dir) throws Exception {
        Route route = extraRoute(dir);

        Harness.CapturedResponse unknown =
                route.post("/page", "{\"items\":[\"juggling\",\"PERCEPTION\"]}");
        Harness.CapturedResponse javaName =
                route.post("/page", "{\"items\":[\"sleightOfHand\",\"ATHLETICS\"]}");
        Harness.CapturedResponse valid =
                route.post("/page", "{\"items\":[\"sleightOfHand\",\"PERCEPTION\"]}");

        assertUnknownValue(unknown, "items.0", SKILL_CODES);
        assertUnknownValue(javaName, "items.1", SKILL_CODES);
        assertThat(valid.status).isEqualTo(200);
    }

    // Pins WEB-HANDLER-BODYVALIDATION-11, WEB-HANDLER-BINDING-12.
    @Test
    @DisplayName(
            "a valid code holding a quote, a backslash and a non-ASCII character binds and is not refused, "
                    + "while the Java name is refused listing the codes verbatim")
    void aCodeNeedingEscapingBindsWhenValid(@TempDir Path dir) throws Exception {
        Route route = extraRoute(dir);
        String code = "a\"b\\c é";

        Harness.CapturedResponse valid = route.post("/odd", "{\"odd\":\"a\\\"b\\\\c é\"}");
        Harness.CapturedResponse plain = route.post("/odd", "{\"odd\":\"PLAIN\"}");
        Harness.CapturedResponse refused = route.post("/odd", "{\"odd\":\"QUOTED\"}");

        assertThat(valid.status).isEqualTo(200);
        assertThat(new String(valid.body, StandardCharsets.UTF_8)).isEqualTo("\"QUOTED\"");
        assertThat(new String(plain.body, StandardCharsets.UTF_8)).isEqualTo("\"PLAIN\"");
        assertUnknownValue(refused, "odd", List.of(code, "PLAIN"));
    }

    // === fixtures
    // ========================================================================================

    /** The sources of the extra routes: a root List body, a generic DTO and an enum whose code needs escaping. */
    @NotNull
    private static Map<String, String> extraSources() {
        Map<String, String> sources = new LinkedHashMap<>(sources());
        sources.remove(CONTROLLER);
        sources.put(
                "com.example.Page",
                """
                package com.example;
                import org.jetbrains.annotations.NotNull;
                import java.util.List;
                public record Page<T>(@NotNull List<T> items) {
                }
                """);
        sources.put(
                "com.example.Odd",
                """
                package com.example;
                import org.kekrop.enum_.code.Code;
                public enum Odd {
                    @Code("a\\"b\\\\c é") QUOTED,
                    PLAIN
                }
                """);
        sources.put(
                "com.example.Spell",
                """
                package com.example;
                import org.jetbrains.annotations.NotNull;
                public record Spell(@NotNull Odd odd) {
                }
                """);
        sources.put(
                EXTRA_CONTROLLER,
                VariantsFixtures.controller(
                        "ExtraController",
                        VariantsFixtures.postRoute("skills", "/skills", "java.util.List<Skill>"),
                        VariantsFixtures.postRoute("page", "/page", "Page<Skill>"),
                        echoRoute("odd", "/odd", "Spell", "body.odd().name()")));
        return sources;
    }

    @NotNull
    private static Route extraRoute(@NotNull Path dir) throws Exception {
        Map<String, KekropClass<?>> compiled = VariantsFixtures.compile(dir, extraSources());
        Harness harness = new Harness(dir);
        harness.addRealClassToUniverse(org.kekrop.web.core.json.KekropJsonParseException.class);
        harness.generate(
                VariantsFixtures.plainClassOf(compiled, EXTRA_CONTROLLER),
                HttpVerb.POST,
                VariantsFixtures.neighborsOf(compiled, EXTRA_CONTROLLER));
        harness.buildWriteAndVerifyGenerated();
        harness.loadAll();
        return new Route(harness, EXTRA_CONTROLLER + "$PostKekropRegistrar");
    }

    @NotNull
    private static Map<String, String> sources() {
        Map<String, String> sources = new LinkedHashMap<>();
        sources.put(
                "com.example.Skill",
                """
                package com.example;
                import org.kekrop.enum_.code.Code;
                public enum Skill {
                    @Code("sleightOfHand") SLEIGHT_OF_HAND,
                    @Code("skill.athletics") ATHLETICS,
                    PERCEPTION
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
                "com.example.Pick",
                """
                package com.example;
                import org.jetbrains.annotations.NotNull;
                public record Pick(@NotNull Skill skill) {
                }
                """);
        sources.put(
                "com.example.Shade",
                """
                package com.example;
                import org.jetbrains.annotations.NotNull;
                public record Shade(@NotNull Color shade) {
                }
                """);
        sources.put(
                "com.example.Maybe",
                """
                package com.example;
                import org.jetbrains.annotations.Nullable;
                public record Maybe(@Nullable Skill skill) {
                }
                """);
        sources.put(
                "com.example.Card",
                """
                package com.example;
                import org.jetbrains.annotations.NotNull;
                public record Card(@NotNull Skill kind, @NotNull String label) {
                }
                """);
        sources.put(
                "com.example.Deck",
                """
                package com.example;
                import org.jetbrains.annotations.NotNull;
                import java.util.List;
                public record Deck(@NotNull List<Skill> skills, @NotNull List<Card> cards) {
                }
                """);
        sources.put(
                "com.example.Sheet",
                """
                package com.example;
                import org.jetbrains.annotations.NotNull;
                public record Sheet(@NotNull Card main, @NotNull Pick pick) {
                }
                """);
        sources.put(
                "com.example.Mixed",
                """
                package com.example;
                import org.jetbrains.annotations.NotNull;
                public record Mixed(@NotNull String name, @NotNull Skill skill, @NotNull Color shade,
                                    @NotNull String note) {
                }
                """);
        sources.put(
                "com.example.Edit",
                """
                package com.example;
                import org.kekrop.web.Variants;
                @Variants(by = "type")
                public sealed interface Edit permits SetSkill, SetName {
                }
                """);
        sources.put(
                "com.example.SetSkill",
                """
                package com.example;
                import org.jetbrains.annotations.NotNull;
                import org.kekrop.web.Variant;
                @Variant("skill")
                public record SetSkill(@NotNull Skill skill) implements Edit {
                }
                """);
        sources.put(
                "com.example.SetName",
                """
                package com.example;
                import org.jetbrains.annotations.NotNull;
                import org.kekrop.web.Variant;
                @Variant("name")
                public record SetName(@NotNull String value) implements Edit {
                }
                """);
        sources.put(
                CONTROLLER,
                VariantsFixtures.controller(
                        "SkillController",
                        echoRoute("pick", "/pick", "Pick", "body.skill().name()"),
                        echoRoute("shade", "/shade", "Shade", "body.shade().name()"),
                        VariantsFixtures.postRoute("maybe", "/maybe", "Maybe"),
                        VariantsFixtures.postRoute("deck", "/deck", "Deck"),
                        VariantsFixtures.postRoute("sheet", "/sheet", "Sheet"),
                        VariantsFixtures.postRoute("mixed", "/mixed", "Mixed"),
                        VariantsFixtures.postRoute("edit", "/edit", "Edit")));
        return sources;
    }

    /** A POST route answering the String {@code expression} over its body. */
    @NotNull
    private static String echoRoute(
            @NotNull String methodName,
            @NotNull String path,
            @NotNull String bodyType,
            @NotNull String expression) {
        return "    @Post(\""
                + path
                + "\")\n"
                + "    public static @NotNull String "
                + methodName
                + "(@Body @NotNull "
                + bodyType
                + " body) {\n"
                + "        return "
                + expression
                + ";\n    }\n";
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

    /**
     * The answer is the one 422 INVALID_BODY whose only entry is the UNKNOWN_VALUE of {@code field} with exactly
     * {@code allowed} and no {@code in}; a route that ran would have answered 200, so this also shows it did not.
     */
    private static void assertUnknownValue(
            @NotNull Harness.CapturedResponse response,
            @NotNull String field,
            @NotNull List<String> allowed)
            throws Exception {
        List<Map<String, Object>> entries = entries(response);
        assertThat(entries)
                .extracting(e -> e.get("code"), e -> e.get("field"), e -> e.get("allowed"))
                .containsExactly(tuple("UNKNOWN_VALUE", field, allowed));
        assertThat(entries).noneMatch(e -> e.containsKey("in"));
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
