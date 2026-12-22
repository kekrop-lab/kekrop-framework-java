package org.kekrop.web.handler.route;

import static org.assertj.core.api.Assertions.assertThat;
import static org.kekrop.web.handler.route.DownloadFixtures.route;
import static org.kekrop.web.handler.route.VariantsFixtures.asList;
import static org.kekrop.web.handler.route.VariantsFixtures.asMap;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The OpenAPI fragment of a route that returns a {@code DownloadFile} (Task #1062): the success response is a
 * binary body whose {@code content} keys are the media types of {@code @DownloadType} in declared order, or
 * {@code application/octet-stream} alone without it; a {@code DownloadFile} in any other position is no download.
 *
 * <p>The fixtures are real Java sources compiled by {@code javac} and read back through the model, so the
 * annotations are the real ones; the controller is compiled once for the whole class.
 */
@DisplayName("OpenAPI of a route that returns a DownloadFile")
class DownloadOpenApiTest {

    private static final String OCTET_STREAM = "application/octet-stream";

    /** Deliberately not in alphabetical order, so a sorted {@code content} fails. */
    private static final List<String> TYPED = List.of("image/png", "image/jpeg", "application/pdf");

    private static final String TYPED_ANNOTATION =
            "@DownloadType({\"image/png\", \"image/jpeg\", \"application/pdf\"})";

    private static final Map<String, Object> BINARY_SCHEMA =
            Map.of("type", "string", "format", "binary");

    @TempDir static Path directory;

    /** The fragment of the controller with every accepted form, plain and with {@code @DownloadType}. */
    private static Map<String, Object> forms;

    /** The fragment of the controller with the positions in which a {@code DownloadFile} is no download. */
    private static Map<String, Object> others;

    @BeforeAll
    static void generateTheFragments() throws Exception {
        forms =
                DownloadFixtures.prepare(
                                Files.createDirectory(directory.resolve("forms")),
                                "Forms",
                                route("plainBare", "/plain/bare", "@NotNull DownloadFile"),
                                route(
                                        "plainBareNullable",
                                        "/plain/bare-nullable",
                                        "@Nullable",
                                        "DownloadFile"),
                                route(
                                        "plainResponse",
                                        "/plain/response",
                                        "@NotNull Response<DownloadFile>"),
                                route(
                                        "plainResponseNullable",
                                        "/plain/response-nullable",
                                        "@Nullable",
                                        "Response<DownloadFile>"),
                                route(
                                        "plainOutcome",
                                        "/plain/outcome",
                                        "@NotNull Outcome<DownloadFile, Refusal>"),
                                route(
                                        "typedBare",
                                        "/typed/bare",
                                        TYPED_ANNOTATION,
                                        "@NotNull DownloadFile"),
                                route(
                                        "typedBareNullable",
                                        "/typed/bare-nullable",
                                        TYPED_ANNOTATION + " @Nullable",
                                        "DownloadFile"),
                                route(
                                        "typedResponse",
                                        "/typed/response",
                                        TYPED_ANNOTATION,
                                        "@NotNull Response<DownloadFile>"),
                                route(
                                        "typedResponseNullable",
                                        "/typed/response-nullable",
                                        TYPED_ANNOTATION + " @Nullable",
                                        "Response<DownloadFile>"),
                                route(
                                        "typedOutcome",
                                        "/typed/outcome",
                                        TYPED_ANNOTATION,
                                        "@NotNull Outcome<DownloadFile, Refusal>"),
                                route(
                                        "headed",
                                        "/headed",
                                        "@ResponseHeader(name = \"X-Tag\", doc = \"the tag\")",
                                        "@NotNull Response<DownloadFile>"),
                                route(
                                        "reversed",
                                        "/order/reversed",
                                        "@DownloadType({\"text/csv\", \"application/json\"})",
                                        "@NotNull DownloadFile"),
                                route(
                                        "mixedCase",
                                        "/order/mixed-case",
                                        "@DownloadType({\"Image/PNG\", \"application/vnd.ms-excel+xml\"})",
                                        "@NotNull DownloadFile"),
                                route(
                                        "single",
                                        "/order/single",
                                        "@DownloadType(\"image/webp\")",
                                        "@NotNull DownloadFile"))
                        .getFragment();
        Map<String, String> extra = new LinkedHashMap<>();
        extra.put(
                "org.kekrop.paging.KekropPage",
                """
                package org.kekrop.paging;
                import java.util.List;
                import org.jetbrains.annotations.NotNull;
                public record KekropPage<T>(@NotNull List<T> items, long total) {
                }
                """);
        extra.put(
                "com.example.Holder",
                """
                package com.example;
                import org.jetbrains.annotations.NotNull;
                import org.kekrop.web.DownloadFile;
                public record Holder(@NotNull DownloadFile file) {
                }
                """);
        extra.put(
                "com.example.Pic",
                """
                package com.example;
                import org.kekrop.web.Variants;
                @Variants(by = "type")
                public sealed interface Pic permits Photo, Note {
                }
                """);
        extra.put(
                "com.example.Photo",
                """
                package com.example;
                import org.jetbrains.annotations.NotNull;
                import org.kekrop.web.DownloadFile;
                import org.kekrop.web.Variant;
                @Variant("photo")
                public record Photo(@NotNull DownloadFile file) implements Pic {
                }
                """);
        extra.put(
                "com.example.Note",
                """
                package com.example;
                import org.jetbrains.annotations.NotNull;
                import org.kekrop.web.Variant;
                @Variant("note")
                public record Note(@NotNull String text) implements Pic {
                }
                """);
        others =
                DownloadFixtures.prepare(
                                Files.createDirectory(directory.resolve("others")),
                                "Others",
                                extra,
                                route(
                                        "list",
                                        "/others/list",
                                        "@NotNull java.util.List<DownloadFile>"),
                                route(
                                        "page",
                                        "/others/page",
                                        "@NotNull org.kekrop.paging.KekropPage<DownloadFile>"),
                                route("holder", "/others/holder", "@NotNull Holder"),
                                route("union", "/others/union", "@NotNull Pic"))
                        .getFragment();
    }

    @NotNull
    private static Map<String, Object> operation(
            @NotNull Map<String, Object> fragment, @NotNull String path) {
        Map<String, Object> pathItem = asMap(asMap(fragment.get("paths")).get(path));
        return asMap(pathItem.get("get"));
    }

    @NotNull
    private static Map<String, Object> responses(
            @NotNull Map<String, Object> fragment, @NotNull String path) {
        return asMap(operation(fragment, path).get("responses"));
    }

    @NotNull
    private static Map<String, Object> success(
            @NotNull Map<String, Object> fragment, @NotNull String path) {
        Map<String, Object> responses = responses(fragment, path);
        assertThat(responses).as("responses of %s", path).containsKey("200");
        return asMap(responses.get("200"));
    }

    @NotNull
    private static List<String> contentKeys(@NotNull Map<String, Object> success) {
        assertThat(success).as("success response").containsKey("content");
        return new ArrayList<>(asMap(success.get("content")).keySet());
    }

    /** The success response of {@code path} is a binary body under exactly {@code mediaTypes}, in that order. */
    private static void assertBinaryAnswer(@NotNull String path, @NotNull List<String> mediaTypes) {
        Map<String, Object> success = success(forms, path);

        assertThat(success)
                .as("%s success response", path)
                .containsOnlyKeys("description", "content");
        assertThat(success.get("description")).isEqualTo("OK");
        assertThat(contentKeys(success))
                .as("%s content keys", path)
                .containsExactlyElementsOf(mediaTypes);
        Map<String, Object> content = asMap(success.get("content"));
        for (String mediaType : mediaTypes) {
            assertThat(content.get(mediaType))
                    .as("%s entry %s: only a binary schema", path, mediaType)
                    .isEqualTo(Map.of("schema", BINARY_SCHEMA));
        }
    }

    private static void assertNotAJsonBody(@NotNull String path) throws Exception {
        Map<String, Object> success = success(forms, path);
        String json = new ObjectMapper().writeValueAsString(success);

        assertThat(success).as("%s success response", path).containsKey("content");
        assertThat(asMap(success.get("content")))
                .as("%s has no JSON content", path)
                .doesNotContainKey("application/json");
        assertThat(json).as("%s has no example", path).doesNotContain("\"example\"");
        assertThat(json).as("%s names no DownloadFile schema", path).doesNotContain("DownloadFile");
    }

    // Pins WEB-HANDLER-OPENAPI-24, WEB-HANDLER-OPENAPI-26.
    @Test
    @DisplayName("a bare DownloadFile return is a binary body under application/octet-stream")
    void aBareDownloadFileIsBinary() {
        assertBinaryAnswer("/plain/bare", List.of(OCTET_STREAM));
    }

    // Pins WEB-HANDLER-OPENAPI-24, WEB-HANDLER-OPENAPI-26.
    @Test
    @DisplayName("a @Nullable DownloadFile return is a binary body under application/octet-stream")
    void aNullableDownloadFileIsBinary() {
        assertBinaryAnswer("/plain/bare-nullable", List.of(OCTET_STREAM));
    }

    // Pins WEB-HANDLER-OPENAPI-24, WEB-HANDLER-OPENAPI-26.
    @Test
    @DisplayName("a Response<DownloadFile> return is a binary body under application/octet-stream")
    void aResponseOfDownloadFileIsBinary() {
        assertBinaryAnswer("/plain/response", List.of(OCTET_STREAM));
    }

    // Pins WEB-HANDLER-OPENAPI-24, WEB-HANDLER-OPENAPI-26.
    @Test
    @DisplayName(
            "a @Nullable Response<DownloadFile> return is a binary body under application/octet-stream")
    void aNullableResponseOfDownloadFileIsBinary() {
        assertBinaryAnswer("/plain/response-nullable", List.of(OCTET_STREAM));
    }

    // Pins WEB-HANDLER-OPENAPI-24, WEB-HANDLER-OPENAPI-26, WEB-HANDLER-OUTCOME-3.
    @Test
    @DisplayName(
            "an Outcome<DownloadFile, R> return is a binary body under application/octet-stream")
    void anOutcomeOfDownloadFileIsBinary() {
        assertBinaryAnswer("/plain/outcome", List.of(OCTET_STREAM));
    }

    // Pins WEB-HANDLER-OPENAPI-24, WEB-HANDLER-OPENAPI-25.
    @Test
    @DisplayName(
            "every accepted form with @DownloadType is a binary body under the media types in declared order")
    void everyAcceptedFormWithTheAnnotationListsItsMediaTypes() {
        assertBinaryAnswer("/typed/bare", TYPED);
        assertBinaryAnswer("/typed/bare-nullable", TYPED);
        assertBinaryAnswer("/typed/response", TYPED);
        assertBinaryAnswer("/typed/response-nullable", TYPED);
        assertBinaryAnswer("/typed/outcome", TYPED);
    }

    // Pins WEB-HANDLER-OPENAPI-24.
    @Test
    @DisplayName(
            "a download answer has no application/json content, no example and no DownloadFile schema")
    void aDownloadAnswerHasNoJsonContentNoExampleAndNoDownloadFileSchema() throws Exception {
        for (String path :
                List.of(
                        "/plain/bare",
                        "/plain/bare-nullable",
                        "/plain/response",
                        "/plain/response-nullable",
                        "/plain/outcome",
                        "/typed/bare",
                        "/typed/bare-nullable",
                        "/typed/response",
                        "/typed/response-nullable",
                        "/typed/outcome")) {
            assertNotAJsonBody(path);
        }

        Map<String, Object> schemas =
                forms.containsKey("components")
                        ? asMap(asMap(forms.get("components")).get("schemas"))
                        : Map.of();
        assertThat(schemas.keySet()).noneMatch(key -> key.contains("DownloadFile"));
    }

    // Pins WEB-HANDLER-OPENAPI-24, WEB-HANDLER-OPENAPI-11.
    @Test
    @DisplayName("the description and the headers of a download answer are those of any route")
    void theHeadersOfADownloadAnswerAreKept() {
        Map<String, Object> success = success(forms, "/headed");

        assertThat(success).containsOnlyKeys("description", "headers", "content");
        assertThat(success.get("description")).isEqualTo("OK");
        assertThat(asMap(success.get("headers"))).containsOnlyKeys("X-Tag");
        assertThat(contentKeys(success)).containsExactly(OCTET_STREAM);
    }

    // Pins WEB-HANDLER-OPENAPI-24.
    @Test
    @DisplayName("the other responses of a download route are those of any route")
    void theOtherResponsesOfADownloadRouteAreThoseOfAnyRoute() {
        Map<String, Object> bare = responses(forms, "/plain/bare");
        Map<String, Object> nullable = responses(forms, "/plain/bare-nullable");
        Map<String, Object> outcome = responses(forms, "/plain/outcome");

        assertThat(bare).containsOnlyKeys("200", "500");
        assertThat(nullable).containsOnlyKeys("200", "404", "500");
        assertThat(outcome).containsOnlyKeys("200", "409", "500");
        assertThat(nullable.get("500")).isEqualTo(bare.get("500"));
        assertThat(outcome.get("500")).isEqualTo(bare.get("500"));
        assertThat(asMap(asMap(asMap(outcome.get("409")).get("content")).get("application/json")))
                .containsKey("schema");
        assertThat(
                        asList(
                                asMap(
                                                asMap(
                                                                asMap(
                                                                                asMap(
                                                                                                outcome
                                                                                                        .get(
                                                                                                                "409"))
                                                                                        .get(
                                                                                                "content"))
                                                                        .get("application/json"))
                                                        .get("schema"))
                                        .get("oneOf")))
                .hasSize(2);
    }

    // Pins WEB-HANDLER-OPENAPI-25.
    @Test
    @DisplayName("the content keys follow the order of the array, not an alphabetical one")
    void theContentKeysFollowTheDeclaredOrder() {
        assertBinaryAnswer("/order/reversed", List.of("text/csv", "application/json"));
    }

    // Pins WEB-HANDLER-OPENAPI-25.
    @Test
    @DisplayName("an entry is spelled as written, with its own case and its +suffix")
    void anEntryIsSpelledAsWritten() {
        assertBinaryAnswer(
                "/order/mixed-case", List.of("Image/PNG", "application/vnd.ms-excel+xml"));
    }

    // Pins WEB-HANDLER-OPENAPI-25.
    @Test
    @DisplayName("a single-entry @DownloadType (the array shorthand) gives that one key")
    void aSingleEntryGivesOneKey() {
        assertBinaryAnswer("/order/single", List.of("image/webp"));
    }

    // Pins WEB-HANDLER-OPENAPI-25.
    @Test
    @DisplayName(
            "the annotation adds nothing but the content keys: the operation is otherwise that of the plain route")
    void theAnnotationAddsNothingElse() {
        Map<String, Object> plain = comparable("/plain/response");
        Map<String, Object> typed = comparable("/typed/response");

        assertThat(typed).isEqualTo(plain);
    }

    /** The operation of {@code path} without its id and without the content of its success response. */
    @NotNull
    private static Map<String, Object> comparable(@NotNull String path) {
        Map<String, Object> operation = new LinkedHashMap<>(operation(forms, path));
        operation.remove("operationId");
        Map<String, Object> responses = new LinkedHashMap<>(asMap(operation.get("responses")));
        Map<String, Object> success = new LinkedHashMap<>(asMap(responses.get("200")));
        success.remove("content");
        responses.put("200", success);
        operation.put("responses", responses);
        return operation;
    }

    // Pins WEB-HANDLER-OPENAPI-26.
    @Test
    @DisplayName(
            "a download route without @DownloadType has exactly one content key, application/octet-stream")
    void aRouteWithoutTheAnnotationHasTheSingleDefaultKey() {
        assertThat(contentKeys(success(forms, "/plain/bare"))).containsExactly(OCTET_STREAM);
        assertThat(contentKeys(success(forms, "/plain/response"))).containsExactly(OCTET_STREAM);
        assertThat(contentKeys(success(forms, "/plain/outcome"))).containsExactly(OCTET_STREAM);
    }

    // Pins WEB-HANDLER-OPENAPI-24.
    @Test
    @DisplayName(
            "a DownloadFile as the element of a List stays a JSON array of the DownloadFile schema")
    void aListOfDownloadFilesIsNoDownload() {
        Map<String, Object> success = success(others, "/others/list");

        assertThat(contentKeys(success)).containsExactly("application/json");
        Map<String, Object> schema =
                asMap(asMap(asMap(success.get("content")).get("application/json")).get("schema"));
        assertThat(schema.get("type")).isEqualTo("array");
        assertThat(asMap(schema.get("items")).get("$ref"))
                .isEqualTo("#/components/schemas/org.kekrop.web.DownloadFile");
    }

    // Pins WEB-HANDLER-OPENAPI-24.
    @Test
    @DisplayName(
            "a DownloadFile as the element of a KekropPage stays a JSON page of the DownloadFile schema")
    void aPageOfDownloadFilesIsNoDownload() {
        Map<String, Object> success = success(others, "/others/page");

        assertThat(contentKeys(success)).containsExactly("application/json");
        assertThat(
                        asMap(
                                        asMap(asMap(success.get("content")).get("application/json"))
                                                .get("schema"))
                                .get("$ref"))
                .isEqualTo("#/components/schemas/DownloadFilePage");
    }

    // Pins WEB-HANDLER-OPENAPI-24.
    @Test
    @DisplayName(
            "a DownloadFile as a member of a DTO stays a JSON object with the DownloadFile schema")
    void aDtoMemberIsNoDownload() {
        Map<String, Object> success = success(others, "/others/holder");

        assertThat(contentKeys(success)).containsExactly("application/json");
        Map<String, Object> schemas = asMap(asMap(others.get("components")).get("schemas"));
        assertThat(schemas).containsKey("com.example.Holder");
        assertThat(
                        asMap(
                                        asMap(
                                                        asMap(schemas.get("com.example.Holder"))
                                                                .get("properties"))
                                                .get("file"))
                                .get("$ref"))
                .isEqualTo("#/components/schemas/org.kekrop.web.DownloadFile");
    }

    // Pins WEB-HANDLER-OPENAPI-24.
    @Test
    @DisplayName("a DownloadFile as a member of a @Variants union variant stays a JSON union")
    void aUnionMemberIsNoDownload() {
        Map<String, Object> success = success(others, "/others/union");

        assertThat(contentKeys(success)).containsExactly("application/json");
        assertThat(
                        asMap(
                                        asMap(asMap(success.get("content")).get("application/json"))
                                                .get("schema"))
                                .get("$ref"))
                .isEqualTo("#/components/schemas/com.example.Pic");
        Map<String, Object> schemas = asMap(asMap(others.get("components")).get("schemas"));
        assertThat(
                        asMap(
                                        asMap(
                                                        asMap(schemas.get("com.example.Photo"))
                                                                .get("properties"))
                                                .get("file"))
                                .get("$ref"))
                .isEqualTo("#/components/schemas/org.kekrop.web.DownloadFile");
    }
}
