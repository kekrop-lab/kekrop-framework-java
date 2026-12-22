package org.kekrop.it.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.jetbrains.annotations.NotNull;

/**
 * A small shared JSON-tree reader for a {@code ProblemDetails}-shaped error body, used by every
 * {@code *IT} suite that asserts on the machine-readable {@code code}/{@code
 * errors} members. Deliberately plain Jackson tree parsing, never {@code
 * KekropJson.readValue(..., org.kekrop.web.core.problem.ProblemDetails.class)}: that record's own
 * constructor rejects a {@code null errors}, and {@code ProblemDetails} itself omits {@code errors}
 * from the wire when empty ({@code JsonInclude.Include#NON_EMPTY}, by design) — so a direct record bind
 * fails on every error body this Task's own tests exercise that carries no violations. Reading the tree
 * directly sidesteps that gap rather than changing {@code kekrop-web-core} (a second module, out of
 * this Task's own scope — reported as a loose end instead).
 */
final class ProblemBodies {

    private static final @NotNull ObjectMapper MAPPER = new ObjectMapper();

    private ProblemBodies() {
    }

    /**
     * The response body's {@code code} member, always present on an error response.
     *
     * @param body the raw JSON response body
     * @return the {@code code} value
     * @throws Exception if {@code body} is not valid JSON
     */
    static @NotNull String code(@NotNull String body) throws Exception {
        return MAPPER.readTree(body).path("code").asText();
    }

    /**
     * Whether the response body carries an {@code errors} member at all — omitted from the wire when
     * empty.
     *
     * @param body the raw JSON response body
     * @return {@code true} iff {@code errors} is present
     * @throws Exception if {@code body} is not valid JSON
     */
    static boolean hasErrors(@NotNull String body) throws Exception {
        return MAPPER.readTree(body).has("errors");
    }

    /**
     * The response body's {@code errors} member, each entry carrying its own {@code code} and,
     * possibly, {@code field}.
     *
     * @param body the raw JSON response body
     * @return the {@code errors} array node, possibly a missing node when absent
     * @throws Exception if {@code body} is not valid JSON
     */
    static @NotNull JsonNode errors(@NotNull String body) throws Exception {
        return MAPPER.readTree(body).path("errors");
    }
}
