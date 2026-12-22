package org.kekrop.web.handler.route;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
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
 * Task #998, the generated body check of a {@code @StrictBody} body (WEB-HANDLER-STRICTBODY-1 to
 * WEB-HANDLER-STRICTBODY-6): real sources are compiled with the real {@code javac}, the dispatcher is generated,
 * every generated class passes the shared {@code ClassFile.verify} helper (inside the harness) before it is loaded,
 * and bodies are posted through the real runtime. Assertions are on the produced answer (status, code, field, the
 * absence of {@code in} and {@code allowed}), never on how the runtime records an entry; a route that ran would
 * have answered 200, so a 422 also shows it did not.
 */
class StrictBodyCheckTest {

    private static final String CONTROLLER = "com.example.StrictController";
    private static final String BAD_CONTROLLER = "com.example.BadController";
    private static final String GATED_CONTROLLER = "com.example.GatedController";

    // === where strictness applies
    // ===========================================================================

    // Pins WEB-HANDLER-STRICTBODY-1, WEB-HANDLER-STRICTBODY-2, WEB-HANDLER-STRICTBODY-3,
    // WEB-HANDLER-BODYVALIDATION-4.
    @Test
    @DisplayName(
            "a strict body with a misspelled member and an undeclared member of a nested DTO answers one 422 "
                    + "INVALID_BODY: name REQUIRED, nmae and address.zip UNKNOWN_MEMBER, in encounter order")
    void strictBodyReportsRequiredAndEveryUnknownMemberInOneAnswer(@TempDir Path dir)
            throws Exception {
        Route route = route(dir);

        Harness.CapturedResponse response =
                route.post(
                        "/entry",
                        "{\"nmae\": \"Elf\", \"address\": {\"city\": \"x\", \"zip\": 1}}");

        assertThat(entries(response))
                .extracting(e -> e.get("code"), e -> e.get("field"))
                .containsExactly(
                        tuple("REQUIRED", "name"),
                        tuple("UNKNOWN_MEMBER", "nmae"),
                        tuple("UNKNOWN_MEMBER", "address.zip"));
        assertThat(entries(response))
                .noneMatch(e -> e.containsKey("in") || e.containsKey("allowed"));
    }

    // Guard: WEB-HANDLER-STRICTBODY-1 (an unmarked body is checked tolerantly, as before).
    @Test
    @DisplayName(
            "guard: the same Address as the body of an unmarked route accepts the member zip as today")
    void unmarkedBodyOfTheSameTypeStaysTolerant(@TempDir Path dir) throws Exception {
        Route route = route(dir);

        Harness.CapturedResponse response = route.post("/address", "{\"city\": \"x\", \"zip\": 1}");

        assertThat(response.status).isEqualTo(200);
    }

    // Pins WEB-HANDLER-STRICTBODY-1, WEB-HANDLER-STRICTBODY-3.
    @Test
    @DisplayName("a strict body whose members are all declared is accepted and reaches the route")
    void strictBodyWithOnlyDeclaredMembersIsAccepted(@TempDir Path dir) throws Exception {
        Route route = route(dir);

        Harness.CapturedResponse response =
                route.post("/entry", "{\"name\": \"Elf\", \"address\": {\"city\": \"x\"}}");

        assertThat(response.status).isEqualTo(200);
    }

    // Pins WEB-HANDLER-STRICTBODY-1, WEB-HANDLER-STRICTBODY-2.
    @Test
    @DisplayName(
            "strictness covers every DTO below the marked type: an unknown member of a List element is "
                    + "UNKNOWN_MEMBER at the index path")
    void strictnessReachesListElements(@TempDir Path dir) throws Exception {
        Route route = route(dir);

        Harness.CapturedResponse response =
                route.post(
                        "/bag",
                        "{\"addresses\": [{\"city\": \"a\"}, {\"city\": \"b\", \"zip\": 2}]}");

        assertUnknownMembers(response, "addresses.1.zip");
    }

    // Pins WEB-HANDLER-STRICTBODY-1.
    @Test
    @DisplayName(
            "a root List body of a strict type passes strictness to its elements: UNKNOWN_MEMBER at the index path")
    void rootListOfAStrictTypeIsStrictPerElement(@TempDir Path dir) throws Exception {
        Route route = route(dir);

        Harness.CapturedResponse response =
                route.post(
                        "/entries",
                        "[{\"name\": \"a\", \"address\": {\"city\": \"x\"}}, "
                                + "{\"name\": \"b\", \"address\": {\"city\": \"y\"}, \"extra\": true}]");

        assertUnknownMembers(response, "1.extra");
    }

    // Pins WEB-HANDLER-STRICTBODY-1.
    @Test
    @DisplayName(
            "a marker on a nested type only makes that node strict, never the unmarked type above it")
    void markerOnANestedTypeDoesNotMakeTheTypeAboveStrict(@TempDir Path dir) throws Exception {
        Route route = route(dir);

        Harness.CapturedResponse response =
                route.post("/outer", "{\"inner\": {\"a\": \"x\", \"x\": 1}, \"extra\": 3}");

        assertUnknownMembers(response, "inner.x");
    }

    // Pins WEB-HANDLER-STRICTBODY-1, WEB-HANDLER-STRICTBODY-2.
    @Test
    @DisplayName(
            "a strict marker above an unmarked union reaches the selected variant: UNKNOWN_MEMBER at the "
                    + "member path; the same union in an unmarked body stays tolerant")
    void strictnessReachesAnUnmarkedUnionBelowTheMarker(@TempDir Path dir) throws Exception {
        Route route = route(dir);

        Harness.CapturedResponse strict =
                route.post(
                        "/strict-plan",
                        "{\"plan\": {\"type\": \"walk\", \"to\": \"x\", \"bad\": 1}}");
        Harness.CapturedResponse loose =
                route.post(
                        "/loose-plan",
                        "{\"plan\": {\"type\": \"walk\", \"to\": \"x\", \"bad\": 1}}");

        assertUnknownMembers(strict, "plan.bad");
        assertThat(loose.status).isEqualTo(200);
    }

    // === what is unknown
    // ====================================================================================

    // Pins WEB-HANDLER-STRICTBODY-2, WEB-HANDLER-VARIANTS-6.
    @Test
    @DisplayName(
            "a strict union accepts its discriminator and refuses a member of another variant (add.inventory "
                    + "carrying name) as UNKNOWN_MEMBER")
    void strictUnionAcceptsItsDiscriminatorAndRefusesAnotherVariantsMember(@TempDir Path dir)
            throws Exception {
        Route route = route(dir);

        Harness.CapturedResponse valid =
                route.post("/op", "{\"type\": \"add.inventory\", \"item\": \"rope\"}");
        Harness.CapturedResponse foreign =
                route.post(
                        "/op",
                        "{\"type\": \"add.inventory\", \"item\": \"rope\", \"name\": \"Elf\"}");

        assertThat(valid.status)
                .as("the discriminator is a declared member of the variant it selects")
                .isEqualTo(200);
        assertUnknownMembers(foreign, "name");
    }

    // Pins WEB-HANDLER-STRICTBODY-2, WEB-HANDLER-STRICTBODY-3, WEB-HANDLER-VARIANTS-6.
    @Test
    @DisplayName(
            "a strict union reports an unknown member together with a missing required member of its variant, "
                    + "and an unknown tag stays UNKNOWN_VALUE")
    void strictUnionKeepsItsOtherEntries(@TempDir Path dir) throws Exception {
        Route route = route(dir);

        Harness.CapturedResponse missingAndUnknown =
                route.post("/op", "{\"type\": \"rename\", \"nmae\": \"Elf\"}");
        Harness.CapturedResponse unknownTag = route.post("/op", "{\"type\": \"dance\"}");

        assertThat(entries(missingAndUnknown))
                .extracting(e -> e.get("code"), e -> e.get("field"))
                .containsExactly(tuple("REQUIRED", "name"), tuple("UNKNOWN_MEMBER", "nmae"));
        assertThat(entries(unknownTag))
                .extracting(e -> e.get("code"), e -> e.get("field"))
                .containsExactly(tuple("UNKNOWN_VALUE", "type"));
    }

    // Pins WEB-HANDLER-STRICTBODY-2, WEB-HANDLER-BODYVALIDATION-8.
    @Test
    @DisplayName(
            "a strict DTO accepts the names Jackson binds (the @JsonNaming snake_case name, a @JsonAlias, a "
                    + "@JsonProperty name)")
    void strictDtoAcceptsEveryNameJacksonBinds(@TempDir Path dir) throws Exception {
        Route route = route(dir);

        Harness.CapturedResponse snake = route.post("/names", "{\"first_name\": \"a\"}");
        Harness.CapturedResponse alias =
                route.post("/names", "{\"first_name\": \"a\", \"nick\": \"b\"}");
        Harness.CapturedResponse secondAlias =
                route.post("/names", "{\"first_name\": \"a\", \"handle\": \"b\"}");
        Harness.CapturedResponse primary =
                route.post(
                        "/names",
                        "{\"first_name\": \"a\", \"nick_name\": \"b\", " + "\"ID\": \"c\"}");

        assertThat(snake.status).isEqualTo(200);
        assertThat(alias.status).isEqualTo(200);
        assertThat(secondAlias.status).isEqualTo(200);
        assertThat(primary.status).isEqualTo(200);
    }

    // Pins WEB-HANDLER-STRICTBODY-2, WEB-HANDLER-BODYVALIDATION-8.
    @Test
    @DisplayName(
            "a strict DTO under @JsonNaming reports the Java name it does not bind by, and the name of a "
                    + "@JsonIgnore'd member, as sent")
    void strictDtoReportsTheJavaNameAndAnIgnoredMembersName(@TempDir Path dir) throws Exception {
        Route route = route(dir);

        Harness.CapturedResponse response =
                route.post(
                        "/names",
                        "{\"firstName\": \"a\", \"first_name\": \"a\", \"secret\": \"s\"}");

        assertUnknownMembers(response, "firstName", "secret");
    }

    // Pins WEB-HANDLER-STRICTBODY-2.
    @Test
    @DisplayName(
            "a name listed in a class-level @JsonIgnoreProperties is not unknown; another undeclared name is")
    void jsonIgnorePropertiesNamesAreNotUnknown(@TempDir Path dir) throws Exception {
        Route route = route(dir);

        Harness.CapturedResponse listed =
                route.post("/legacy", "{\"name\": \"a\", \"legacy\": 1, \"old\": 2}");
        Harness.CapturedResponse other =
                route.post("/legacy", "{\"name\": \"a\", \"legacy\": 1, \"newer\": 2}");

        assertThat(listed.status).isEqualTo(200);
        assertUnknownMembers(other, "newer");
    }

    // Pins WEB-HANDLER-STRICTBODY-2, WEB-HANDLER-STRICTBODY-3.
    @Test
    @DisplayName(
            "every undeclared member is reported, repeated spellings of one name included, in encounter order")
    void everyUnknownMemberIsReportedInEncounterOrder(@TempDir Path dir) throws Exception {
        Route route = route(dir);

        Harness.CapturedResponse strict =
                route.post(
                        "/entry",
                        "{\"zzz\": 1, \"name\": \"n\", \"aaa\": 2, \"address\": {\"mmm\": 3, \"city\": \"c\", \"bbb\": 4}}");

        assertUnknownMembers(strict, "zzz", "aaa", "address.mmm", "address.bbb");
    }

    // === an interceptor's body
    // ==============================================================================

    // Pins WEB-HANDLER-STRICTBODY-1, WEB-HANDLER-STRICTBODY-2, WEB-HANDLER-STRICTBODY-3,
    // WEB-HANDLER-BODYVALIDATION-7.
    @Test
    @DisplayName(
            "an interceptor's before(...) binding a @StrictBody body: an undeclared member answers 422 "
                    + "INVALID_BODY with UNKNOWN_MEMBER, and neither before(...) nor the route runs; a declared body passes")
    void strictBodyOfAnInterceptorIsCheckedBeforeItRuns(@TempDir Path dir) throws Exception {
        Map<String, KekropClass<?>> compiled = VariantsFixtures.compile(dir, interceptorSources());
        Harness harness = new Harness(dir);
        harness.addRealClassToUniverse(org.kekrop.web.core.json.KekropJsonParseException.class);
        harness.generate(
                VariantsFixtures.plainClassOf(compiled, GATED_CONTROLLER),
                HttpVerb.POST,
                VariantsFixtures.neighborsOf(compiled, GATED_CONTROLLER));
        harness.buildWriteAndVerifyGenerated();
        harness.loadAll();
        Route route = new Route(harness, GATED_CONTROLLER + "$PostKekropRegistrar");

        Harness.CapturedResponse refused =
                route.post("/gated", "{\"token\": \"t\", \"tokne\": \"x\"}");
        int callsAfterRefused =
                harness.readStaticIntField("com.example.GateInterceptor", "beforeCalls");
        Harness.CapturedResponse valid = route.post("/gated", "{\"token\": \"t\"}");
        int callsAfterValid =
                harness.readStaticIntField("com.example.GateInterceptor", "beforeCalls");

        // a route that ran would have answered 200, so the 422 also shows it did not run
        assertUnknownMembers(refused, "tokne");
        assertThat(callsAfterRefused).as("before(...) must not run for a refused body").isZero();
        assertThat(valid.status).isEqualTo(200);
        assertThat(callsAfterValid).isEqualTo(1);
    }

    // Pins WEB-HANDLER-STRICTBODY-3, WEB-HANDLER-BODYVALIDATION-12.
    @Test
    @DisplayName(
            "in a strict node the INVALID_VALUE of a wrong-typed scalar, DTO, List and union member comes before "
                    + "the node's UNKNOWN_MEMBER entries: own entries, then unknown members, then children")
    void typeEntriesOfStructuredMembersPrecedeUnknownMembers(@TempDir Path dir) throws Exception {
        Route route = route(dir);

        Harness.CapturedResponse response =
                route.post(
                        "/mix",
                        "{\"nmae\": 1, \"count\": \"x\", \"address\": 5, \"items\": {}, \"plan\": 7, \"extra\": true}");

        assertThat(entries(response))
                .extracting(e -> e.get("code"), e -> e.get("field"))
                .containsExactly(
                        tuple("REQUIRED", "name"),
                        tuple("INVALID_VALUE", "count"),
                        tuple("INVALID_VALUE", "address"),
                        tuple("INVALID_VALUE", "items"),
                        tuple("INVALID_VALUE", "plan"),
                        tuple("UNKNOWN_MEMBER", "nmae"),
                        tuple("UNKNOWN_MEMBER", "extra"));
    }

    // === the answer
    // =========================================================================================

    // Guard: WEB-HANDLER-STRICTBODY-3 (every other rule is unchanged).
    @Test
    @DisplayName(
            "guard: a JSON null required member of a strict body is still REQUIRED and a malformed body is still 400")
    void otherRulesOfAStrictBodyAreUnchanged(@TempDir Path dir) throws Exception {
        Route route = route(dir);

        Harness.CapturedResponse nullMember =
                route.post("/entry", "{\"name\": \"n\", \"address\": null}");
        Harness.CapturedResponse malformed = route.post("/entry", "{\"nmae\": ");

        assertThat(entries(nullMember))
                .extracting(e -> e.get("code"), e -> e.get("field"))
                .containsExactly(tuple("REQUIRED", "address"));
        assertThat(malformed.status).isEqualTo(400);
    }

    // === OpenAPI and failure codes
    // ==========================================================================

    // Pins WEB-HANDLER-STRICTBODY-5, WEB-HANDLER-STRICTBODY-6.
    @Test
    @DisplayName(
            "a strict body route lists a 422 whose codes carry INVALID_BODY, and the schemas gain no "
                    + "additionalProperties")
    void strictRouteListsInvalidBodyAndSchemasAreUnchanged(@TempDir Path dir) throws Exception {
        Map<String, KekropClass<?>> compiled = VariantsFixtures.compile(dir, sources());
        FragmentContext ctx =
                new FragmentContext(
                        VariantsFixtures.plainClassOf(compiled, CONTROLLER),
                        VariantsFixtures.neighborsOf(compiled, CONTROLLER));

        OpenApiFragmentGenerator.generate(ctx, HttpVerb.POST);
        Map<String, Object> fragment = VariantsFixtures.parseJson(ctx.rawFragment());

        assertThat(ctx.rawFragment())
                .contains("INVALID_BODY")
                .doesNotContain("additionalProperties");
        Map<String, Object> paths = VariantsFixtures.asMap(fragment.get("paths"));
        Map<String, Object> responses =
                VariantsFixtures.asMap(
                        VariantsFixtures.asMap(
                                        VariantsFixtures.asMap(paths.get("/entry")).get("post"))
                                .get("responses"));
        assertThat(responses).containsKey("422");
    }

    // === build errors
    // =======================================================================================

    // Pins WEB-HANDLER-STRICTBODY-4, WEB-HANDLER-BODYVALIDATION-9.
    @Test
    @DisplayName(
            "BUILD ERROR: strictness reaching a DTO with @JsonAnySetter fails the build naming the route, the "
                    + "type and the rule")
    void strictnessReachingAnAnySetterDtoIsABuildError(@TempDir Path dir) throws Exception {
        Map<String, String> sources =
                badSources(
                        """
                        package com.example;
                        import com.fasterxml.jackson.annotation.JsonAnySetter;
                        import org.jetbrains.annotations.NotNull;
                        public class Anything {
                            @NotNull
                            public String name;
                            @JsonAnySetter
                            public void extra(String key, Object value) {
                            }
                        }
                        """,
                        "Anything",
                        "@StrictBody record Holder(@NotNull Anything anything) {}");

        assertBuildError(dir, sources, "com.example.Anything");
    }

    // Pins WEB-HANDLER-STRICTBODY-4, WEB-HANDLER-BODYVALIDATION-9.
    @Test
    @DisplayName(
            "BUILD ERROR: a @StrictBody type that itself cannot be modelled (@JsonUnwrapped) fails the build "
                    + "naming the route, the type and the rule")
    void strictTypeThatIsNotModelledIsABuildError(@TempDir Path dir) throws Exception {
        Map<String, String> sources = new LinkedHashMap<>();
        sources.put(
                "com.example.Inner",
                """
                package com.example;
                import org.jetbrains.annotations.NotNull;
                public class Inner {
                    @NotNull
                    public String city;
                }
                """);
        sources.put(
                "com.example.Holder",
                """
                package com.example;
                import com.fasterxml.jackson.annotation.JsonUnwrapped;
                import org.jetbrains.annotations.NotNull;
                import org.kekrop.web.StrictBody;
                @StrictBody
                public class Holder {
                    @NotNull
                    public String id;
                    @NotNull
                    @JsonUnwrapped
                    public Inner inner;
                }
                """);
        sources.put(
                BAD_CONTROLLER,
                VariantsFixtures.controller(
                        "BadController", VariantsFixtures.postRoute("create", "/bad", "Holder")));

        assertBuildError(dir, sources, "com.example.Holder");
    }

    // Pins WEB-HANDLER-STRICTBODY-4, WEB-HANDLER-BODYVALIDATION-9.
    @Test
    @DisplayName(
            "BUILD ERROR: strictness reaching a DTO with a custom @JsonNaming strategy fails the build naming "
                    + "the route, the type and the rule")
    void strictnessReachingACustomNamingDtoIsABuildError(@TempDir Path dir) throws Exception {
        Map<String, String> sources =
                badSources(
                        """
                        package com.example;
                        import com.fasterxml.jackson.databind.PropertyNamingStrategies;
                        import com.fasterxml.jackson.databind.annotation.JsonNaming;
                        import org.jetbrains.annotations.NotNull;
                        @JsonNaming(Custom.Naming.class)
                        public class Custom {
                            public static class Naming extends PropertyNamingStrategies.NamingBase {
                                @Override
                                public String translate(String propertyName) {
                                    return "x_" + propertyName;
                                }
                            }
                            @NotNull
                            public String name;
                        }
                        """,
                        "Custom",
                        "@StrictBody record Holder(@NotNull Custom custom) {}");

        assertBuildError(dir, sources, "com.example.Custom");
    }

    // Pins WEB-HANDLER-STRICTBODY-4, WEB-HANDLER-BODYVALIDATION-9.
    @Test
    @DisplayName(
            "BUILD ERROR: strictness reaching a DTO with a custom @JsonDeserialize fails the build naming "
                    + "the route, the type and the rule")
    void strictnessReachingACustomDeserializerDtoIsABuildError(@TempDir Path dir) throws Exception {
        Map<String, String> sources =
                badSources(
                        """
                        package com.example;
                        import com.fasterxml.jackson.core.JsonParser;
                        import com.fasterxml.jackson.databind.DeserializationContext;
                        import com.fasterxml.jackson.databind.JsonDeserializer;
                        import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
                        import org.jetbrains.annotations.NotNull;
                        @JsonDeserialize(using = Hand.Des.class)
                        public class Hand {
                            @NotNull
                            public String name;
                            public static class Des extends JsonDeserializer<Hand> {
                                @Override
                                public Hand deserialize(JsonParser parser, DeserializationContext context)
                                        throws java.io.IOException {
                                    return new Hand();
                                }
                            }
                        }
                        """,
                        "Hand",
                        "@StrictBody record Holder(@NotNull Hand hand) {}");

        assertBuildError(dir, sources, "com.example.Hand");
    }

    // Pins WEB-HANDLER-STRICTBODY-4.
    @Test
    @DisplayName(
            "BUILD ERROR: a @StrictBody type that also carries @JsonIgnoreProperties(ignoreUnknown = true) "
                    + "fails the build naming the route, the type and the rule")
    void strictTypeWithIgnoreUnknownIsABuildError(@TempDir Path dir) throws Exception {
        Map<String, String> sources = new LinkedHashMap<>();
        sources.put(
                "com.example.Contradiction",
                """
                package com.example;
                import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
                import org.jetbrains.annotations.NotNull;
                import org.kekrop.web.StrictBody;
                @StrictBody
                @JsonIgnoreProperties(ignoreUnknown = true)
                public record Contradiction(@NotNull String name) {
                }
                """);
        sources.put(
                BAD_CONTROLLER,
                VariantsFixtures.controller(
                        "BadController",
                        VariantsFixtures.postRoute("create", "/bad", "Contradiction")));

        assertBuildError(dir, sources, "com.example.Contradiction");
    }

    // Pins WEB-HANDLER-STRICTBODY-4.
    @Test
    @DisplayName(
            "BUILD ERROR: @StrictBody on a type that is neither a DTO nor a @Variants interface, reached as "
                    + "a body member, fails the build naming the route, the type and the rule")
    void strictMarkerOnANonDtoReachedAsABodyIsABuildError(@TempDir Path dir) throws Exception {
        Map<String, String> sources = new LinkedHashMap<>();
        sources.put(
                "com.example.Mode",
                """
                package com.example;
                import org.kekrop.web.StrictBody;
                @StrictBody
                public enum Mode {
                    FAST, SLOW
                }
                """);
        sources.put(
                "com.example.Setting",
                """
                package com.example;
                import org.jetbrains.annotations.NotNull;
                public record Setting(@NotNull Mode mode) {
                }
                """);
        sources.put(
                BAD_CONTROLLER,
                VariantsFixtures.controller(
                        "BadController", VariantsFixtures.postRoute("create", "/bad", "Setting")));

        assertBuildError(dir, sources, "com.example.Mode");
    }

    // Guard: WEB-HANDLER-STRICTBODY-4, WEB-HANDLER-BODYVALIDATION-9 (without a marker on its path
    // the type is
    // skipped as today, no build error).
    @Test
    @DisplayName(
            "guard: the @JsonAnySetter DTO of an unmarked body is still skipped without a build error")
    void unmodelledDtoWithoutAMarkerStaysAccepted(@TempDir Path dir) throws Exception {
        Map<String, String> sources =
                badSources(
                        """
                        package com.example;
                        import com.fasterxml.jackson.annotation.JsonAnySetter;
                        import org.jetbrains.annotations.NotNull;
                        public class Anything {
                            @NotNull
                            public String name;
                            @JsonAnySetter
                            public void extra(String key, Object value) {
                            }
                        }
                        """,
                        "Anything",
                        "record Holder(@NotNull Anything anything) {}");
        Map<String, KekropClass<?>> compiled = VariantsFixtures.compile(dir, sources);
        Harness harness = new Harness(dir);
        harness.addRealClassToUniverse(org.kekrop.web.core.json.KekropJsonParseException.class);

        assertThatCode(() ->
                        harness.generate(
                                VariantsFixtures.plainClassOf(compiled, BAD_CONTROLLER),
                                HttpVerb.POST,
                                VariantsFixtures.neighborsOf(compiled, BAD_CONTROLLER)))
                .doesNotThrowAnyException();
        harness.buildWriteAndVerifyGenerated();
        harness.loadAll();
    }

    // Pins WEB-HANDLER-STRICTBODY-4.
    @Test
    @DisplayName(
            "BUILD ERROR: a plain-class DTO with a superclass other than Object, strict directly as the body, "
                    + "fails the build naming the route, the type and the rule")
    void strictPlainClassWithASuperclassIsABuildError(@TempDir Path dir) throws Exception {
        Map<String, String> sources = subclassSources(true);
        sources.put(
                BAD_CONTROLLER,
                VariantsFixtures.controller(
                        "BadController", VariantsFixtures.postRoute("create", "/bad", "Child")));

        assertBuildError(dir, sources, "com.example.Child");
    }

    // Pins WEB-HANDLER-STRICTBODY-4.
    @Test
    @DisplayName(
            "BUILD ERROR: a plain-class DTO with a superclass other than Object, below a @StrictBody ancestor, "
                    + "fails the build naming the route, the type and the rule")
    void plainClassWithASuperclassBelowAStrictAncestorIsABuildError(@TempDir Path dir)
            throws Exception {
        Map<String, String> sources = subclassSources(false);
        sources.put(
                "com.example.Holder",
                """
                package com.example;
                import org.jetbrains.annotations.NotNull;
                import org.kekrop.web.StrictBody;
                @StrictBody
                public record Holder(@NotNull Child child) {
                }
                """);
        sources.put(
                BAD_CONTROLLER,
                VariantsFixtures.controller(
                        "BadController", VariantsFixtures.postRoute("create", "/bad", "Holder")));

        assertBuildError(dir, sources, "com.example.Child");
    }

    // Pins WEB-HANDLER-STRICTBODY-4.
    @Test
    @DisplayName(
            "BUILD ERROR: a plain-class DTO with a setter-only property, strict directly as the body, fails the "
                    + "build naming the route, the type and the rule")
    void strictPlainClassWithASetterOnlyPropertyIsABuildError(@TempDir Path dir) throws Exception {
        Map<String, String> sources = setterOnlySources(true);
        sources.put(
                BAD_CONTROLLER,
                VariantsFixtures.controller(
                        "BadController", VariantsFixtures.postRoute("create", "/bad", "Via")));

        assertBuildError(dir, sources, "com.example.Via");
    }

    // Pins WEB-HANDLER-STRICTBODY-4.
    @Test
    @DisplayName(
            "BUILD ERROR: a plain-class DTO with a setter-only property, below a @StrictBody ancestor, fails the "
                    + "build naming the route, the type and the rule")
    void plainClassWithASetterOnlyPropertyBelowAStrictAncestorIsABuildError(@TempDir Path dir)
            throws Exception {
        Map<String, String> sources = setterOnlySources(false);
        sources.put(
                "com.example.Holder",
                """
                package com.example;
                import org.jetbrains.annotations.NotNull;
                import org.kekrop.web.StrictBody;
                @StrictBody
                public record Holder(@NotNull Via via) {
                }
                """);
        sources.put(
                BAD_CONTROLLER,
                VariantsFixtures.controller(
                        "BadController", VariantsFixtures.postRoute("create", "/bad", "Holder")));

        assertBuildError(dir, sources, "com.example.Via");
    }

    // Pins WEB-HANDLER-STRICTBODY-4.
    @Test
    @DisplayName(
            "BUILD ERROR: a plain-class DTO with a superclass, held by a variant of a @StrictBody union, fails "
                    + "the build naming the route, the type and the rule")
    void plainClassWithASuperclassBelowAStrictUnionIsABuildError(@TempDir Path dir)
            throws Exception {
        Map<String, String> sources = subclassSources(false);
        sources.putAll(strictUnionHolding("Child"));

        assertBuildError(dir, sources, "com.example.Child");
    }

    // Pins WEB-HANDLER-STRICTBODY-4.
    @Test
    @DisplayName(
            "BUILD ERROR: a plain-class DTO with a setter-only property, held by a variant of a @StrictBody "
                    + "union, fails the build naming the route, the type and the rule")
    void plainClassWithASetterOnlyPropertyBelowAStrictUnionIsABuildError(@TempDir Path dir)
            throws Exception {
        Map<String, String> sources = setterOnlySources(false);
        sources.putAll(strictUnionHolding("Via"));

        assertBuildError(dir, sources, "com.example.Via");
    }

    // Pins WEB-HANDLER-STRICTBODY-4.
    @Test
    @DisplayName(
            "BUILD ERROR: a strict plain-class DTO with a field-less getter returning an ArrayList fails the "
                    + "build naming the route, the type and the rule")
    void strictPlainClassWithAnArrayListGetterIsABuildError(@TempDir Path dir) throws Exception {
        assertBuildError(
                dir,
                getterOnlySources(
                        "Tagged",
                        "java.util.ArrayList<String>",
                        "tags",
                        "new java.util.ArrayList<>()",
                        false),
                "com.example.Tagged");
    }

    // Pins WEB-HANDLER-STRICTBODY-4.
    @Test
    @DisplayName(
            "BUILD ERROR: a strict plain-class DTO with a field-less getter returning a LinkedHashMap fails the "
                    + "build naming the route, the type and the rule")
    void strictPlainClassWithALinkedHashMapGetterIsABuildError(@TempDir Path dir) throws Exception {
        assertBuildError(
                dir,
                getterOnlySources(
                        "Attrs",
                        "java.util.LinkedHashMap<String, String>",
                        "attrs",
                        "new java.util.LinkedHashMap<>()",
                        false),
                "com.example.Attrs");
    }

    // Pins WEB-HANDLER-STRICTBODY-4.
    @Test
    @DisplayName(
            "BUILD ERROR: a strict plain-class DTO with a field-less getter returning a SortedMap fails the "
                    + "build naming the route, the type and the rule")
    void strictPlainClassWithASortedMapGetterIsABuildError(@TempDir Path dir) throws Exception {
        assertBuildError(
                dir,
                getterOnlySources(
                        "Sorted",
                        "java.util.SortedMap<String, String>",
                        "sorted",
                        "new java.util.TreeMap<>()",
                        false),
                "com.example.Sorted");
    }

    // Guard: WEB-HANDLER-STRICTBODY-4, WEB-HANDLER-STRICTBODY-2 (a getter with a field of its name
    // binds nothing new).
    @Test
    @DisplayName(
            "guard: the same ArrayList getter WITH a field of that name builds under strictness and the field's "
                    + "name is accepted")
    void collectionGetterWithAFieldOfItsNameBuildsUnderStrictness(@TempDir Path dir)
            throws Exception {
        Map<String, String> sources =
                getterOnlySources(
                        "Tagged",
                        "java.util.ArrayList<String>",
                        "tags",
                        "new java.util.ArrayList<>()",
                        true);
        Map<String, KekropClass<?>> compiled = VariantsFixtures.compile(dir, sources);
        Harness harness = new Harness(dir);
        harness.addRealClassToUniverse(org.kekrop.web.core.json.KekropJsonParseException.class);
        harness.generate(
                VariantsFixtures.plainClassOf(compiled, BAD_CONTROLLER),
                HttpVerb.POST,
                VariantsFixtures.neighborsOf(compiled, BAD_CONTROLLER));
        harness.buildWriteAndVerifyGenerated();
        harness.loadAll();
        Route route = new Route(harness, BAD_CONTROLLER + "$PostKekropRegistrar");

        Harness.CapturedResponse valid = route.post("/bad", "{\"name\": \"n\", \"tags\": [\"a\"]}");
        Harness.CapturedResponse unknown =
                route.post("/bad", "{\"name\": \"n\", \"tags\": [], \"zzz\": 1}");

        assertThat(valid.status).isEqualTo(200);
        assertUnknownMembers(unknown, "zzz");
    }

    // Pins WEB-HANDLER-STRICTBODY-4, WEB-HANDLER-STRICTBODY-2.
    @Test
    @DisplayName(
            "a strict plain-class DTO with a field url and a setURL setter builds: the setter binds url, which "
                    + "has a field; an undeclared member is still UNKNOWN_MEMBER")
    void setterWithALeadingCapitalRunBindsTheFieldOfThatName(@TempDir Path dir) throws Exception {
        Map<String, String> sources = new LinkedHashMap<>();
        sources.put(
                "com.example.Link",
                """
                package com.example;
                import org.jetbrains.annotations.NotNull;
                import org.kekrop.web.StrictBody;
                @StrictBody
                public class Link {
                    @NotNull
                    public String name;
                    public String url;
                    public void setURL(String url) {
                        this.url = url;
                    }
                }
                """);
        sources.put(
                BAD_CONTROLLER,
                VariantsFixtures.controller(
                        "BadController", VariantsFixtures.postRoute("create", "/link", "Link")));
        Map<String, KekropClass<?>> compiled = VariantsFixtures.compile(dir, sources);
        Harness harness = new Harness(dir);
        harness.addRealClassToUniverse(org.kekrop.web.core.json.KekropJsonParseException.class);
        harness.generate(
                VariantsFixtures.plainClassOf(compiled, BAD_CONTROLLER),
                HttpVerb.POST,
                VariantsFixtures.neighborsOf(compiled, BAD_CONTROLLER));
        harness.buildWriteAndVerifyGenerated();
        harness.loadAll();
        Route route = new Route(harness, BAD_CONTROLLER + "$PostKekropRegistrar");

        Harness.CapturedResponse valid = route.post("/link", "{\"name\": \"n\", \"url\": \"u\"}");
        Harness.CapturedResponse unknown =
                route.post("/link", "{\"name\": \"n\", \"url\": \"u\", \"zzz\": 1}");

        assertThat(valid.status).isEqualTo(200);
        assertUnknownMembers(unknown, "zzz");
    }

    // Guard: WEB-HANDLER-STRICTBODY-4, WEB-HANDLER-STRICTBODY-1 (no marker on the path: built and
    // tolerant as today).
    @Test
    @DisplayName(
            "guard: the same plain classes (a superclass; a setter-only property) of unmarked bodies still build "
                    + "and keep ignoring unknown members, while a missing required member is still REQUIRED")
    void samePlainClassesWithoutAMarkerBuildAndStayTolerant(@TempDir Path dir) throws Exception {
        Map<String, String> sources = subclassSources(false);
        sources.putAll(setterOnlySources(false));
        sources.put(
                BAD_CONTROLLER,
                VariantsFixtures.controller(
                        "BadController",
                        VariantsFixtures.postRoute("child", "/child", "Child"),
                        VariantsFixtures.postRoute("via", "/via", "Via")));
        Map<String, KekropClass<?>> compiled = VariantsFixtures.compile(dir, sources);
        Harness harness = new Harness(dir);
        harness.addRealClassToUniverse(org.kekrop.web.core.json.KekropJsonParseException.class);
        harness.generate(
                VariantsFixtures.plainClassOf(compiled, BAD_CONTROLLER),
                HttpVerb.POST,
                VariantsFixtures.neighborsOf(compiled, BAD_CONTROLLER));
        harness.buildWriteAndVerifyGenerated();
        harness.loadAll();
        Route route = new Route(harness, BAD_CONTROLLER + "$PostKekropRegistrar");

        Harness.CapturedResponse child =
                route.post("/child", "{\"name\": \"n\", \"id\": \"i\", \"zzz\": 1}");
        Harness.CapturedResponse via =
                route.post("/via", "{\"name\": \"n\", \"nick\": \"k\", \"zzz\": 1}");
        Harness.CapturedResponse missing = route.post("/child", "{\"id\": \"i\"}");

        assertThat(child.status).isEqualTo(200);
        assertThat(via.status).isEqualTo(200);
        assertThat(entries(missing))
                .extracting(e -> e.get("code"), e -> e.get("field"))
                .containsExactly(tuple("REQUIRED", "name"));
    }

    // Pins WEB-HANDLER-STRICTBODY-5.
    @Test
    @DisplayName(
            "@StrictBody on a type that is only written as a response is no build error and changes nothing")
    void strictMarkerOnAResponseTypeIsIgnored(@TempDir Path dir) throws Exception {
        Map<String, String> sources = new LinkedHashMap<>();
        sources.put(
                "com.example.Out",
                """
                package com.example;
                import org.jetbrains.annotations.NotNull;
                import org.kekrop.web.StrictBody;
                @StrictBody
                public record Out(@NotNull String name) {
                }
                """);
        sources.put(
                BAD_CONTROLLER,
                VariantsFixtures.controller(
                        "BadController",
                        "    @Get(\"/out\")\n    public static @NotNull Out read() {\n        return new Out(\"n\");\n    }\n"));
        Map<String, KekropClass<?>> compiled = VariantsFixtures.compile(dir, sources);
        Harness harness = new Harness(dir);
        harness.addRealClassToUniverse(org.kekrop.web.core.json.KekropJsonParseException.class);

        assertThatCode(() ->
                        harness.generate(
                                VariantsFixtures.plainClassOf(compiled, BAD_CONTROLLER),
                                HttpVerb.GET,
                                VariantsFixtures.neighborsOf(compiled, BAD_CONTROLLER)))
                .doesNotThrowAnyException();
        harness.buildWriteAndVerifyGenerated();
        harness.loadAll();
    }

    // === fixtures
    // ===========================================================================================

    /**
     * The one source of an unmodelled DTO {@code unmodelledSimpleName}, a strict-or-loose {@code Holder} (the
     * declaration given verbatim, resolved against the file's imports) and a controller whose one route takes the
     * {@code Holder} as its body.
     */
    @NotNull
    private static Map<String, String> badSources(
            @NotNull String unmodelledSource,
            @NotNull String unmodelledSimpleName,
            @NotNull String holderDeclaration) {
        Map<String, String> sources = new LinkedHashMap<>();
        sources.put("com.example." + unmodelledSimpleName, unmodelledSource);
        sources.put(
                "com.example.Holder",
                "package com.example;\n"
                        + "import org.jetbrains.annotations.NotNull;\n"
                        + "import org.kekrop.web.StrictBody;\n"
                        + "public "
                        + holderDeclaration
                        + "\n");
        sources.put(
                BAD_CONTROLLER,
                VariantsFixtures.controller(
                        "BadController", VariantsFixtures.postRoute("create", "/bad", "Holder")));
        return sources;
    }

    /**
     * Generating the controller fails with a build error whose message names the route, the offending type and
     * the rule of WEB-HANDLER-STRICTBODY-4.
     */
    private static void assertBuildError(
            @NotNull Path dir, @NotNull Map<String, String> sources, @NotNull String typeQName)
            throws Exception {
        Map<String, KekropClass<?>> compiled = VariantsFixtures.compile(dir, sources);
        Harness harness = new Harness(dir);
        harness.addRealClassToUniverse(org.kekrop.web.core.json.KekropJsonParseException.class);
        KekropClass<?>[] neighbors = VariantsFixtures.neighborsOf(compiled, BAD_CONTROLLER);

        assertThatThrownBy(() ->
                        harness.generate(
                                VariantsFixtures.plainClassOf(compiled, BAD_CONTROLLER),
                                HttpVerb.POST,
                                neighbors))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("route " + BAD_CONTROLLER + "#create()")
                .hasMessageContaining(typeQName)
                .hasMessageContaining("WEB-HANDLER-STRICTBODY-4");
    }

    /** Plain classes {@code Base} and {@code Child extends Base}; {@code Child} is {@code @StrictBody} when asked. */
    @NotNull
    private static Map<String, String> subclassSources(boolean childStrict) {
        Map<String, String> sources = new LinkedHashMap<>();
        sources.put(
                "com.example.Base",
                """
                package com.example;
                public class Base {
                    public String id;
                }
                """);
        sources.put(
                "com.example.Child",
                """
                package com.example;
                import org.jetbrains.annotations.NotNull;
                import org.kekrop.web.StrictBody;
                %s
                public class Child extends Base {
                    @NotNull
                    public String name;
                }
                """
                        .formatted(childStrict ? "@StrictBody" : ""));
        return sources;
    }

    /**
     * A {@code @StrictBody @Variants} union {@code Pick} with one variant record holding a member of the plain class
     * {@code memberType}, and the controller whose route takes the union as its body.
     */
    @NotNull
    private static Map<String, String> strictUnionHolding(@NotNull String memberType) {
        Map<String, String> sources = new LinkedHashMap<>();
        sources.put(
                "com.example.Pick",
                """
                package com.example;
                import org.kekrop.web.StrictBody;
                import org.kekrop.web.Variants;
                @StrictBody
                @Variants(by = "type")
                public sealed interface Pick permits Carry {
                }
                """);
        sources.put(
                "com.example.Carry",
                """
                package com.example;
                import org.jetbrains.annotations.NotNull;
                import org.kekrop.web.Variant;
                @Variant("carry")
                public record Carry(@NotNull %s member) implements Pick {
                }
                """
                        .formatted(memberType));
        sources.put(
                BAD_CONTROLLER,
                VariantsFixtures.controller(
                        "BadController", VariantsFixtures.postRoute("create", "/bad", "Pick")));
        return sources;
    }

    /** A strict plain class {@code simpleName} whose property {@code property} has only a getter of {@code type}. */
    @NotNull
    private static Map<String, String> getterOnlySources(
            @NotNull String simpleName,
            @NotNull String type,
            @NotNull String property,
            @NotNull String initial,
            boolean withField) {
        Map<String, String> sources = new LinkedHashMap<>();
        sources.put(
                "com.example." + simpleName,
                """
                package com.example;
                import org.jetbrains.annotations.NotNull;
                import org.kekrop.web.StrictBody;
                @StrictBody
                public class %1$s {
                    @NotNull
                    public String name;
                    %6$s
                    public %2$s get%5$s() {
                        return %7$s;
                    }
                }
                """
                        .formatted(
                                simpleName,
                                type,
                                property,
                                initial,
                                Character.toUpperCase(property.charAt(0)) + property.substring(1),
                                withField
                                        ? "private final "
                                                + type
                                                + " "
                                                + property
                                                + " = "
                                                + initial
                                                + ";"
                                        : "",
                                withField ? property : initial));
        sources.put(
                BAD_CONTROLLER,
                VariantsFixtures.controller(
                        "BadController", VariantsFixtures.postRoute("create", "/bad", simpleName)));
        return sources;
    }

    /** A plain class {@code Via} whose property {@code nick} is bound only by a setter; strict when asked. */
    @NotNull
    private static Map<String, String> setterOnlySources(boolean strict) {
        Map<String, String> sources = new LinkedHashMap<>();
        sources.put(
                "com.example.Via",
                """
                package com.example;
                import org.jetbrains.annotations.NotNull;
                import org.kekrop.web.StrictBody;
                %s
                public class Via {
                    @NotNull
                    public String name;
                    public void setNick(String nick) {
                    }
                }
                """
                        .formatted(strict ? "@StrictBody" : ""));
        return sources;
    }

    /** A strict {@code Gate} body bound by the {@code before(...)} of the interceptor of {@code @Gated}. */
    @NotNull
    private static Map<String, String> interceptorSources() {
        Map<String, String> sources = new LinkedHashMap<>();
        sources.put(
                "com.example.Gate",
                """
                package com.example;
                import org.jetbrains.annotations.NotNull;
                import org.kekrop.web.StrictBody;
                @StrictBody
                public record Gate(@NotNull String token) {
                }
                """);
        sources.put(
                "com.example.GateInterceptor",
                """
                package com.example;
                import org.jetbrains.annotations.NotNull;
                import org.kekrop.web.Body;
                import org.kekrop.web.Interceptor;
                public final class GateInterceptor implements Interceptor<Void> {
                    public static int beforeCalls;
                    public Void before(@Body @NotNull Gate body) {
                        beforeCalls++;
                        return null;
                    }
                }
                """);
        sources.put(
                "com.example.Gated",
                """
                package com.example;
                import java.lang.annotation.ElementType;
                import java.lang.annotation.Retention;
                import java.lang.annotation.RetentionPolicy;
                import java.lang.annotation.Target;
                import org.kekrop.web.Intercepts;
                @Target(ElementType.TYPE)
                @Retention(RetentionPolicy.CLASS)
                @Intercepts(GateInterceptor.class)
                public @interface Gated {
                }
                """);
        sources.put(
                GATED_CONTROLLER,
                """
                package com.example;
                import org.jetbrains.annotations.NotNull;
                import org.kekrop.web.Post;
                @Gated
                public class GatedController {
                    @Post("/gated")
                    public static @NotNull String handle() {
                        return "ok";
                    }
                }
                """);
        return sources;
    }

    @NotNull
    private static Map<String, String> sources() {
        Map<String, String> sources = new LinkedHashMap<>();
        sources.put(
                "com.example.Address",
                """
                package com.example;
                import org.jetbrains.annotations.NotNull;
                public record Address(@NotNull String city) {
                }
                """);
        sources.put(
                "com.example.Entry",
                """
                package com.example;
                import org.jetbrains.annotations.NotNull;
                import org.kekrop.web.StrictBody;
                @StrictBody
                public record Entry(@NotNull String name, @NotNull Address address) {
                }
                """);
        sources.put(
                "com.example.Bag",
                """
                package com.example;
                import org.jetbrains.annotations.NotNull;
                import org.kekrop.web.StrictBody;
                import java.util.List;
                @StrictBody
                public record Bag(@NotNull List<Address> addresses) {
                }
                """);
        sources.put(
                "com.example.Inner",
                """
                package com.example;
                import org.jetbrains.annotations.NotNull;
                import org.kekrop.web.StrictBody;
                @StrictBody
                public record Inner(@NotNull String a) {
                }
                """);
        sources.put(
                "com.example.Outer",
                """
                package com.example;
                import org.jetbrains.annotations.NotNull;
                public record Outer(@NotNull Inner inner) {
                }
                """);
        sources.put(
                "com.example.Plan",
                """
                package com.example;
                import org.kekrop.web.Variants;
                @Variants(by = "type")
                public sealed interface Plan permits Walk, Rest {
                }
                """);
        sources.put(
                "com.example.Walk",
                """
                package com.example;
                import org.jetbrains.annotations.NotNull;
                import org.kekrop.web.Variant;
                @Variant("walk")
                public record Walk(@NotNull String to) implements Plan {
                }
                """);
        sources.put(
                "com.example.Rest",
                """
                package com.example;
                import org.kekrop.web.Variant;
                @Variant("rest")
                public record Rest(int hours) implements Plan {
                }
                """);
        sources.put(
                "com.example.StrictHolder",
                """
                package com.example;
                import org.jetbrains.annotations.NotNull;
                import org.kekrop.web.StrictBody;
                @StrictBody
                public record StrictHolder(@NotNull Plan plan) {
                }
                """);
        sources.put(
                "com.example.LooseHolder",
                """
                package com.example;
                import org.jetbrains.annotations.NotNull;
                public record LooseHolder(@NotNull Plan plan) {
                }
                """);
        sources.put(
                "com.example.Op",
                """
                package com.example;
                import org.kekrop.web.StrictBody;
                import org.kekrop.web.Variants;
                @StrictBody
                @Variants(by = "type")
                public sealed interface Op permits Rename, AddInventory {
                }
                """);
        sources.put(
                "com.example.Rename",
                """
                package com.example;
                import org.jetbrains.annotations.NotNull;
                import org.kekrop.web.Variant;
                @Variant("rename")
                public record Rename(@NotNull String name) implements Op {
                }
                """);
        sources.put(
                "com.example.AddInventory",
                """
                package com.example;
                import org.jetbrains.annotations.NotNull;
                import org.kekrop.web.Variant;
                @Variant("add.inventory")
                public record AddInventory(@NotNull String item) implements Op {
                }
                """);
        sources.put(
                "com.example.Names",
                """
                package com.example;
                import com.fasterxml.jackson.annotation.JsonAlias;
                import com.fasterxml.jackson.annotation.JsonIgnore;
                import com.fasterxml.jackson.annotation.JsonProperty;
                import com.fasterxml.jackson.databind.PropertyNamingStrategies;
                import com.fasterxml.jackson.databind.annotation.JsonNaming;
                import org.jetbrains.annotations.NotNull;
                import org.jetbrains.annotations.Nullable;
                import org.kekrop.web.StrictBody;
                @StrictBody
                @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
                public record Names(@NotNull String firstName,
                                    @JsonAlias({"nick", "handle"}) @Nullable String nickName,
                                    @JsonProperty("ID") @Nullable String ident,
                                    @JsonIgnore @Nullable String secret) {
                }
                """);
        sources.put(
                "com.example.Mix",
                """
                package com.example;
                import org.jetbrains.annotations.NotNull;
                import org.kekrop.web.StrictBody;
                import java.util.List;
                @StrictBody
                public record Mix(@NotNull String name, int count, @NotNull Address address,
                                  @NotNull List<Address> items, @NotNull Plan plan) {
                }
                """);
        sources.put(
                "com.example.Legacy",
                """
                package com.example;
                import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
                import org.jetbrains.annotations.NotNull;
                import org.kekrop.web.StrictBody;
                @StrictBody
                @JsonIgnoreProperties({"legacy", "old"})
                public record Legacy(@NotNull String name) {
                }
                """);
        sources.put(
                CONTROLLER,
                VariantsFixtures.controller(
                        "StrictController",
                        VariantsFixtures.postRoute("entry", "/entry", "Entry"),
                        VariantsFixtures.postRoute("address", "/address", "Address"),
                        VariantsFixtures.postRoute("entries", "/entries", "java.util.List<Entry>"),
                        VariantsFixtures.postRoute("bag", "/bag", "Bag"),
                        VariantsFixtures.postRoute("outer", "/outer", "Outer"),
                        VariantsFixtures.postRoute("strictPlan", "/strict-plan", "StrictHolder"),
                        VariantsFixtures.postRoute("loosePlan", "/loose-plan", "LooseHolder"),
                        VariantsFixtures.postRoute("op", "/op", "Op"),
                        VariantsFixtures.postRoute("names", "/names", "Names"),
                        VariantsFixtures.postRoute("legacy", "/legacy", "Legacy"),
                        VariantsFixtures.postRoute("mix", "/mix", "Mix")));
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

    /** The answer is the one 422 INVALID_BODY whose entries are exactly the UNKNOWN_MEMBER of {@code fields}. */
    private static void assertUnknownMembers(
            @NotNull Harness.CapturedResponse response, @NotNull String... fields)
            throws Exception {
        List<Map<String, Object>> entries = entries(response);
        assertThat(entries).extracting(e -> e.get("code")).containsOnly("UNKNOWN_MEMBER");
        assertThat(entries)
                .extracting(e -> e.get("field"))
                .containsExactlyElementsOf(List.of(fields));
        assertThat(entries).noneMatch(e -> e.containsKey("in") || e.containsKey("allowed"));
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
