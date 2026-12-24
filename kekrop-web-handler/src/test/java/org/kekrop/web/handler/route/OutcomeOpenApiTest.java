package org.kekrop.web.handler.route;

import static org.assertj.core.api.Assertions.assertThat;
import static org.kekrop.web.handler.route.OutcomeFixtures.controller;
import static org.kekrop.web.handler.route.VariantsFixtures.asList;
import static org.kekrop.web.handler.route.VariantsFixtures.asMap;
import static org.kekrop.web.handler.route.VariantsFixtures.resolve;

import java.io.InputStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.bytecode.BytecodeMapper;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.web.handler.route.VariantsFixtures.FragmentContext;

/**
 * The OpenAPI fragment of a route returning {@code Outcome<T, R>} (Task #981): each refusal status is listed,
 * described by its problem title, with the codes of the refusals; the body of a refusal is its own schema, emitted
 * once into {@code components.schemas} and referenced; a status with several body shapes is a {@code oneOf} and a
 * status with one has none; a route that returns a plain {@code Response} documents what it did before.
 *
 * <p>The fixtures are real Java sources compiled by {@code javac} and read back through the model, so the
 * annotations are the real ones.
 */
class OutcomeOpenApiTest {

    private static final String CONTROLLER = "com.example.OpenApiOutcomeController";
    private static final String SCHEMA_PREFIX = "#/components/schemas/";

    /** The refusal {@code Missing} of status 404 with a plain component and a DTO component. */
    private static final String MISSING =
            OutcomeFixtures.refusalRecord(
                    "Missing",
                    "KekropRefusal",
                    "@StatusCode(404) @ErrorCode(\"ITEM_MISSING\")",
                    "@NotNull String sku, @NotNull Item nearest",
                    "\"No item \" + sku");

    /** A thrown exception of status 409 with its own code. */
    private static final String STALE =
            """
            package com.example;
            import org.kekrop.web.*;
            @StatusCode(409)
            @ErrorCode("STALE_VERSION")
            public class StaleException extends RuntimeException {
                public StaleException(String message) {
                    super(message);
                }
            }
            """;

    private static final String TWO = "Outcome<Item, Refusal>";

    @NotNull
    private static Map<String, String> sources() {
        Map<String, String> sources = new LinkedHashMap<>(OutcomeFixtures.twoConflictSources());
        sources.put("com.example.Missing", MISSING);
        sources.put("com.example.StaleException", STALE);
        sources.put(
                CONTROLLER,
                controller(
                        "OpenApiOutcomeController",
                        OutcomeFixtures.refusingRoute(
                                "two", "/items/two", TWO, "new OutOfStock(\"A-1\", 0)"),
                        OutcomeFixtures.refusingRoute(
                                "single",
                                "/items/single",
                                "Outcome<Item, OutOfStock>",
                                "new OutOfStock(\"A-1\", 0)"),
                        OutcomeFixtures.refusingRoute(
                                "missing",
                                "/items/missing",
                                "Outcome<Item, Missing>",
                                "new Missing(\"M-1\", new Item(\"n\"))"),
                        """
                            @Get("/items/mixed")
                            public static @NotNull Outcome<Item, Refusal> mixed() throws StaleException {
                                return Outcome.refuse(new PriceChanged(1L));
                            }
                        """,
                        """
                            @Get("/items/headed") @ResponseHeader(name = "X-Tag", doc = "the tag")
                            public static @NotNull Outcome<Item, Refusal> headed() throws StaleException {
                                return Outcome.refuse(new PriceChanged(1L));
                            }
                        """,
                        """
                            @Get("/items/plain")
                            public static @NotNull Response<Item> plain() {
                                return Response.of(new Item("a"));
                            }
                        """));
        return sources;
    }

    /** The route without a success body; kept apart so that the routes above do not depend on it. */
    @NotNull
    private static Map<String, String> bodilessSources() {
        Map<String, String> sources = new LinkedHashMap<>(OutcomeFixtures.twoConflictSources());
        sources.put(
                CONTROLLER,
                controller(
                        "OpenApiOutcomeController",
                        """
                            @Get("/items/gone") @Status(202) @ResponseHeader(name = "X-Deleted", doc = "the count")
                            public static @NotNull Outcome<Void, Refusal> gone() {
                                return Outcome.refuse(new PriceChanged(1L));
                            }
                        """));
        return sources;
    }

    /** The {@code void} and {@code Response<Void>} routes, described as before. */
    @NotNull
    private static Map<String, String> otherBodilessSources() {
        Map<String, String> sources = new LinkedHashMap<>(OutcomeFixtures.twoConflictSources());
        sources.put(
                CONTROLLER,
                controller(
                        "OpenApiOutcomeController",
                        """
                            @Get("/items/void")
                            public static void plain() {
                            }
                        """,
                        """
                            @Get("/items/response")
                            public static @Nullable Response<Void> response() {
                                return Response.of(null);
                            }
                        """));
        return sources;
    }

    @NotNull
    private static Map<String, Object> fragment(@NotNull Path dir) throws Exception {
        return fragment(dir, sources());
    }

    @NotNull
    private static Map<String, Object> fragment(
            @NotNull Path dir, @NotNull Map<String, String> sources) throws Exception {
        Map<String, KekropClass<?>> compiled = VariantsFixtures.compile(dir, sources);
        List<KekropClass<?>> neighbors =
                new ArrayList<>(List.of(VariantsFixtures.neighborsOf(compiled, CONTROLLER)));
        neighbors.add(realClass(org.kekrop.web.KekropRefusal.class));
        neighbors.add(realClass(org.kekrop.web.Outcome.class));
        FragmentContext ctx =
                new FragmentContext(
                        VariantsFixtures.plainClassOf(compiled, CONTROLLER),
                        neighbors.toArray(new KekropClass<?>[0]));
        OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET);
        return ctx.fragment();
    }

    @NotNull
    private static KekropClass<?> realClass(@NotNull Class<?> type) throws Exception {
        try (InputStream in =
                type.getClassLoader()
                        .getResourceAsStream(type.getName().replace('.', '/') + ".class")) {
            assertThat(in).as("compiled .class of %s", type.getName()).isNotNull();
            return new BytecodeMapper().read(in.readAllBytes());
        }
    }

    @NotNull
    private static Map<String, Object> responses(
            @NotNull Map<String, Object> fragment, @NotNull String path) {
        Map<String, Object> operation =
                asMap(asMap(asMap(fragment.get("paths")).get(path)).get("get"));
        return asMap(operation.get("responses"));
    }

    @NotNull
    private static Object descriptionOf(
            @NotNull Map<String, Object> responses, @NotNull String status) {
        assertThat(responses).as("responses").containsKey(status);
        return asMap(responses.get(status)).get("description");
    }

    /** The schema of the one media type of a response. */
    @NotNull
    private static Map<String, Object> schemaOf(
            @NotNull Map<String, Object> responses, @NotNull String status) {
        assertThat(responses).as("responses").containsKey(status);
        Map<String, Object> content = asMap(asMap(responses.get(status)).get("content"));
        assertThat(content).as("%s content", status).hasSize(1);
        return asMap(asMap(content.values().iterator().next()).get("schema"));
    }

    /** The {@code $ref} targets of the {@code oneOf} of a schema, each entry being a pure reference. */
    @NotNull
    private static List<String> oneOfRefs(@NotNull Map<String, Object> schema) {
        List<String> refs = new ArrayList<>();
        for (Object entry : asList(schema.get("oneOf"))) {
            Map<String, Object> branch = asMap(entry);
            assertThat(branch).as("a refusal entry is a pure $ref").containsOnlyKeys("$ref");
            refs.add((String) branch.get("$ref"));
        }
        return refs;
    }

    /** Every enum of {@code properties.code} among the schema, or the resolved branches of its {@code oneOf}. */
    @NotNull
    private static Set<String> documentedCodes(
            @NotNull Map<String, Object> fragment, @NotNull Map<String, Object> schema) {
        Set<String> codes = new LinkedHashSet<>();
        List<Object> branches =
                schema.containsKey("oneOf") ? asList(schema.get("oneOf")) : List.of(schema);
        for (Object branch : branches) {
            Map<String, Object> resolved = resolve(fragment, branch);
            Object code = asMap(asMap(resolved.get("properties")).get("code"));
            Object values = asMap(code).get("enum");
            if (values != null) {
                for (Object value : asList(values)) {
                    codes.add((String) value);
                }
            }
        }
        return codes;
    }

    @NotNull
    private static Map<String, Object> schemaOfRef(
            @NotNull Map<String, Object> fragment, @NotNull String ref) {
        assertThat(ref).startsWith(SCHEMA_PREFIX);
        return resolve(fragment, Map.of("$ref", ref));
    }

    // Pins WEB-HANDLER-OUTCOME-14, WEB-HANDLER-OUTCOME-16, WEB-HANDLER-ERRORSCHEMA-3,
    // WEB-HANDLER-ERRORSCHEMA-7.
    @Test
    @DisplayName(
            "the operation of a route with two 409 refusals lists 409, described as Conflict, with both codes "
                    + "and a oneOf of the two refusal references")
    void twoRefusalsOfOneStatusAreAOneOfWithBothCodes(@TempDir Path dir) throws Exception {
        Map<String, Object> fragment = fragment(dir);

        Map<String, Object> responses = responses(fragment, "/items/two");

        assertThat(descriptionOf(responses, "409")).isEqualTo("Conflict");
        Map<String, Object> schema = schemaOf(responses, "409");
        assertThat(oneOfRefs(schema)).hasSize(2).doesNotHaveDuplicates();
        assertThat(documentedCodes(fragment, schema))
                .containsExactlyInAnyOrder("OUT_OF_STOCK", "PRICE_CHANGED");
    }

    // Pins WEB-HANDLER-OUTCOME-15.
    @Test
    @DisplayName(
            "a refusal schema has status, title, detail and code, then one property per record component in "
                    + "declaration order with the schema of a DTO member, and no errors property")
    void aRefusalSchemaHasItsOwnProperties(@TempDir Path dir) throws Exception {
        Map<String, Object> fragment = fragment(dir);
        List<String> refs = oneOfRefs(schemaOf(responses(fragment, "/items/two"), "409"));

        Map<String, Map<String, Object>> byComponents = new LinkedHashMap<>();
        for (String ref : refs) {
            Map<String, Object> properties = asMap(schemaOfRef(fragment, ref).get("properties"));
            byComponents.put(String.join(",", properties.keySet()), properties);
        }

        assertThat(byComponents)
                .containsOnlyKeys(
                        "status,title,detail,code,sku,left", "status,title,detail,code,current");
        Map<String, Object> outOfStock = byComponents.get("status,title,detail,code,sku,left");
        assertThat(asMap(outOfStock.get("status")).get("type")).isEqualTo("integer");
        assertThat(asMap(outOfStock.get("title")).get("type")).isEqualTo("string");
        assertThat(asMap(outOfStock.get("detail")).get("type")).isEqualTo("string");
        assertThat(asMap(outOfStock.get("code")).get("type")).isEqualTo("string");
        assertThat(asMap(outOfStock.get("sku")).get("type")).isEqualTo("string");
        assertThat(asMap(outOfStock.get("left")).get("type")).isEqualTo("integer");
        assertThat(
                        asMap(byComponents.get("status,title,detail,code,current").get("current"))
                                .get("type"))
                .isEqualTo("integer");
    }

    // Pins WEB-HANDLER-OUTCOME-15, WEB-HANDLER-SCHEMAS-1.
    @Test
    @DisplayName(
            "a refusal schema is emitted once into components.schemas with the schemas its components refer "
                    + "to, and its DTO component is a $ref")
    void aRefusalSchemaIsEmittedOnceWithItsComponentSchemas(@TempDir Path dir) throws Exception {
        Map<String, Object> fragment = fragment(dir);
        List<String> twoRefs = oneOfRefs(schemaOf(responses(fragment, "/items/two"), "409"));
        String missingRef =
                (String) schemaOf(responses(fragment, "/items/missing"), "404").get("$ref");
        String singleRef =
                (String) schemaOf(responses(fragment, "/items/single"), "409").get("$ref");

        Map<String, Object> missing = schemaOfRef(fragment, missingRef);

        Map<String, Object> schemas = asMap(asMap(fragment.get("components")).get("schemas"));
        for (String ref : twoRefs) {
            assertThat(schemas).containsKey(ref.substring(SCHEMA_PREFIX.length()));
        }
        assertThat(singleRef)
                .as("the same refusal is one component however many routes use it")
                .isIn(twoRefs);
        assertThat(String.join(",", asMap(missing.get("properties")).keySet()))
                .isEqualTo("status,title,detail,code,sku,nearest");
        Object nearest = asMap(missing.get("properties")).get("nearest");
        assertThat(asMap(nearest)).containsEntry("$ref", SCHEMA_PREFIX + "com.example.Item");
        assertThat(schemas).containsKey("com.example.Item");
    }

    // Pins WEB-HANDLER-OUTCOME-16, WEB-HANDLER-OUTCOME-14.
    @Test
    @DisplayName(
            "a status with a single refusal and nothing else is that refusal's reference with no oneOf, and "
                    + "lists its code")
    void aSingleShapeStatusHasNoOneOf(@TempDir Path dir) throws Exception {
        Map<String, Object> fragment = fragment(dir);

        Map<String, Object> schema = schemaOf(responses(fragment, "/items/single"), "409");

        assertThat(schema).doesNotContainKey("oneOf").containsKey("$ref");
        assertThat(documentedCodes(fragment, schema)).containsExactly("OUT_OF_STOCK");
    }

    // Pins WEB-HANDLER-OUTCOME-14, WEB-HANDLER-OUTCOME-16.
    @Test
    @DisplayName(
            "a refusal status that nothing else maps to, 404 on a route without path members, is listed all the "
                    + "same, described by its title, as the reference of the refusal with no oneOf")
    void aRefusalStatusNothingElseMapsToIsListed(@TempDir Path dir) throws Exception {
        Map<String, Object> fragment = fragment(dir);

        Map<String, Object> responses = responses(fragment, "/items/missing");

        assertThat(descriptionOf(responses, "404")).isEqualTo("Not Found");
        Map<String, Object> schema = schemaOf(responses, "404");
        assertThat(schema).doesNotContainKey("oneOf").containsKey("$ref");
        assertThat(documentedCodes(fragment, schema)).containsExactly("ITEM_MISSING");
    }

    // Pins WEB-HANDLER-OUTCOME-16, WEB-HANDLER-OUTCOME-14, WEB-HANDLER-ERRORSCHEMA-1,
    // WEB-HANDLER-SCHEMAS-5.
    @Test
    @DisplayName(
            "a status with two refusals and a thrown 409 type is a oneOf of the two refusal references and the "
                    + "thrown problem inline, and the codes of both sources are listed")
    void aRefusalAndAThrownProblemShareAOneOf(@TempDir Path dir) throws Exception {
        Map<String, Object> fragment = fragment(dir);

        Map<String, Object> schema = schemaOf(responses(fragment, "/items/mixed"), "409");

        List<Object> branches = asList(schema.get("oneOf"));
        assertThat(branches).hasSize(3);
        List<Map<String, Object>> inline =
                branches.stream()
                        .map(VariantsFixtures::asMap)
                        .filter(branch -> !branch.containsKey("$ref"))
                        .toList();
        assertThat(inline).as("the thrown problem stays inline").hasSize(1);
        assertThat(asMap(inline.getFirst().get("properties")))
                .containsKeys("status", "title", "detail", "code", "errors");
        assertThat(documentedCodes(fragment, schema))
                .contains("STALE_VERSION", "OUT_OF_STOCK", "PRICE_CHANGED");
    }

    // Pins WEB-HANDLER-OUTCOME-3.
    @Test
    @DisplayName(
            "the success response of an Outcome route is the schema of the carried body, as for a Response")
    void theSuccessResponseIsTheBodySchema(@TempDir Path dir) throws Exception {
        Map<String, Object> fragment = fragment(dir);

        Map<String, Object> outcome =
                resolve(fragment, schemaOf(responses(fragment, "/items/two"), "200"));
        Map<String, Object> plain =
                resolve(fragment, schemaOf(responses(fragment, "/items/plain"), "200"));

        assertThat(asMap(outcome.get("properties"))).containsOnlyKeys("name");
        assertThat(outcome).isEqualTo(plain);
    }

    // Pins WEB-HANDLER-OPENAPI-13, WEB-HANDLER-OUTCOME-5.
    @Test
    @DisplayName(
            "a @ResponseHeader on an Outcome route is a header of the success response only; the 409 of its "
                    + "refusals and of a thrown type lists none")
    void aResponseHeaderOfAnOutcomeRouteBelongsToTheSuccessResponse(@TempDir Path dir)
            throws Exception {
        Map<String, Object> fragment = fragment(dir);

        Map<String, Object> responses = responses(fragment, "/items/headed");

        Map<String, Object> headers = asMap(asMap(responses.get("200")).get("headers"));
        assertThat(headers).containsOnlyKeys("X-Tag");
        assertThat(asMap(headers.get("X-Tag")).get("description")).isEqualTo("the tag");
        assertThat(asMap(responses.get("409"))).doesNotContainKey("headers");
        assertThat(responses.keySet()).contains("409");
    }

    // Pins WEB-HANDLER-OPENAPI-16.
    @Test
    @DisplayName(
            "ERROR: a @ResponseHeader on a route that returns neither Response nor Outcome still fails the build")
    void aResponseHeaderOnAPlainReturnStillFailsTheBuild(@TempDir Path dir) throws Exception {
        Map<String, String> sources = new LinkedHashMap<>();
        sources.put("com.example.Item", OutcomeFixtures.ITEM_SOURCE);
        sources.put(
                "com.example.PlainHeaderController",
                controller(
                        "PlainHeaderController",
                        """
                            @Get("/items/bare") @ResponseHeader(name = "X-Tag")
                            public static @NotNull Item bare() {
                                return new Item("a");
                            }
                        """));
        Map<String, KekropClass<?>> compiled = VariantsFixtures.compile(dir, sources);
        FragmentContext ctx =
                new FragmentContext(
                        VariantsFixtures.plainClassOf(
                                compiled, "com.example.PlainHeaderController"),
                        VariantsFixtures.neighborsOf(
                                compiled, "com.example.PlainHeaderController"));

        org.assertj.core.api.Assertions.assertThatThrownBy(
                        () -> OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("PlainHeaderController")
                .hasMessageContaining("bare")
                .hasMessageContaining("@ResponseHeader");
    }

    // Pins WEB-HANDLER-OPENAPI-34, WEB-HANDLER-OUTCOME-20.
    @Test
    @DisplayName(
            "the operation of an Outcome<Void, R> route lists a 204 with no content, whatever @Status says, "
                    + "and no 200 or 202")
    void aBodilessSuccessIsA204WithoutContent(@TempDir Path dir) throws Exception {
        Map<String, Object> fragment = fragment(dir, bodilessSources());

        Map<String, Object> responses = responses(fragment, "/items/gone");

        assertThat(responses).containsKey("204").doesNotContainKeys("200", "202", "404");
        assertThat(descriptionOf(responses, "204")).isEqualTo("No Content");
        assertThat(asMap(responses.get("204"))).doesNotContainKey("content");
    }

    // Pins WEB-HANDLER-OPENAPI-34, WEB-HANDLER-OPENAPI-13.
    @Test
    @DisplayName("a @ResponseHeader of an Outcome<Void, R> route is listed on its 204 only")
    void theHeadersOfABodilessSuccessAreListedOnThe204(@TempDir Path dir) throws Exception {
        Map<String, Object> fragment = fragment(dir, bodilessSources());

        Map<String, Object> responses = responses(fragment, "/items/gone");

        Map<String, Object> headers = asMap(asMap(responses.get("204")).get("headers"));
        assertThat(headers).containsOnlyKeys("X-Deleted");
        assertThat(asMap(responses.get("409"))).doesNotContainKey("headers");
    }

    // Pins WEB-HANDLER-OPENAPI-34, WEB-HANDLER-OUTCOME-14.
    @Test
    @DisplayName(
            "an Outcome<Void, R> route lists its refusals as any Outcome route and no Void schema is emitted")
    void theRefusalsOfABodilessRouteAreListedWithoutAVoidSchema(@TempDir Path dir)
            throws Exception {
        Map<String, Object> fragment = fragment(dir, bodilessSources());

        Map<String, Object> schema = schemaOf(responses(fragment, "/items/gone"), "409");

        assertThat(oneOfRefs(schema)).hasSize(2);
        assertThat(documentedCodes(fragment, schema))
                .containsExactlyInAnyOrder("OUT_OF_STOCK", "PRICE_CHANGED");
        assertThat(asMap(asMap(fragment.get("components")).get("schemas")).keySet())
                .noneMatch(name -> name.contains("Void"));
    }

    // Pins WEB-HANDLER-OPENAPI-11.
    @Test
    @DisplayName("PIN: a void route lists a 204 with no content, as before")
    void aVoidRouteIsDescribedAsBefore(@TempDir Path dir) throws Exception {
        Map<String, Object> fragment = fragment(dir, otherBodilessSources());

        Map<String, Object> responses = responses(fragment, "/items/void");

        assertThat(responses).containsKey("204").doesNotContainKey("200");
        assertThat(asMap(responses.get("204"))).doesNotContainKey("content");
    }

    // Pins WEB-HANDLER-OPENAPI-11.
    @Test
    @DisplayName("PIN: a @Nullable Response<Void> route keeps its 200 and 404, as before")
    void aResponseVoidRouteIsDescribedAsBefore(@TempDir Path dir) throws Exception {
        Map<String, Object> fragment = fragment(dir, otherBodilessSources());

        Map<String, Object> responses = responses(fragment, "/items/response");

        assertThat(responses).containsKeys("200", "404").doesNotContainKey("204");
    }

    // Pins WEB-HANDLER-OUTCOME-14, WEB-HANDLER-FAILURECODES-11.
    @Test
    @DisplayName("a route returning a plain Response lists no response of a refusal status")
    void aPlainRouteListsNoRefusalStatus(@TempDir Path dir) throws Exception {
        Map<String, Object> fragment = fragment(dir);

        Map<String, Object> responses = responses(fragment, "/items/plain");

        assertThat(responses).doesNotContainKeys("409", "404");
    }
}
