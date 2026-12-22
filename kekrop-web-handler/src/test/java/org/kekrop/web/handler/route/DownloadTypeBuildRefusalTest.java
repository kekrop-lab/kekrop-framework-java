package org.kekrop.web.handler.route;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.kekrop.web.handler.route.DownloadFixtures.helper;
import static org.kekrop.web.handler.route.DownloadFixtures.route;
import static org.kekrop.web.handler.route.VariantsFixtures.asMap;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The build failures of {@code @DownloadType} (Task #1062): each names the class, the method and the cause, and
 * the offending entry where there is one, and fails with a {@link RouteTableException}. Every refusal is paired
 * with the valid neighbouring shape that generates, so that a refusal is never a side effect of the fixture.
 *
 * <p>The fixtures are real Java sources compiled by {@code javac} and read back through the model.
 */
@DisplayName("@DownloadType build failures")
class DownloadTypeBuildRefusalTest {

    private static final String CONTROLLER = "com.example.Refused";
    private static final String METHOD = "probe";
    private static final String ANNOTATION = "DownloadType";

    @NotNull
    private static String typed(@NotNull String entries) {
        return "@DownloadType({%s})".formatted(entries);
    }

    @NotNull
    private static String quoted(@NotNull String entry) {
        return "\"%s\"".formatted(entry);
    }

    /** The one route of the controller: a download route with the given {@code @DownloadType} entries. */
    @NotNull
    private static String downloadRoute(@NotNull String annotation) {
        return route(METHOD, "/files/probe", annotation, "@NotNull DownloadFile");
    }

    /** Generates the controller of {@code routes} in a directory of its own, for the {@code GET} verb. */
    private static void generate(@NotNull Path dir, @NotNull String... routes) throws Exception {
        DownloadFixtures.prepare(Files.createTempDirectory(dir, "case"), "Refused", routes)
                .generate(HttpVerb.GET);
    }

    /** The generated fragment of the controller of {@code routes}, for the neighbouring valid shapes. */
    @NotNull
    private static Map<String, Object> fragmentOf(@NotNull Path dir, @NotNull String... routes)
            throws Exception {
        return DownloadFixtures.prepare(Files.createTempDirectory(dir, "case"), "Refused", routes)
                .getFragment();
    }

    private static void assertRefused(
            @NotNull Path dir, @NotNull String[] routes, @NotNull String... mentioned) {
        var thrown =
                assertThatThrownBy(() -> generate(dir, routes))
                        .as("build failure naming %s", List.of(mentioned))
                        .isInstanceOf(RouteTableException.class)
                        .hasMessageContaining(CONTROLLER)
                        .hasMessageContaining(ANNOTATION);
        for (String text : mentioned) {
            thrown.hasMessageContaining(text);
        }
    }

    private static void assertRefusedEntry(@NotNull Path dir, @NotNull String entry)
            throws Exception {
        String[] routes = {
            downloadRoute(typed("%s, %s".formatted(quoted("image/png"), quoted(entry))))
        };

        assertRefused(dir, routes, METHOD, entry);
    }

    // Pins WEB-HANDLER-OPENAPI-27.
    @Test
    @DisplayName(
            "a @DownloadType on a method that has no verb annotation fails the build, naming class and method")
    void aDownloadTypeOnANonRouteMethodFails(@TempDir Path dir) {
        String[] routes = {
            route("ok", "/files/ok", "@NotNull DownloadFile"),
            helper("notARoute", typed(quoted("image/png")), "@NotNull DownloadFile")
        };

        assertRefused(dir, routes, "notARoute");
    }

    // Pins WEB-HANDLER-OPENAPI-27.
    @Test
    @DisplayName(
            "a @DownloadType on a non-route method of a controller whose routes carry none still fails")
    void aDownloadTypeOnANonRouteMethodAmongPlainRoutesFails(@TempDir Path dir) {
        String[] routes = {
            route("ok", "/files/ok", "@NotNull Item"),
            helper("loadFile", typed(quoted("image/png")), "@NotNull DownloadFile")
        };

        assertRefused(dir, routes, "loadFile");
    }

    // Pins WEB-HANDLER-OPENAPI-27, WEB-HANDLER-OPENAPI-24.
    @Test
    @DisplayName(
            "neighbour: a download route with @DownloadType next to an unannotated non-route method generates")
    void aDownloadRouteNextToANonRouteMethodGenerates(@TempDir Path dir) throws Exception {
        Map<String, Object> fragment =
                fragmentOf(
                        dir,
                        downloadRoute(typed(quoted("image/png"))),
                        helper("notARoute", "", "@NotNull DownloadFile"));

        assertThat(asMap(fragment.get("paths"))).containsOnlyKeys("/files/probe");
    }

    // Pins WEB-HANDLER-OPENAPI-28.
    @Test
    @DisplayName(
            "a @DownloadType on a route that returns a DTO fails the build, naming class, method and DownloadFile")
    void aDownloadTypeOnADtoRouteFails(@TempDir Path dir) {
        String[] routes = {
            route(METHOD, "/files/probe", typed(quoted("image/png")), "@NotNull Item")
        };

        assertRefused(dir, routes, METHOD, "DownloadFile");
    }

    // Pins WEB-HANDLER-OPENAPI-28.
    @Test
    @DisplayName(
            "a @DownloadType on a void route fails the build, naming class, method and DownloadFile")
    void aDownloadTypeOnAVoidRouteFails(@TempDir Path dir) {
        String[] routes = {route(METHOD, "/files/probe", typed(quoted("image/png")), "void")};

        assertRefused(dir, routes, METHOD, "DownloadFile");
    }

    // Pins WEB-HANDLER-OPENAPI-28.
    @Test
    @DisplayName("a @DownloadType on a route that returns a List of DownloadFile fails the build")
    void aDownloadTypeOnAListOfDownloadFilesFails(@TempDir Path dir) {
        String[] routes = {
            route(
                    METHOD,
                    "/files/probe",
                    typed(quoted("image/png")),
                    "@NotNull java.util.List<DownloadFile>")
        };

        assertRefused(dir, routes, METHOD, "DownloadFile");
    }

    // Pins WEB-HANDLER-OPENAPI-28.
    @Test
    @DisplayName("a @DownloadType on a Response<DTO> route fails the build")
    void aDownloadTypeOnAResponseOfADtoFails(@TempDir Path dir) {
        String[] routes = {
            route(METHOD, "/files/probe", typed(quoted("image/png")), "@NotNull Response<Item>")
        };

        assertRefused(dir, routes, METHOD, "DownloadFile");
    }

    // Pins WEB-HANDLER-OPENAPI-28.
    @Test
    @DisplayName(
            "a @DownloadType on an Outcome whose success body is not a DownloadFile fails the build")
    void aDownloadTypeOnAnOutcomeOfADtoFails(@TempDir Path dir) {
        String[] routes = {
            route(
                    METHOD,
                    "/files/probe",
                    typed(quoted("image/png")),
                    "@NotNull Outcome<Item, Refusal>")
        };

        assertRefused(dir, routes, METHOD, "DownloadFile");
    }

    // Pins WEB-HANDLER-OPENAPI-28, WEB-HANDLER-OPENAPI-24.
    @Test
    @DisplayName("neighbour: @DownloadType on every accepted download form generates")
    void aDownloadTypeOnEveryAcceptedFormGenerates(@TempDir Path dir) throws Exception {
        String annotation = typed(quoted("image/png"));

        Map<String, Object> fragment =
                fragmentOf(
                        dir,
                        route("bare", "/forms/bare", annotation, "@NotNull DownloadFile"),
                        route(
                                "nullable",
                                "/forms/nullable",
                                annotation + " @Nullable",
                                "DownloadFile"),
                        route(
                                "response",
                                "/forms/response",
                                annotation,
                                "@NotNull Response<DownloadFile>"),
                        route(
                                "outcome",
                                "/forms/outcome",
                                annotation,
                                "@NotNull Outcome<DownloadFile, Refusal>"));

        assertThat(asMap(fragment.get("paths")))
                .containsOnlyKeys(
                        "/forms/bare", "/forms/nullable", "/forms/response", "/forms/outcome");
    }

    // Pins WEB-HANDLER-OPENAPI-29.
    @Test
    @DisplayName("an empty @DownloadType list fails the build, naming class and method")
    void anEmptyListFails(@TempDir Path dir) {
        String[] routes = {downloadRoute(typed(""))};

        assertRefused(dir, routes, METHOD);
    }

    // Pins WEB-HANDLER-OPENAPI-29, WEB-HANDLER-OPENAPI-26.
    @Test
    @DisplayName(
            "an empty list is no way to ask for the default: the route without the annotation generates it")
    void theDefaultComesFromNoAnnotationOnly(@TempDir Path dir) throws Exception {
        Map<String, Object> fragment =
                fragmentOf(dir, route(METHOD, "/files/probe", "@NotNull DownloadFile"));

        assertThat(asMap(fragment.get("paths"))).containsOnlyKeys("/files/probe");
    }

    // Pins WEB-HANDLER-OPENAPI-30.
    @Test
    @DisplayName("an empty-string entry fails the build, naming class and method")
    void anEmptyEntryFails(@TempDir Path dir) {
        String[] routes = {downloadRoute(typed("\"image/png\", \"\""))};

        assertRefused(dir, routes, METHOD);
    }

    // Pins WEB-HANDLER-OPENAPI-30.
    @Test
    @DisplayName("an entry of whitespace only fails the build, naming class, method and the entry")
    void aWhitespaceOnlyEntryFails(@TempDir Path dir) throws Exception {
        assertRefusedEntry(dir, "  ");
    }

    // Pins WEB-HANDLER-OPENAPI-30.
    @Test
    @DisplayName("a blank entry first in the list fails the build as well")
    void aBlankFirstEntryFails(@TempDir Path dir) {
        String[] routes = {downloadRoute(typed("\"   \", \"image/png\""))};

        assertRefused(dir, routes, METHOD, "   ");
    }

    /** The entries that are no {@code type/subtype} media type, each with its own way of being wrong. */
    @NotNull
    private static List<String> malformedEntries() {
        return List.of(
                "text/plain; charset=UTF-8",
                "image/*",
                "*/*",
                "image/png ",
                " image/png",
                "image /png",
                "image/ png",
                "imagepng",
                "image/png/extra",
                "/png",
                "image/",
                "-image/png",
                "image/.png",
                "image/pn,g",
                "image/pn(g)",
                "image/pn@g",
                "imäge/png");
    }

    // Pins WEB-HANDLER-OPENAPI-31.
    @Test
    @DisplayName(
            "an entry that is not a well-formed type/subtype fails the build, naming class, method and the entry")
    void aMalformedEntryFails(@TempDir Path dir) throws Exception {
        for (String entry : malformedEntries()) {
            assertRefusedEntry(dir, entry);
        }
    }

    // Pins WEB-HANDLER-OPENAPI-31.
    @Test
    @DisplayName("a malformed entry is named even when it is the only one")
    void aMalformedOnlyEntryFails(@TempDir Path dir) {
        String[] routes = {downloadRoute(typed(quoted("image/*")))};

        assertRefused(dir, routes, METHOD, "image/*");
    }

    // Pins WEB-HANDLER-OPENAPI-31, WEB-HANDLER-OPENAPI-25.
    @Test
    @DisplayName(
            "neighbour: names of letters, digits and the restricted characters are well formed and kept as written")
    void wellFormedEntriesGenerateAsWritten(@TempDir Path dir) throws Exception {
        List<String> entries =
                List.of(
                        "a/b",
                        "9/9",
                        "image/svg+xml",
                        "application/vnd.api+json",
                        "application/x-www-form-urlencoded",
                        "a!#$&-^_.+/b!#$&-^_.+",
                        "Image/PNG");

        Map<String, Object> fragment =
                fragmentOf(
                        dir,
                        downloadRoute(
                                typed(
                                        entries.stream()
                                                .map(DownloadTypeBuildRefusalTest::quoted)
                                                .collect(Collectors.joining(", ")))));

        Map<String, Object> responses =
                asMap(
                        asMap(asMap(asMap(fragment.get("paths")).get("/files/probe")).get("get"))
                                .get("responses"));
        Map<String, Object> content = asMap(asMap(responses.get("200")).get("content"));
        assertThat(new ArrayList<>(content.keySet())).containsExactlyElementsOf(entries);
    }

    // Pins WEB-HANDLER-OPENAPI-32.
    @Test
    @DisplayName(
            "a duplicate entry, compared without regard to case, fails the build, naming class, method and entry")
    void aCaseInsensitiveDuplicateFails(@TempDir Path dir) {
        String[] routes = {downloadRoute(typed("\"image/png\", \"Image/PNG\""))};

        assertThatThrownBy(() -> generate(dir, routes))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining(CONTROLLER)
                .hasMessageContaining(METHOD)
                .hasMessageContaining(ANNOTATION)
                .message()
                .containsIgnoringCase("image/png");
    }

    // Pins WEB-HANDLER-OPENAPI-32.
    @Test
    @DisplayName("an exact duplicate, with other entries between the two, fails the build")
    void anExactDuplicateFails(@TempDir Path dir) {
        String[] routes = {downloadRoute(typed("\"image/png\", \"text/csv\", \"image/png\""))};

        assertThatThrownBy(() -> generate(dir, routes))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining(CONTROLLER)
                .hasMessageContaining(METHOD)
                .hasMessageContaining(ANNOTATION)
                .message()
                .contains("image/png");
    }

    // Pins WEB-HANDLER-OPENAPI-32, WEB-HANDLER-OPENAPI-25.
    @Test
    @DisplayName("neighbour: two entries of one type that differ in the subtype are no duplicate")
    void distinctEntriesGenerate(@TempDir Path dir) throws Exception {
        Map<String, Object> fragment =
                fragmentOf(
                        dir, downloadRoute(typed("\"image/png\", \"image/png2\", \"image2/png\"")));

        assertThat(asMap(fragment.get("paths"))).containsOnlyKeys("/files/probe");
    }
}
