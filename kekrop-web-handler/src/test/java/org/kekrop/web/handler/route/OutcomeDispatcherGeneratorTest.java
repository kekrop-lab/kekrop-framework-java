package org.kekrop.web.handler.route;

import static org.assertj.core.api.Assertions.assertThat;
import static org.kekrop.web.handler.route.OutcomeFixtures.assertOnlyProblemContentType;
import static org.kekrop.web.handler.route.OutcomeFixtures.bodyText;
import static org.kekrop.web.handler.route.OutcomeFixtures.controller;
import static org.kekrop.web.handler.route.OutcomeFixtures.plus;
import static org.kekrop.web.handler.route.OutcomeFixtures.refusingRoute;
import static org.kekrop.web.handler.route.OutcomeFixtures.succeedingRoute;
import static org.kekrop.web.handler.route.OutcomeFixtures.twoConflictSources;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.web.handler.route.DispatcherGeneratorTest.Harness;
import org.kekrop.web.handler.route.OutcomeFixtures.Generated;
import org.kekrop.web.handler.route.OutcomeFixtures.Prepared;

/**
 * The generated dispatcher of a route returning {@code Outcome<T, R>} (Task #981), proven on real bytecode:
 * every generated class goes through the shared {@code ClassFile.verify} helper before it is loaded; a success
 * outcome is answered as a returned {@code Response<T>}, and a refusal outcome with the status, the code and the
 * body of its own record, for a sealed refusal interface of two records, for one record and through a permitted
 * sealed sub-interface; a refusal carries no route header or cookie; and the failure-code set of the route holds
 * the status of each refusal.
 *
 * <p>The fixtures are real Java sources compiled by {@code javac} and read back through the model.
 */
class OutcomeDispatcherGeneratorTest {

    private static final String OUTCOME = "Outcome<Item, Refusal>";

    private static final String TWO_REFUSAL_ROUTES =
            String.join(
                    "\n",
                    succeedingRoute("ok", "/items/ok", OUTCOME),
                    refusingRoute(
                            "outOfStock", "/items/out", OUTCOME, "new OutOfStock(\"A-1\", 0)"),
                    refusingRoute(
                            "priceChanged", "/items/price", OUTCOME, "new PriceChanged(250L)"));

    @NotNull
    private static Map<String, String> twoRefusalSources(@NotNull String name) {
        return plus(
                twoConflictSources(), "com.example." + name, controller(name, TWO_REFUSAL_ROUTES));
    }

    // Pins WEB-HANDLER-OUTCOME-1, WEB-HANDLER-OUTCOME-4.
    @Test
    @DisplayName(
            "a route returning Outcome over a sealed interface of two 409 records generates a dispatcher that "
                    + "verifies and answers the first refusal with 409, its code and its body")
    void theFirstRefusalAnswersItsStatusCodeAndBody(@TempDir Path dir) throws Exception {
        Generated route =
                OutcomeFixtures.generate(
                        dir,
                        "TwoRefusalController",
                        twoRefusalSources("TwoRefusalController"),
                        HttpVerb.GET,
                        "Get");

        Harness.CapturedResponse response = route.call("GET", "/items/out");

        assertThat(response.status).isEqualTo(409);
        Map<String, Object> body = DispatcherGeneratorTest.bodyOf(response);
        assertThat(body.keySet())
                .containsExactly("status", "title", "detail", "code", "sku", "left");
        assertThat(body)
                .containsEntry("status", 409)
                .containsEntry("title", "Conflict")
                .containsEntry("detail", "No stock left for A-1")
                .containsEntry("code", "OUT_OF_STOCK")
                .containsEntry("sku", "A-1")
                .containsEntry("left", 0);
        assertThat(body).doesNotContainKey("errors");
    }

    // Pins WEB-HANDLER-OUTCOME-1, WEB-HANDLER-OUTCOME-4.
    @Test
    @DisplayName(
            "the second refusal of the same route answers 409 with its own code and its own components, "
                    + "chosen by the type of the carried refusal")
    void theSecondRefusalAnswersItsOwnCodeAndBody(@TempDir Path dir) throws Exception {
        Generated route =
                OutcomeFixtures.generate(
                        dir,
                        "TwoRefusalSecondController",
                        twoRefusalSources("TwoRefusalSecondController"),
                        HttpVerb.GET,
                        "Get");

        Harness.CapturedResponse response = route.call("GET", "/items/price");

        assertThat(response.status).isEqualTo(409);
        Map<String, Object> body = DispatcherGeneratorTest.bodyOf(response);
        assertThat(body.keySet()).containsExactly("status", "title", "detail", "code", "current");
        assertThat(body)
                .containsEntry("detail", "The price is now 250")
                .containsEntry("code", "PRICE_CHANGED")
                .containsEntry("current", 250);
    }

    // Pins WEB-HANDLER-OUTCOME-3, WEB-HANDLER-DISPATCHER-6.
    @Test
    @DisplayName(
            "the success outcome of the same route answers 200 with the body of the carried response")
    void theSuccessOutcomeAnswersAsAResponse(@TempDir Path dir) throws Exception {
        Generated route =
                OutcomeFixtures.generate(
                        dir,
                        "TwoRefusalSuccessController",
                        twoRefusalSources("TwoRefusalSuccessController"),
                        HttpVerb.GET,
                        "Get");

        Harness.CapturedResponse response = route.call("GET", "/items/ok");

        assertThat(response.status).isEqualTo(200);
        assertThat(bodyText(response)).isEqualTo("{\"name\":\"a\"}");
    }

    // Pins WEB-HANDLER-OUTCOME-4.
    @Test
    @DisplayName(
            "the dispatcher picks the refusal by a generated type test: it uses no reflection and reads no "
                    + "annotation, and calls writeRefusal")
    void theRefusalIsChosenWithoutReflection(@TempDir Path dir) throws Exception {
        Prepared prepared =
                OutcomeFixtures.prepare(
                        dir,
                        "ReflectionFreeController",
                        twoRefusalSources("ReflectionFreeController"));
        Set<String> before = classFilesIn(dir);

        prepared.generate(HttpVerb.GET);
        prepared.harness().buildWriteAndVerifyGenerated();

        String generated = textOfNewClasses(dir, before);
        assertThat(generated)
                .contains("writeRefusal")
                .doesNotContain("java/lang/reflect")
                .doesNotContain("getAnnotation");
    }

    // Pins WEB-HANDLER-OUTCOME-1.
    @Test
    @DisplayName(
            "a route returning Outcome over one refusal record, not an interface, answers its refusal")
    void aSingleRecordIsTheWholeRefusalSet(@TempDir Path dir) throws Exception {
        Map<String, String> sources = new LinkedHashMap<>(twoConflictSources());
        sources.put(
                "com.example.SingleController",
                controller(
                        "SingleController",
                        succeedingRoute("ok", "/items/ok", "Outcome<Item, OutOfStock>"),
                        refusingRoute(
                                "out",
                                "/items/out",
                                "Outcome<Item, OutOfStock>",
                                "new OutOfStock(\"B-2\", 3)")));
        Generated route =
                OutcomeFixtures.generate(dir, "SingleController", sources, HttpVerb.GET, "Get");

        Harness.CapturedResponse response = route.call("GET", "/items/out");

        assertThat(response.status).isEqualTo(409);
        assertThat(DispatcherGeneratorTest.bodyOf(response))
                .containsEntry("code", "OUT_OF_STOCK")
                .containsEntry("sku", "B-2")
                .containsEntry("left", 3);
    }

    // Pins WEB-HANDLER-OUTCOME-1, WEB-HANDLER-OUTCOME-4.
    @Test
    @DisplayName(
            "a record reached through a permitted sealed sub-interface is in the refusal set and answers "
                    + "its own status and code, while a sibling of another status keeps its own")
    void aSealedSubInterfaceIsWalked(@TempDir Path dir) throws Exception {
        Map<String, String> sources = new LinkedHashMap<>();
        sources.put("com.example.Item", OutcomeFixtures.ITEM_SOURCE);
        sources.put(
                "com.example.Failure",
                """
                package com.example;
                import org.kekrop.web.KekropRefusal;
                public sealed interface Failure extends KekropRefusal permits Missing, Gone {
                }
                """);
        sources.put(
                "com.example.Gone",
                """
                package com.example;
                public sealed interface Gone extends Failure permits Expired {
                }
                """);
        sources.put(
                "com.example.Missing",
                OutcomeFixtures.refusalRecord(
                        "Missing",
                        "Failure",
                        "@StatusCode(404) @ErrorCode(\"ITEM_MISSING\")",
                        "@NotNull String sku",
                        "\"No item \" + sku"));
        sources.put(
                "com.example.Expired",
                OutcomeFixtures.refusalRecord(
                        "Expired",
                        "Gone",
                        "@StatusCode(410) @ErrorCode(\"ITEM_EXPIRED\")",
                        "long since",
                        "\"Expired since \" + since"));
        String type = "Outcome<Item, Failure>";
        sources.put(
                "com.example.NestedController",
                controller(
                        "NestedController",
                        refusingRoute("missing", "/items/missing", type, "new Missing(\"C-3\")"),
                        refusingRoute("expired", "/items/expired", type, "new Expired(7L)")));
        Generated route =
                OutcomeFixtures.generate(dir, "NestedController", sources, HttpVerb.GET, "Get");

        Harness.CapturedResponse expired = route.call("GET", "/items/expired");
        Harness.CapturedResponse missing = route.call("GET", "/items/missing");

        assertThat(expired.status).isEqualTo(410);
        assertThat(DispatcherGeneratorTest.bodyOf(expired))
                .containsEntry("code", "ITEM_EXPIRED")
                .containsEntry("since", 7)
                .containsEntry("title", "Gone");
        assertThat(missing.status).isEqualTo(404);
        assertThat(DispatcherGeneratorTest.bodyOf(missing))
                .containsEntry("code", "ITEM_MISSING")
                .containsEntry("sku", "C-3");
    }

    // Pins WEB-HANDLER-OUTCOME-3, WEB-HANDLER-OUTCOME-4, WEB-HANDLER-OUTCOME-5,
    // WEB-HANDLER-DISPATCHER-6.
    @Test
    @DisplayName(
            "on a route with @Status(201) the success outcome answers 201 with the headers and the cookies of "
                    + "its response, and the refusal answers its own 409 with the problem content type and nothing else")
    void aRefusalNeverTakesTheStatusTheHeadersOrTheCookiesOfTheRoute(@TempDir Path dir)
            throws Exception {
        String routes =
                String.join(
                        "\n",
                        """
                            @Get("/items/created") @Status(201)
                            public static @NotNull Outcome<Item, Refusal> created() {
                                return Outcome.ok(Response.of(new Item("a")).header("X-Tag", "t")
                                        .cookie(ResponseCookie.builder("session", "abc").build()));
                            }
                        """,
                        """
                            @Get("/items/clash") @Status(201)
                            public static @NotNull Outcome<Item, Refusal> clash() {
                                return Outcome.refuse(new OutOfStock("A-1", 0));
                            }
                        """);
        Map<String, String> sources =
                plus(
                        twoConflictSources(),
                        "com.example.StatusController",
                        controller("StatusController", routes));
        Generated route =
                OutcomeFixtures.generate(dir, "StatusController", sources, HttpVerb.GET, "Get");

        Harness.CapturedResponse created = route.call("GET", "/items/created");
        Harness.CapturedResponse clash = route.call("GET", "/items/clash");

        assertThat(created.status).isEqualTo(201);
        assertThat(created.headers.get("X-Tag")).containsExactly("t");
        assertThat(created.cookies).hasSize(1);
        assertThat(bodyText(created)).isEqualTo("{\"name\":\"a\"}");
        assertThat(clash.status).isEqualTo(409);
        assertOnlyProblemContentType(clash);
    }

    // Pins WEB-HANDLER-OUTCOME-3, WEB-HANDLER-ROUTETABLE-18, WEB-HANDLER-DISPATCHER-15.
    @Test
    @DisplayName(
            "@ConditionalGet on an Outcome route is accepted: the not-modified success answers 304 with its "
                    + "ETag and no body, a normal success answers 200 and a refusal answers its own status")
    void aConditionalGetOutcomeRouteIsAcceptedAndAnswersAllThreeWays(@TempDir Path dir)
            throws Exception {
        String routes =
                String.join(
                        "\n",
                        """
                            @Get("/items/revalidated") @ConditionalGet
                            public static @NotNull Outcome<Item, Refusal> revalidated() {
                                return Outcome.ok(Response.<Item>notModified("\\"v1\\"").header("Cache-Control", "no-cache"));
                            }
                        """,
                        """
                            @Get("/items/changed") @ConditionalGet
                            public static @NotNull Outcome<Item, Refusal> changed() {
                                return Outcome.ok(Response.of(new Item("a")));
                            }
                        """,
                        """
                            @Get("/items/clash") @ConditionalGet
                            public static @NotNull Outcome<Item, Refusal> clash() {
                                return Outcome.refuse(new PriceChanged(1L));
                            }
                        """);
        Map<String, String> sources =
                plus(
                        twoConflictSources(),
                        "com.example.ConditionalOutcomeController",
                        controller("ConditionalOutcomeController", routes));
        Generated route =
                OutcomeFixtures.generate(
                        dir, "ConditionalOutcomeController", sources, HttpVerb.GET, "Get");

        Harness.CapturedResponse notModified = route.call("GET", "/items/revalidated");
        Harness.CapturedResponse changed = route.call("GET", "/items/changed");
        Harness.CapturedResponse clash = route.call("GET", "/items/clash");

        assertThat(notModified.status).isEqualTo(304);
        assertThat(notModified.headers.get("ETag")).containsExactly("\"v1\"");
        assertThat(notModified.headers.get("Cache-Control")).containsExactly("no-cache");
        assertThat(notModified.body).isEmpty();
        assertThat(changed.status).isEqualTo(200);
        assertThat(bodyText(changed)).isEqualTo("{\"name\":\"a\"}");
        assertThat(clash.status).isEqualTo(409);
        assertThat(DispatcherGeneratorTest.bodyOf(clash)).containsEntry("code", "PRICE_CHANGED");
    }

    // Pins WEB-HANDLER-FAILURECODES-11, WEB-HANDLER-OUTCOME-4.
    @Test
    @DisplayName(
            "the failure-code set of an Outcome route holds the status of each of its refusals, also one "
                    + "nothing else maps to, and a route returning a plain Response gains none")
    void theFailureCodeSetHoldsTheStatusOfEachRefusal(@TempDir Path dir) throws Exception {
        Map<String, String> sources = new LinkedHashMap<>(twoConflictSources());
        sources.put("com.example.Gone", refusalRecordOf410());
        sources.put(
                "com.example.TableController",
                controller(
                        "TableController",
                        refusingRoute(
                                "conflict",
                                "/items/conflict",
                                OUTCOME,
                                "new OutOfStock(\"A-1\", 0)"),
                        refusingRoute(
                                "gone", "/items/gone", "Outcome<Item, Gone>", "new Gone(\"G-1\")"),
                        """
                            @Get("/items/plain")
                            public static @NotNull Response<Item> plain() {
                                return Response.of(new Item("a"));
                            }
                        """));

        RouteTable table = OutcomeFixtures.routeTable(dir, sources);

        assertThat(entry(table, "/items/conflict").failureCodes()).contains(409, 500);
        assertThat(entry(table, "/items/gone").failureCodes()).contains(410, 500);
        assertThat(entry(table, "/items/plain").failureCodes()).doesNotContain(409, 410);
    }

    @NotNull
    private static String refusalRecordOf410() {
        return OutcomeFixtures.refusalRecord(
                "Gone",
                "org.kekrop.web.KekropRefusal",
                "@StatusCode(410) @ErrorCode(\"ITEM_GONE\")",
                "@NotNull String sku",
                "\"Gone \" + sku");
    }

    @NotNull
    private static RouteEntry entry(@NotNull RouteTable table, @NotNull String path) {
        return table.entries().stream()
                .filter(e -> e.path().equals(path))
                .findFirst()
                .orElseThrow(() -> new AssertionError("no route " + path));
    }

    @NotNull
    private static Set<String> classFilesIn(@NotNull Path dir) throws Exception {
        try (Stream<Path> files = Files.walk(dir)) {
            return files.filter(p -> p.toString().endsWith(".class"))
                    .map(p -> dir.relativize(p).toString())
                    .collect(Collectors.toSet());
        }
    }

    /** The bytes of every class written after {@code before} was taken, as ISO-8859-1 text to search for names. */
    @NotNull
    private static String textOfNewClasses(@NotNull Path dir, @NotNull Set<String> before)
            throws Exception {
        StringBuilder text = new StringBuilder();
        try (Stream<Path> files = Files.walk(dir)) {
            for (Path file : files.filter(p -> p.toString().endsWith(".class")).toList()) {
                if (!before.contains(dir.relativize(file).toString())) {
                    text.append(Files.readString(file, StandardCharsets.ISO_8859_1)).append('\n');
                }
            }
        }
        return text.toString();
    }
}
