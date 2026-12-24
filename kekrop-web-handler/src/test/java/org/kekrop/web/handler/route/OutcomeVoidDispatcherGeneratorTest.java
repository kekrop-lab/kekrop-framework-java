package org.kekrop.web.handler.route;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.kekrop.web.handler.route.OutcomeFixtures.assertOnlyProblemContentType;
import static org.kekrop.web.handler.route.OutcomeFixtures.controller;
import static org.kekrop.web.handler.route.OutcomeFixtures.plus;
import static org.kekrop.web.handler.route.OutcomeFixtures.twoConflictSources;

import java.nio.file.Path;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.web.handler.route.DispatcherGeneratorTest.Harness;
import org.kekrop.web.handler.route.OutcomeFixtures.Generated;

/**
 * The generated dispatcher of a route returning {@code Outcome<Void, R>}, proven on real bytecode: every
 * generated class goes through the shared {@code ClassFile.verify} helper before it is loaded; a success
 * answers {@code 204} with no body and no {@code Content-Type}, and a refusal as on any {@code Outcome} route.
 * Also pins the answers of a {@code void} and a {@code Response<Void>} route.
 *
 * <p>The fixtures are real Java sources compiled by {@code javac} and read back through the model.
 */
class OutcomeVoidDispatcherGeneratorTest {

    @NotNull
    private static Generated generate(
            @NotNull Path dir, @NotNull String name, @NotNull String... routes) throws Exception {
        Map<String, String> sources =
                plus(twoConflictSources(), "com.example." + name, controller(name, routes));
        return OutcomeFixtures.generate(dir, name, sources, HttpVerb.GET, "Get");
    }

    private static void assertNoContent(@NotNull Harness.CapturedResponse response) {
        assertThat(response.status).isEqualTo(204);
        assertThat(response.body).isEmpty();
        assertThat(response.headers.keySet())
                .noneMatch(header -> header.equalsIgnoreCase("Content-Type"));
    }

    // Pins WEB-HANDLER-OUTCOME-20, WEB-HANDLER-DISPATCHER-8, WEB-OUTCOME-5.
    @Test
    @DisplayName(
            "an Outcome<Void, R> route without @Nullable builds, and Outcome.ok() answers 204 with no body, "
                    + "no Content-Type, no header and no cookie")
    void aBodilessSuccessAnswers204(@TempDir Path dir) throws Exception {
        Generated route =
                generate(
                        dir,
                        "BodilessController",
                        """
                            @Get("/items/gone")
                            public static @NotNull Outcome<Void, Refusal> gone() {
                                return Outcome.ok();
                            }
                        """);

        Harness.CapturedResponse response = route.call("GET", "/items/gone");

        assertNoContent(response);
        assertThat(response.headers).isEmpty();
        assertThat(response.cookies).isEmpty();
    }

    // Pins WEB-HANDLER-OUTCOME-20, WEB-HANDLER-OUTCOME-3.
    @Test
    @DisplayName(
            "a success carrying a Response<Void> answers 204 with its headers and cookies and no Content-Type")
    void theHeadersAndCookiesOfABodilessSuccessAreSent(@TempDir Path dir) throws Exception {
        Generated route =
                generate(
                        dir,
                        "BodilessHeaderController",
                        """
                            @Get("/items/gone")
                            public static @NotNull Outcome<Void, Refusal> gone() {
                                return Outcome.ok(Response.<Void>of(null).header("X-Deleted", "1")
                                        .cookie(ResponseCookie.builder("session", "abc").build()));
                            }
                        """);

        Harness.CapturedResponse response = route.call("GET", "/items/gone");

        assertNoContent(response);
        assertThat(response.headers).containsOnlyKeys("X-Deleted");
        assertThat(response.headers.get("X-Deleted")).containsExactly("1");
        assertThat(response.cookies).hasSize(1);
    }

    // Pins WEB-HANDLER-OUTCOME-20, WEB-HANDLER-DISPATCHER-8.
    @Test
    @DisplayName(
            "204 takes precedence over @Status(200) and @Status(202) on an Outcome<Void, R> route")
    void theNoContentStatusWinsOverTheStatusOfTheRoute(@TempDir Path dir) throws Exception {
        Generated route =
                generate(
                        dir,
                        "BodilessStatusController",
                        """
                            @Get("/items/ok") @Status(200)
                            public static @NotNull Outcome<Void, Refusal> ok() {
                                return Outcome.ok(Response.<Void>of(null));
                            }
                        """,
                        """
                            @Get("/items/accepted") @Status(202)
                            public static @NotNull Outcome<Void, Refusal> accepted() {
                                return Outcome.ok(Response.<Void>of(null));
                            }
                        """);

        Harness.CapturedResponse ok = route.call("GET", "/items/ok");
        Harness.CapturedResponse accepted = route.call("GET", "/items/accepted");

        assertNoContent(ok);
        assertNoContent(accepted);
    }

    // Pins WEB-HANDLER-OUTCOME-20, WEB-HANDLER-OUTCOME-4.
    @Test
    @DisplayName(
            "a refusal of an Outcome<Void, R> route answers its own status, code and typed members with no "
                    + "header or cookie of the route")
    void aRefusalOfABodilessRouteAnswersItsOwnProblem(@TempDir Path dir) throws Exception {
        Generated route =
                generate(
                        dir,
                        "BodilessRefusalController",
                        """
                            @Get("/items/clash") @Status(202)
                            public static @NotNull Outcome<Void, Refusal> clash() {
                                return Outcome.refuse(new OutOfStock("A-1", 0));
                            }
                        """);

        Harness.CapturedResponse response = route.call("GET", "/items/clash");

        assertThat(response.status).isEqualTo(409);
        assertThat(DispatcherGeneratorTest.bodyOf(response))
                .containsEntry("code", "OUT_OF_STOCK")
                .containsEntry("detail", "No stock left for A-1")
                .containsEntry("sku", "A-1")
                .containsEntry("left", 0);
        assertOnlyProblemContentType(response);
    }

    // Pins WEB-HANDLER-OUTCOME-20, WEB-HANDLER-DISPATCHER-16.
    @Test
    @DisplayName(
            "a not-modified outcome of an Outcome<Void, R> route throws an IllegalStateException naming the "
                    + "controller and the method, so the internal-failure path answers 500; nothing is written")
    void aNotModifiedBodilessOutcomeThrowsAndWritesNothing(@TempDir Path dir) throws Exception {
        Generated route =
                generate(
                        dir,
                        "BodilessNotModifiedController",
                        """
                            @Get("/items/stale")
                            public static @NotNull Outcome<Void, Refusal> stale() {
                                return Outcome.ok(Response.<Void>notModified("\\"v1\\""));
                            }
                        """);

        Harness.CapturedResponse response = new Harness.CapturedResponse();
        response.status = 0; // no status an answer could set, so any write of one shows

        assertThatThrownBy(() -> route.call("GET", "/items/stale", response))
                .hasRootCauseInstanceOf(IllegalStateException.class)
                .rootCause()
                .hasMessageContaining("com.example.BodilessNotModifiedController")
                .hasMessageContaining("stale");

        assertThat(response.status).isZero();
        assertThat(response.headers).isEmpty();
        assertThat(response.cookies).isEmpty();
        assertThat(response.body).isEmpty();
        assertThat(response.streamedBody).isNull();
    }

    // Pins WEB-HANDLER-OUTCOME-20, WEB-HANDLER-DISPATCHER-8.
    @Test
    @DisplayName(
            "the route table of an Outcome<Void, R> route has success code 204 and the refusal statuses")
    void theRouteTableRecords204(@TempDir Path dir) throws Exception {
        Map<String, String> sources =
                plus(
                        twoConflictSources(),
                        "com.example.BodilessTableController",
                        controller(
                                "BodilessTableController",
                                """
                                    @Get("/items/gone") @Status(202)
                                    public static @NotNull Outcome<Void, Refusal> gone() {
                                        return Outcome.refuse(new OutOfStock("A-1", 0));
                                    }
                                """));

        RouteTable table = OutcomeFixtures.routeTable(dir, sources);

        assertThat(table.entries())
                .singleElement()
                .satisfies(entry -> {
                    assertThat(entry.successCode()).isEqualTo(204);
                    assertThat(entry.failureCodes()).contains(409, 500);
                });
    }

    // Pins WEB-HANDLER-DISPATCHER-8.
    @Test
    @DisplayName(
            "PIN: a void route answers 204 and a @Nullable Response<Void> route returning a null body "
                    + "answers 404 with an empty body")
    void theOtherBodilessShapesAnswerAsBefore(@TempDir Path dir) throws Exception {
        Generated route =
                generate(
                        dir,
                        "BodilessPinController",
                        """
                            @Get("/items/void") @Status(202)
                            public static void plain() {
                            }
                        """,
                        """
                            @Get("/items/response")
                            public static @Nullable Response<Void> response() {
                                return Response.of(null);
                            }
                        """);

        Harness.CapturedResponse plain = route.call("GET", "/items/void");
        Harness.CapturedResponse response = route.call("GET", "/items/response");

        assertNoContent(plain);
        assertThat(response.status).isEqualTo(404);
        assertThat(response.body).isEmpty();
    }
}
