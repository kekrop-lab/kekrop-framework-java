package org.kekrop.web.handler.route;

import static org.assertj.core.api.Assertions.assertThat;
import static org.kekrop.web.handler.route.VariantsFixtures.asList;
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

/**
 * Task #1000, the OpenAPI fragment of a route whose body holds {@code PatchField<T>} members
 * (WEB-HANDLER-PATCHFIELD-6, WEB-HANDLER-RECORDS-11): the member is listed under its Jackson name as an
 * {@code anyOf} of the schema of {@code T} (a reference included) and {@code {"type": "null"}}, and is never
 * listed in {@code required}, so a DTO of only such members has no {@code required} key.
 */
class PatchFieldOpenApiTest {

    private static final String SCHEMA_CONTROLLER = "com.example.SchemaController";
    private static final Map<String, Object> NULL_SCHEMA = Map.of("type", "null");

    // Pins WEB-HANDLER-PATCHFIELD-6, WEB-HANDLER-RECORDS-11.
    @Test
    @DisplayName(
            "the HeroChanges body lists none of its four PatchField members in required, so its schema has no "
                    + "required key at all")
    void bodyOfOnlyPatchFieldMembersHasNoRequiredKey(@TempDir Path dir) throws Exception {
        Map<String, Object> fragment = fragment(dir);

        Map<String, Object> schema = resolve(fragment, bodySchema(fragment, "/hero-changes"));

        assertThat(asMap(schema.get("properties")))
                .containsOnlyKeys("name", "title", "level", "stats");
        assertThat(schema).doesNotContainKey("required");
    }

    // Pins WEB-HANDLER-PATCHFIELD-6.
    @Test
    @DisplayName(
            "each scalar PatchField member is an anyOf of the schema of T and {type: null}, T first")
    void scalarMembersAreAnyOfTheSchemaOfTAndNull(@TempDir Path dir) throws Exception {
        Map<String, Object> fragment = fragment(dir);

        Map<String, Object> properties = properties(fragment, "/hero-changes");

        assertThat(anyOfT(properties.get("name"))).containsEntry("type", "string");
        assertThat(anyOfT(properties.get("title"))).containsEntry("type", "string");
        assertThat(anyOfT(properties.get("level"))).containsEntry("type", "integer");
        assertThat(asMap(properties.get("name"))).doesNotContainKey("type");
        assertThat(asMap(properties.get("level"))).doesNotContainKey("nullable");
    }

    // Pins WEB-HANDLER-PATCHFIELD-6, WEB-HANDLER-RECORDS-11.
    @Test
    @DisplayName(
            "a PatchField<Stats> member is an anyOf of a reference to the Stats schema and {type: null}, and the "
                    + "Stats schema keeps its own required member")
    void dtoMemberIsAnyOfTheReferenceAndNull(@TempDir Path dir) throws Exception {
        Map<String, Object> fragment = fragment(dir);

        Map<String, Object> stats = asMap(properties(fragment, "/hero-changes").get("stats"));

        List<Object> anyOf = asList(stats.get("anyOf"));
        assertThat(anyOf).hasSize(2);
        assertThat(asMap(anyOf.get(0))).containsOnlyKeys("$ref");
        assertThat(asMap(anyOf.get(1))).isEqualTo(NULL_SCHEMA);
        Map<String, Object> target = resolve(fragment, anyOf.get(0));
        assertThat(asList(target.get("required"))).containsExactly("strength");
    }

    // Pins WEB-HANDLER-PATCHFIELD-6.
    @Test
    @DisplayName(
            "PatchField members over an enum, a List and a union are an anyOf of that schema and {type: null}")
    void enumListAndUnionMembersAreAnyOfTheirSchemaAndNull(@TempDir Path dir) throws Exception {
        Map<String, Object> fragment = fragment(dir);

        Map<String, Object> properties = properties(fragment, "/deep");

        Map<String, Object> color = resolve(fragment, anyOfFirst(properties.get("color")));
        Map<String, Object> items = resolve(fragment, anyOfFirst(properties.get("items")));
        Map<String, Object> change = resolve(fragment, anyOfFirst(properties.get("change")));
        assertThat(asList(color.get("enum"))).containsExactly("RED", "GREEN", "BLUE");
        assertThat(items.get("type")).isEqualTo("array");
        assertThat(resolve(fragment, items.get("items")).get("properties")).isNotNull();
        assertThat(change).containsKey("oneOf");
        anyOfT(properties.get("color"));
        anyOfT(properties.get("items"));
        anyOfT(properties.get("change"));
    }

    // Pins WEB-HANDLER-PATCHFIELD-6, WEB-HANDLER-RECORDS-11.
    @Test
    @DisplayName(
            "a DTO that mixes a required member with a PatchField one lists only the required member")
    void mixedDtoListsOnlyTheRequiredMember(@TempDir Path dir) throws Exception {
        Map<String, Object> fragment = fragment(dir);

        Map<String, Object> schema = resolve(fragment, bodySchema(fragment, "/mixed"));

        assertThat(asMap(schema.get("properties"))).containsOnlyKeys("id", "note");
        assertThat(asList(schema.get("required"))).containsExactly("id");
        anyOfT(asMap(schema.get("properties")).get("note"));
    }

    // Pins WEB-HANDLER-PATCHFIELD-6.
    @Test
    @DisplayName(
            "PatchField members at any depth (a nested record, a List element record, a variant record) are "
                    + "nullable and never required")
    void nestedMembersAreNullableAndNeverRequired(@TempDir Path dir) throws Exception {
        Map<String, Object> fragment = fragment(dir);

        Map<String, Object> outer = resolve(fragment, bodySchema(fragment, "/outer"));

        Map<String, Object> inner = resolve(fragment, asMap(outer.get("properties")).get("inner"));
        Map<String, Object> inners =
                resolve(fragment, asMap(outer.get("properties")).get("inners"));
        Map<String, Object> element = resolve(fragment, inners.get("items"));
        assertThat(inner).doesNotContainKey("required");
        assertThat(element).doesNotContainKey("required");
        assertThat(anyOfT(asMap(inner.get("properties")).get("n")))
                .containsEntry("type", "integer");
        assertThat(anyOfT(asMap(element.get("properties")).get("n")))
                .containsEntry("type", "integer");
        Map<String, Object> edit =
                asMap(
                        asMap(asMap(fragment.get("components")).get("schemas"))
                                .get("com.example.Edit"));
        assertThat(asList(edit.get("required"))).doesNotContain("value");
        anyOfT(asMap(edit.get("properties")).get("value"));
    }

    // Pins WEB-HANDLER-PATCHFIELD-6, WEB-HANDLER-RECORDS-10.
    @Test
    @DisplayName(
            "a PatchField member sits under its Jackson name, and its @Doc and @Example apply as for a T member")
    void jacksonNameDocAndExampleApply(@TempDir Path dir) throws Exception {
        Map<String, Object> fragment = fragment(dir, true);

        Map<String, Object> body = asMap(operation(fragment, "/documented").get("requestBody"));
        Map<String, Object> schema = resolve(fragment, bodySchema(fragment, "/documented"));

        assertThat(asMap(schema.get("properties"))).containsOnlyKeys("display_name");
        anyOfT(asMap(schema.get("properties")).get("display_name"));
        assertThat(schema).doesNotContainKey("required");
        assertThat(String.valueOf(asMap(schema.get("properties")).get("display_name")))
                .contains("The name shown to players");
        assertThat(String.valueOf(body)).contains("Aria");
    }

    /** Asserts {@code node} is exactly {@code anyOf: [T, {type: null}]} and returns {@code T}. */
    @NotNull
    private static Map<String, Object> anyOfT(@NotNull Object node) {
        List<Object> anyOf = asList(asMap(node).get("anyOf"));
        assertThat(anyOf).as("anyOf of %s", node).hasSize(2);
        assertThat(asMap(anyOf.get(1))).isEqualTo(NULL_SCHEMA);
        return asMap(anyOf.get(0));
    }

    @NotNull
    private static Object anyOfFirst(@NotNull Object node) {
        return asList(asMap(node).get("anyOf")).getFirst();
    }

    @NotNull
    private static Map<String, Object> properties(
            @NotNull Map<String, Object> fragment, @NotNull String path) {
        return asMap(resolve(fragment, bodySchema(fragment, path)).get("properties"));
    }

    @NotNull
    private static Object bodySchema(@NotNull Map<String, Object> fragment, @NotNull String path) {
        Map<String, Object> content =
                asMap(asMap(operation(fragment, path).get("requestBody")).get("content"));
        return asMap(content.get("application/json")).get("schema");
    }

    @NotNull
    private static Map<String, Object> operation(
            @NotNull Map<String, Object> fragment, @NotNull String path) {
        Map<String, Object> pathItem = asMap(asMap(fragment.get("paths")).get(path));
        return asMap(pathItem.get("post"));
    }

    @NotNull
    private static Map<String, Object> fragment(@NotNull Path dir) throws Exception {
        return fragment(dir, false);
    }

    /** The fragment of the schema routes, plus the {@code /documented} route when {@code documented}. */
    @NotNull
    private static Map<String, Object> fragment(@NotNull Path dir, boolean documented)
            throws Exception {
        Map<String, String> sources = PatchFieldBodyCheckTest.sources();
        sources.put(
                "com.example.Mixed",
                """
                package com.example;
                import org.jetbrains.annotations.NotNull;
                import org.kekrop.web.PatchField;
                public record Mixed(@NotNull String id, PatchField<String> note) {
                }
                """);
        sources.put(
                "com.example.Documented",
                """
                package com.example;
                import com.fasterxml.jackson.annotation.JsonProperty;
                import org.kekrop.web.Doc;
                import org.kekrop.web.Example;
                import org.kekrop.web.PatchField;
                public record Documented(@JsonProperty("display_name") @Doc("The name shown to players")
                                         @Example("Aria") PatchField<String> displayName) {
                }
                """);
        sources.put(
                SCHEMA_CONTROLLER,
                VariantsFixtures.controller(
                        "SchemaController",
                        VariantsFixtures.postRoute("heroChanges", "/hero-changes", "HeroChanges"),
                        VariantsFixtures.postRoute("deep", "/deep", "Deep"),
                        VariantsFixtures.postRoute("mixed", "/mixed", "Mixed"),
                        VariantsFixtures.postRoute("outer", "/outer", "Outer"),
                        VariantsFixtures.postRoute("op", "/op", "Op"),
                        documented
                                ? VariantsFixtures.postRoute(
                                        "documented", "/documented", "Documented")
                                : ""));
        sources.remove("com.example.ChangesController");
        Map<String, KekropClass<?>> compiled = VariantsFixtures.compile(dir, sources);
        FragmentContext ctx =
                new FragmentContext(
                        VariantsFixtures.plainClassOf(compiled, SCHEMA_CONTROLLER),
                        VariantsFixtures.neighborsOf(compiled, SCHEMA_CONTROLLER));
        OpenApiFragmentGenerator.generate(ctx, HttpVerb.POST);
        return ctx.fragment();
    }
}
