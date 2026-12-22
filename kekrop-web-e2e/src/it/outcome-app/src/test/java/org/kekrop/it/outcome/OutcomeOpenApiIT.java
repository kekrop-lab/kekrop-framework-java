package org.kekrop.it.outcome;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import com.fasterxml.jackson.databind.JsonNode;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * What an API reader sees of a route returning {@code Outcome}: the OpenAPI document the server serves lists the
 * {@code 409} of the refusals with both codes, as a {@code oneOf} of the two refusal schemas (and, on the
 * {@code @Idempotent} route, the store's own problem beside them), each schema emitted once into
 * {@code components.schemas} with its own members.
 */
// Pins WEB-HANDLER-OUTCOME-14
// Pins WEB-HANDLER-OUTCOME-15
// Pins WEB-HANDLER-OUTCOME-16
class OutcomeOpenApiIT extends OutcomeE2eSupport {

    private static final @NotNull String SCHEMA_PREFIX = "#/components/schemas/";

    private @NotNull JsonNode response409(@NotNull String path) throws Exception {
        JsonNode response = servedOpenApi().path("paths").path(path).path("post").path("responses").path("409");
        assertThat(response.isMissingNode()).as("a 409 response for %s", path).isFalse();
        return response.path("content").path("application/json").path("schema");
    }

    /** The {@code $ref} targets among the branches of a {@code oneOf}. */
    private static @NotNull List<String> refsOf(@NotNull JsonNode schema) {
        List<String> refs = new ArrayList<>();
        for (JsonNode branch : schema.path("oneOf")) {
            if (branch.has("$ref")) {
                refs.add(branch.path("$ref").asText());
            }
        }
        return refs;
    }

    private @NotNull JsonNode component(@NotNull String ref) throws Exception {
        assertThat(ref).startsWith(SCHEMA_PREFIX);
        JsonNode schema = servedOpenApi().path("components").path("schemas").path(ref.substring(SCHEMA_PREFIX.length()));
        assertThat(schema.isMissingNode()).as("components.schemas holds %s", ref).isFalse();
        return schema;
    }

    private @NotNull Set<String> codesOf(@NotNull JsonNode schema) throws Exception {
        Set<String> codes = new LinkedHashSet<>();
        for (JsonNode branch : schema.path("oneOf")) {
            JsonNode resolved = branch.has("$ref") ? component(branch.path("$ref").asText()) : branch;
            for (JsonNode value : resolved.path("properties").path("code").path("enum")) {
                codes.add(value.asText());
            }
        }
        return codes;
    }

    private static @NotNull List<String> names(@NotNull JsonNode properties) {
        List<String> names = new ArrayList<>();
        properties.fieldNames().forEachRemaining(names::add);
        return names;
    }

    @Test
    @DisplayName("the served document lists 409 of the @Idempotent route as a oneOf of the two refusal references "
            + "and the store's problem, with SLOT_TAKEN, SLOT_CLOSED and IDEMPOTENCY_KEY_IN_PROGRESS")
    void theIdempotentRouteListsBothRefusalsAndTheStoreProblem() throws Exception {
        JsonNode schema = response409("/slots/reserve");

        assertThat(schema.path("oneOf")).as("a oneOf for the status with several body shapes").hasSize(3);
        assertThat(refsOf(schema)).hasSize(2);
        assertThat(codesOf(schema)).contains("SLOT_TAKEN", "SLOT_CLOSED", "IDEMPOTENCY_KEY_IN_PROGRESS");
    }

    @Test
    @DisplayName("the served document lists 409 of the plain route as a oneOf of exactly the two refusal references "
            + "with both codes")
    void thePlainRouteListsBothRefusals() throws Exception {
        JsonNode schema = response409("/slots/book");

        assertThat(refsOf(schema)).hasSize(2);
        assertThat(schema.path("oneOf")).hasSize(2);
        assertThat(codesOf(schema)).containsExactlyInAnyOrder("SLOT_TAKEN", "SLOT_CLOSED");
    }

    @Test
    @DisplayName("each refusal schema in components.schemas has status, title, detail and code, then its own record "
            + "components, and no errors; the two routes share them")
    void theRefusalSchemasAreOneComponentEach() throws Exception {
        List<String> reserveRefs = refsOf(response409("/slots/reserve"));
        List<String> bookRefs = refsOf(response409("/slots/book"));

        assertThat(reserveRefs).containsExactlyInAnyOrderElementsOf(bookRefs);
        List<List<String>> shapes = new ArrayList<>();
        for (String ref : reserveRefs) {
            shapes.add(names(component(ref).path("properties")));
        }
        assertThat(shapes).containsExactlyInAnyOrder(
                List.of("status", "title", "detail", "code", "slot", "holder"),
                List.of("status", "title", "detail", "code", "reason"));
    }

    @Test
    @DisplayName("the 201 response of an Outcome route is still the schema of the success body")
    void theSuccessResponseIsTheSlotSchema() throws Exception {
        JsonNode schema = servedOpenApi().path("paths").path("/slots/book").path("post").path("responses").path("201")
                .path("content").path("application/json").path("schema");

        assertThat(schema.isMissingNode()).isFalse();
        JsonNode resolved = schema.has("$ref") ? component(schema.path("$ref").asText()) : schema;
        assertThat(names(resolved.path("properties"))).containsExactly("name");
    }
}
