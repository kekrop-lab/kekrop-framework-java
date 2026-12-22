package org.kekrop.web.handler.route;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.web.handler.route.DispatcherGeneratorTest.Harness;

/**
 * Task #952, the generated body check over the union {@code Change} ({@code by = "type"}) and its nested union
 * {@code ItemRef} ({@code by = "kind"}): real sources are compiled with the real {@code javac}, the dispatcher is
 * generated, every generated class passes the shared {@code ClassFile.verify} helper (inside the harness) before it
 * is loaded, and bodies are posted through the real runtime. Assertions are on the produced answer (code, field,
 * allowed), never on how the runtime records the entry.
 */
class VariantsBodyValidationTest {

    private static final String CONTROLLER = "com.example.ChangeController";
    private static final List<String> CHANGE_TAGS = List.of("strength", "name", "inventory.add");
    private static final List<String> ITEM_TAGS = List.of("existing", "new");

    // Pins WEB-HANDLER-VARIANTS-6, WEB-HANDLER-VARIANTS-7, WEB-HANDLER-BODYVALIDATION-9.
    @Test
    @DisplayName(
            "a valid body of each variant, the nested union included, reaches the route and is never skipped")
    void validBodiesPass(@TempDir Path dir) throws Exception {
        Route route = route(dir);

        Harness.CapturedResponse strength =
                route.post("/change", "{\"type\":\"strength\",\"value\":0}");
        Harness.CapturedResponse name =
                route.post("/change", "{\"type\":\"name\",\"value\":\"x\"}");
        Harness.CapturedResponse existing =
                route.post(
                        "/change",
                        "{\"type\":\"inventory.add\",\"item\":{\"kind\":\"existing\",\"id\":\"i1\"}}");
        Harness.CapturedResponse created =
                route.post(
                        "/change",
                        "{\"type\":\"inventory.add\",\"item\":{\"kind\":\"new\",\"name\":\"sword\"}}");

        assertThat(List.of(strength.status, name.status, existing.status, created.status))
                .containsOnly(200);
        assertThat(new String(created.body, StandardCharsets.UTF_8)).isEqualTo("\"ok\"");
    }

    // Pins WEB-HANDLER-VARIANTS-6, WEB-HANDLER-BODYVALIDATION-4.
    @Test
    @DisplayName(
            "a body without the discriminator answers 422 INVALID_BODY with REQUIRED at type and no in or allowed")
    void missingDiscriminatorIsRequiredAtTheTag(@TempDir Path dir) throws Exception {
        Route route = route(dir);

        Harness.CapturedResponse response = route.post("/change", "{\"value\":1}");

        assertInvalidBody(response);
        assertThat(entries(response))
                .extracting(e -> e.get("code"), e -> e.get("field"), e -> e.get("allowed"))
                .containsExactly(tuple("REQUIRED", "type", null));
        assertThat(entries(response)).noneMatch(e -> e.containsKey("in"));
    }

    // Pins WEB-HANDLER-VARIANTS-6, WEB-HANDLER-VALIDATION-8, WEB-HANDLER-BODYVALIDATION-4.
    @Test
    @DisplayName(
            "an unknown tag answers 422 INVALID_BODY with UNKNOWN_VALUE at type, allowed in permits order, no in")
    void unknownTagIsUnknownValueWithAllowedTags(@TempDir Path dir) throws Exception {
        Route route = route(dir);

        Harness.CapturedResponse response =
                route.post("/change", "{\"type\":\"dexterity\",\"value\":1}");

        assertInvalidBody(response);
        assertThat(entries(response))
                .extracting(e -> e.get("code"), e -> e.get("field"), e -> e.get("allowed"))
                .containsExactly(tuple("UNKNOWN_VALUE", "type", CHANGE_TAGS));
        assertThat(entries(response)).noneMatch(e -> e.containsKey("in"));
    }

    // Pins WEB-HANDLER-VARIANTS-6.
    @Test
    @DisplayName(
            "a JSON null discriminator is REQUIRED at type, like a required member present as null, and not "
                    + "UNKNOWN_VALUE")
    void nullDiscriminatorIsRequiredAtTheTag(@TempDir Path dir) throws Exception {
        Route route = route(dir);

        Harness.CapturedResponse response = route.post("/change", "{\"type\":null}");

        assertInvalidBody(response);
        assertThat(entries(response))
                .extracting(e -> e.get("code"), e -> e.get("field"), e -> e.get("allowed"))
                .containsExactly(tuple("REQUIRED", "type", null));
        assertThat(entries(response)).noneMatch(e -> e.containsKey("in"));
    }

    // Pins WEB-HANDLER-VARIANTS-6.
    @Test
    @DisplayName(
            "a discriminator that is not a JSON string is an UNKNOWN_VALUE at type, like an unknown tag")
    void nonStringDiscriminatorIsUnknownValue(@TempDir Path dir) throws Exception {
        Route route = route(dir);

        Harness.CapturedResponse number = route.post("/change", "{\"type\":5}");
        Harness.CapturedResponse object = route.post("/change", "{\"type\":{\"a\":1}}");

        assertThat(List.of(number, object))
                .allSatisfy(response -> {
                    assertInvalidBody(response);
                    assertThat(entries(response))
                            .extracting(
                                    e -> e.get("code"), e -> e.get("field"), e -> e.get("allowed"))
                            .containsExactly(tuple("UNKNOWN_VALUE", "type", CHANGE_TAGS));
                });
    }

    // Pins WEB-HANDLER-VARIANTS-6, WEB-HANDLER-VARIANTS-7.
    @Test
    @DisplayName(
            "an inventory.add variant without the nested discriminator is REQUIRED at item.kind; an unknown "
                    + "nested tag is UNKNOWN_VALUE at item.kind listing the nested tags")
    void nestedUnionDiscriminatorIsCheckedAtItsPath(@TempDir Path dir) throws Exception {
        Route route = route(dir);

        Harness.CapturedResponse missing =
                route.post("/change", "{\"type\":\"inventory.add\",\"item\":{}}");
        Harness.CapturedResponse unknown =
                route.post(
                        "/change", "{\"type\":\"inventory.add\",\"item\":{\"kind\":\"cursed\"}}");

        assertInvalidBody(missing);
        assertThat(entries(missing))
                .extracting(e -> e.get("code"), e -> e.get("field"), e -> e.get("allowed"))
                .containsExactly(tuple("REQUIRED", "item.kind", null));
        assertInvalidBody(unknown);
        assertThat(entries(unknown))
                .extracting(e -> e.get("code"), e -> e.get("field"), e -> e.get("allowed"))
                .containsExactly(tuple("UNKNOWN_VALUE", "item.kind", ITEM_TAGS));
    }

    // Pins WEB-HANDLER-VARIANTS-7, WEB-HANDLER-BODYVALIDATION-3.
    @Test
    @DisplayName(
            "the check descends into the selected variant: a missing reference member, a missing primitive, a "
                    + "missing nested union and a missing member of the nested variant are each REQUIRED at their path")
    void selectedVariantMembersAreChecked(@TempDir Path dir) throws Exception {
        Route route = route(dir);

        Harness.CapturedResponse name = route.post("/change", "{\"type\":\"name\"}");
        Harness.CapturedResponse strength = route.post("/change", "{\"type\":\"strength\"}");
        Harness.CapturedResponse noItem = route.post("/change", "{\"type\":\"inventory.add\"}");
        Harness.CapturedResponse noItemName =
                route.post("/change", "{\"type\":\"inventory.add\",\"item\":{\"kind\":\"new\"}}");

        assertThat(requiredFields(name)).containsExactly("value");
        assertThat(requiredFields(strength)).containsExactly("value");
        assertThat(requiredFields(noItem)).containsExactly("item");
        assertThat(requiredFields(noItemName)).containsExactly("item.name");
    }

    // Pins WEB-HANDLER-VARIANTS-6, WEB-HANDLER-VARIANTS-7, WEB-HANDLER-BODYVALIDATION-3.
    @Test
    @DisplayName(
            "a List body reports every violation by index path in one answer: a missing member, a missing tag, "
                    + "an unknown tag, a nested missing member and a nested missing tag; valid elements add nothing")
    void listBodyReportsViolationsByIndexPath(@TempDir Path dir) throws Exception {
        Route route = route(dir);

        Harness.CapturedResponse response =
                route.post(
                        "/changes",
                        "["
                                + "{\"type\":\"strength\",\"value\":1},"
                                + "{\"type\":\"name\"},"
                                + "{},"
                                + "{\"type\":\"dexterity\"},"
                                + "{\"type\":\"inventory.add\",\"item\":{\"kind\":\"new\"}},"
                                + "{\"type\":\"inventory.add\",\"item\":{}}]");

        assertInvalidBody(response);
        assertThat(entries(response))
                .extracting(e -> e.get("code"), e -> e.get("field"), e -> e.get("allowed"))
                .containsExactlyInAnyOrder(
                        tuple("REQUIRED", "1.value", null),
                        tuple("REQUIRED", "2.type", null),
                        tuple("UNKNOWN_VALUE", "3.type", CHANGE_TAGS),
                        tuple("REQUIRED", "4.item.name", null),
                        tuple("REQUIRED", "5.item.kind", null));
    }

    // Pins WEB-HANDLER-VARIANTS-7.
    @Test
    @DisplayName("a List body of valid elements of every variant reaches the route")
    void validListBodyPasses(@TempDir Path dir) throws Exception {
        Route route = route(dir);

        Harness.CapturedResponse response =
                route.post(
                        "/changes",
                        "["
                                + "{\"type\":\"strength\",\"value\":1},"
                                + "{\"type\":\"inventory.add\",\"item\":{\"kind\":\"existing\",\"id\":\"i\"}}]");

        assertThat(response.status).isEqualTo(200);
    }

    // Pins WEB-HANDLER-VARIANTS-6, WEB-HANDLER-VARIANTS-7, WEB-HANDLER-VARIANTS-1.
    @Test
    @DisplayName(
            "a union that is a member of a body DTO or the element of a List member is checked at its own path")
    void unionMembersOfADtoAreCheckedAtTheirPath(@TempDir Path dir) throws Exception {
        Route route = route(dir);

        Harness.CapturedResponse response =
                route.post(
                        "/wrapped",
                        "{\"change\":{},\"history\":[{\"type\":\"strength\",\"value\":1},{\"type\":\"dexterity\"}]}");
        Harness.CapturedResponse missingMember = route.post("/wrapped", "{\"history\":[]}");
        Harness.CapturedResponse valid =
                route.post(
                        "/wrapped",
                        "{\"change\":{\"type\":\"name\",\"value\":\"n\"},\"history\":[{\"type\":\"strength\",\"value\":2}]}");

        assertInvalidBody(response);
        assertThat(entries(response))
                .extracting(e -> e.get("code"), e -> e.get("field"), e -> e.get("allowed"))
                .containsExactlyInAnyOrder(
                        tuple("REQUIRED", "change.type", null),
                        tuple("UNKNOWN_VALUE", "history.1.type", CHANGE_TAGS));
        assertThat(requiredFields(missingMember)).containsExactly("change");
        assertThat(valid.status).isEqualTo(200);
    }

    // Pins WEB-HANDLER-VARIANTS-6, WEB-HANDLER-BODYVALIDATION-4.
    @Test
    @DisplayName(
            "an unknown nested tag and a missing member of a variant in a List member answer together in the "
                    + "one 422 INVALID_BODY")
    void unionViolationsAnswerTogetherWithOtherViolations(@TempDir Path dir) throws Exception {
        Route route = route(dir);

        Harness.CapturedResponse response =
                route.post(
                        "/wrapped",
                        "{\"change\":{\"type\":\"inventory.add\","
                                + "\"item\":{\"kind\":\"cursed\"}},\"history\":[{\"type\":\"name\"}]}");

        assertInvalidBody(response);
        assertThat(entries(response))
                .extracting(e -> e.get("code"), e -> e.get("field"), e -> e.get("allowed"))
                .containsExactlyInAnyOrder(
                        tuple("UNKNOWN_VALUE", "change.item.kind", ITEM_TAGS),
                        tuple("REQUIRED", "history.0.value", null));
    }

    // Pins WEB-HANDLER-VARIANTS-7, WEB-HANDLER-BODYVALIDATION-3.
    @Test
    @DisplayName(
            "control: a variant record posted as a plain DTO body is checked like any DTO, which proves the "
                    + "harness itself answers 200 and 422 before unions come into play")
    void variantRecordAsPlainBodyIsAnOrdinaryDto(@TempDir Path dir) throws Exception {
        Route route = route(dir);

        Harness.CapturedResponse valid = route.post("/strength", "{\"value\":3}");
        Harness.CapturedResponse missing = route.post("/strength", "{}");

        assertThat(valid.status).isEqualTo(200);
        assertThat(requiredFields(missing)).containsExactly("value");
    }

    @NotNull
    private static Route route(@NotNull Path dir) throws Exception {
        Map<String, String> sources =
                VariantsFixtures.plus(
                        VariantsFixtures.unionSources(),
                        CONTROLLER,
                        VariantsFixtures.controller(
                                "ChangeController",
                                VariantsFixtures.postRoute("one", "/change", "Change"),
                                VariantsFixtures.postRoute(
                                        "many", "/changes", "java.util.List<Change>"),
                                VariantsFixtures.postRoute("wrapped", "/wrapped", "Wrapper"),
                                VariantsFixtures.postRoute("strength", "/strength", "Strength")));
        Map<String, KekropClass<?>> compiled = VariantsFixtures.compile(dir, sources);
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

    private static void assertInvalidBody(@NotNull Harness.CapturedResponse response)
            throws Exception {
        assertThat(response.status).isEqualTo(422);
        assertThat(DispatcherGeneratorTest.bodyOf(response).get("code")).isEqualTo("INVALID_BODY");
    }

    @SuppressWarnings("unchecked")
    @NotNull
    private static List<Map<String, Object>> entries(@NotNull Harness.CapturedResponse response)
            throws Exception {
        assertInvalidBody(response);
        return (List<Map<String, Object>>) DispatcherGeneratorTest.bodyOf(response).get("errors");
    }

    @NotNull
    private static List<String> requiredFields(@NotNull Harness.CapturedResponse response)
            throws Exception {
        List<Map<String, Object>> entries = entries(response);
        assertThat(entries).allSatisfy(e -> assertThat(e.get("code")).isEqualTo("REQUIRED"));
        return entries.stream().map(e -> (String) e.get("field")).toList();
    }
}
