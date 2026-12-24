package org.kekrop.web.handler.route;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.kekrop.web.handler.route.OutcomeFixtures.controller;
import static org.kekrop.web.handler.route.OutcomeFixtures.plus;
import static org.kekrop.web.handler.route.OutcomeFixtures.refusalRecord;
import static org.kekrop.web.handler.route.OutcomeFixtures.refusingRoute;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.web.handler.route.DispatcherGeneratorTest.Harness;
import org.kekrop.web.handler.route.OutcomeFixtures.Prepared;

/**
 * The build errors of a route returning {@code Outcome<T, R>} (Task #981): each fails the build before anything
 * is written, with a message that names the route (the controller and the method), the type at fault and the rule
 * that is broken; and the neighbouring shapes that are valid still generate.
 *
 * <p>Every case compiles real Java sources with {@code javac}, reads them back through the model and asks the
 * dispatcher generator, the one entry point of the build, to generate the controller.
 */
class OutcomeBuildRefusalTest {

    private static final String CONFLICT = "@StatusCode(409) @ErrorCode(\"OUT_OF_STOCK\")";

    /** A single {@code GET} refusal route {@code probe} of the controller, over {@code outcomeType}. */
    @NotNull
    private static Map<String, String> sourcesOf(
            @NotNull String name,
            @NotNull String outcomeType,
            @NotNull String expression,
            @NotNull Map<String, String> declarations) {
        Map<String, String> sources = new LinkedHashMap<>();
        sources.put("com.example.Item", OutcomeFixtures.ITEM_SOURCE);
        sources.putAll(declarations);
        sources.put(
                "com.example." + name,
                controller(name, refusingRoute("probe", "/items/probe", outcomeType, expression)));
        return sources;
    }

    /** One refusal record {@code Bad} that implements {@code KekropRefusal} directly. */
    @NotNull
    private static Map<String, String> badRecord(
            @NotNull String annotations, @NotNull String components) {
        Map<String, String> declarations = new LinkedHashMap<>();
        declarations.put(
                "com.example.Bad",
                refusalRecord("Bad", "KekropRefusal", annotations, components, "\"bad\""));
        return declarations;
    }

    /** Asserts that generating the controller fails with a message that contains every {@code mentioned} text. */
    private static void assertRefused(
            @NotNull Path dir,
            @NotNull String name,
            @NotNull Map<String, String> sources,
            @NotNull HttpVerb verb,
            @NotNull String... mentioned)
            throws Exception {
        Prepared prepared = OutcomeFixtures.prepare(dir, name, sources);

        var thrown = assertThatThrownBy(() -> prepared.generate(verb));

        thrown.hasMessageContaining("com.example." + name).hasMessageContaining("probe");
        for (String text : mentioned) {
            thrown.hasMessageContaining(text);
        }
    }

    private static void assertRefusedGet(
            @NotNull Path dir,
            @NotNull String name,
            @NotNull Map<String, String> sources,
            @NotNull String... mentioned)
            throws Exception {
        assertRefused(dir, name, sources, HttpVerb.GET, mentioned);
    }

    private static void addTheIdempotencyModule(@NotNull Harness h) throws Exception {
        h.addRealClassToUniverse(org.kekrop.web.idempotency.KekropIdempotencyStore.class);
        h.addRealClassToUniverse(org.kekrop.web.idempotency.KekropIdempotencyModule.class);
        h.addRealClassToUniverse(
                org.kekrop.web.idempotency.KekropIdempotencyInProgressException.class);
        h.addRealClassToUniverse(
                org.kekrop.web.idempotency.KekropIdempotencyKeyReusedException.class);
        h.addRealClassToUniverse(org.kekrop.web.idempotency.KekropIdempotencyCookieException.class);
        h.addRealClassToUniverse(org.kekrop.web.KekropUnauthorizedException.class);
    }

    // Pins WEB-HANDLER-OUTCOME-2, WEB-HANDLER-OUTCOME-12.
    @Test
    @DisplayName(
            "ERROR: an R that is an interface which is not sealed fails the build, naming the route and R")
    void anInterfaceThatIsNotSealedFailsTheBuild(@TempDir Path dir) throws Exception {
        Map<String, String> declarations = new LinkedHashMap<>();
        declarations.put(
                "com.example.Open",
                """
                package com.example;
                import org.kekrop.web.KekropRefusal;
                public interface Open extends KekropRefusal {
                }
                """);
        declarations.put(
                "com.example.Bad", refusalRecord("Bad", "Open", CONFLICT, "int n", "\"bad\""));
        Map<String, String> sources =
                sourcesOf("OpenController", "Outcome<Item, Open>", "new Bad(1)", declarations);

        assertRefusedGet(dir, "OpenController", sources, "Open");
    }

    // Pins WEB-HANDLER-OUTCOME-2, WEB-HANDLER-OUTCOME-12.
    @Test
    @DisplayName(
            "ERROR: an R that is a class implementing KekropRefusal, not a record, fails the build, naming the "
                    + "route and R")
    void aClassThatIsNotARecordFailsTheBuild(@TempDir Path dir) throws Exception {
        Map<String, String> declarations = new LinkedHashMap<>();
        declarations.put(
                "com.example.PlainRefusal",
                """
                package com.example;
                import org.jetbrains.annotations.NotNull;
                import org.kekrop.web.*;
                @StatusCode(409) @ErrorCode("PLAIN")
                public final class PlainRefusal implements KekropRefusal {
                    @Override
                    public @NotNull String detail() {
                        return "plain";
                    }
                }
                """);
        Map<String, String> sources =
                sourcesOf(
                        "ClassController",
                        "Outcome<Item, PlainRefusal>",
                        "new PlainRefusal()",
                        declarations);

        assertRefusedGet(dir, "ClassController", sources, "PlainRefusal");
    }

    // Pins WEB-HANDLER-OUTCOME-2, WEB-HANDLER-OUTCOME-12.
    @Test
    @DisplayName(
            "ERROR: a sealed R with a permitted subtype that is neither a record nor a sealed interface fails "
                    + "the build, naming the route and that subtype")
    void aPermittedClassFailsTheBuild(@TempDir Path dir) throws Exception {
        Map<String, String> declarations = new LinkedHashMap<>();
        declarations.put(
                "com.example.Mixed",
                """
                package com.example;
                import org.kekrop.web.KekropRefusal;
                public sealed interface Mixed extends KekropRefusal permits Fine, Clumsy {
                }
                """);
        declarations.put(
                "com.example.Fine", refusalRecord("Fine", "Mixed", CONFLICT, "int n", "\"fine\""));
        declarations.put(
                "com.example.Clumsy",
                """
                package com.example;
                import org.jetbrains.annotations.NotNull;
                public final class Clumsy implements Mixed {
                    @Override
                    public @NotNull String detail() {
                        return "clumsy";
                    }
                }
                """);
        Map<String, String> sources =
                sourcesOf("MixedController", "Outcome<Item, Mixed>", "new Fine(1)", declarations);

        assertRefusedGet(dir, "MixedController", sources, "Clumsy");
    }

    // Pins WEB-HANDLER-OUTCOME-6, WEB-HANDLER-OUTCOME-12.
    @Test
    @DisplayName(
            "ERROR: a refusal record without @StatusCode fails the build, naming the route, the record and "
                    + "@StatusCode")
    void aRefusalWithoutAStatusFailsTheBuild(@TempDir Path dir) throws Exception {
        Map<String, String> sources =
                sourcesOf(
                        "NoStatusController",
                        "Outcome<Item, Bad>",
                        "new Bad(1)",
                        badRecord("@ErrorCode(\"NO_STATUS\")", "int n"));

        assertRefusedGet(dir, "NoStatusController", sources, "Bad", "@StatusCode");
    }

    // Pins WEB-HANDLER-OUTCOME-6, WEB-HANDLER-OUTCOME-12.
    @Test
    @DisplayName(
            "ERROR: a refusal record with the status 500 fails the build, naming the route, the record, the "
                    + "status and the 400 to 499 range")
    void aRefusalWithAServerStatusFailsTheBuild(@TempDir Path dir) throws Exception {
        Map<String, String> sources =
                sourcesOf(
                        "ServerStatusController",
                        "Outcome<Item, Bad>",
                        "new Bad(1)",
                        badRecord("@StatusCode(500) @ErrorCode(\"SERVER_SIDE\")", "int n"));

        assertRefusedGet(dir, "ServerStatusController", sources, "Bad", "500", "400");
    }

    // Pins WEB-HANDLER-OUTCOME-6, WEB-HANDLER-OUTCOME-12.
    @Test
    @DisplayName(
            "ERROR: a refusal record with the status 200 fails the build, naming the route, the record and "
                    + "the status")
    void aRefusalWithASuccessStatusFailsTheBuild(@TempDir Path dir) throws Exception {
        Map<String, String> sources =
                sourcesOf(
                        "SuccessStatusController",
                        "Outcome<Item, Bad>",
                        "new Bad(1)",
                        badRecord("@StatusCode(200) @ErrorCode(\"FINE_REALLY\")", "int n"));

        assertRefusedGet(dir, "SuccessStatusController", sources, "Bad", "200");
    }

    // Pins WEB-HANDLER-OUTCOME-7, WEB-HANDLER-OUTCOME-12.
    @Test
    @DisplayName(
            "ERROR: a refusal record without an explicit @ErrorCode fails the build, naming the route, the "
                    + "record and @ErrorCode")
    void aRefusalWithoutACodeFailsTheBuild(@TempDir Path dir) throws Exception {
        Map<String, String> sources =
                sourcesOf(
                        "NoCodeController",
                        "Outcome<Item, Bad>",
                        "new Bad(1)",
                        badRecord("@StatusCode(409)", "int n"));

        assertRefusedGet(dir, "NoCodeController", sources, "Bad", "@ErrorCode");
    }

    // Pins WEB-HANDLER-OUTCOME-7, WEB-HANDLER-OUTCOME-12.
    @Test
    @DisplayName(
            "ERROR: a refusal record whose @ErrorCode is not UPPER_SNAKE fails the build, naming the route, "
                    + "the record and the code")
    void aRefusalWithAMalformedCodeFailsTheBuild(@TempDir Path dir) throws Exception {
        Map<String, String> sources =
                sourcesOf(
                        "MalformedCodeController",
                        "Outcome<Item, Bad>",
                        "new Bad(1)",
                        badRecord("@StatusCode(409) @ErrorCode(\"out-of-stock\")", "int n"));

        assertRefusedGet(dir, "MalformedCodeController", sources, "Bad", "out-of-stock");
    }

    // Pins WEB-HANDLER-OUTCOME-8, WEB-HANDLER-OUTCOME-12.
    @Test
    @DisplayName(
            "ERROR: a refusal record component named status fails the build, naming the route, the record "
                    + "and the component")
    void aComponentNamedStatusFailsTheBuild(@TempDir Path dir) throws Exception {
        assertReservedComponentRefused(dir, "StatusComponentController", "int status", "status");
    }

    // Pins WEB-HANDLER-OUTCOME-8, WEB-HANDLER-OUTCOME-12.
    @Test
    @DisplayName(
            "ERROR: a refusal record component named title fails the build, naming the route, the record "
                    + "and the component")
    void aComponentNamedTitleFailsTheBuild(@TempDir Path dir) throws Exception {
        assertReservedComponentRefused(
                dir, "TitleComponentController", "@NotNull String title", "title");
    }

    // Pins WEB-HANDLER-OUTCOME-8, WEB-HANDLER-OUTCOME-12.
    @Test
    @DisplayName(
            "ERROR: a refusal record component named detail fails the build, naming the route, the record "
                    + "and the component")
    void aComponentNamedDetailFailsTheBuild(@TempDir Path dir) throws Exception {
        assertReservedComponentRefused(
                dir, "DetailComponentController", "@NotNull String detail", "detail");
    }

    // Pins WEB-HANDLER-OUTCOME-8, WEB-HANDLER-OUTCOME-12.
    @Test
    @DisplayName(
            "ERROR: a refusal record component named code fails the build, naming the route, the record "
                    + "and the component")
    void aComponentNamedCodeFailsTheBuild(@TempDir Path dir) throws Exception {
        assertReservedComponentRefused(
                dir, "CodeComponentController", "@NotNull String code", "code");
    }

    // Pins WEB-HANDLER-OUTCOME-8, WEB-HANDLER-OUTCOME-12.
    @Test
    @DisplayName(
            "ERROR: a refusal record component named errors fails the build, naming the route, the record "
                    + "and the component")
    void aComponentNamedErrorsFailsTheBuild(@TempDir Path dir) throws Exception {
        assertReservedComponentRefused(
                dir,
                "ErrorsComponentController",
                "@NotNull java.util.List<String> errors",
                "errors");
    }

    private static void assertReservedComponentRefused(
            @NotNull Path dir,
            @NotNull String controller,
            @NotNull String component,
            @NotNull String name)
            throws Exception {
        Map<String, String> sources =
                sourcesOf(
                        controller,
                        "Outcome<Item, Bad>",
                        nullArgumentsOfBad(component),
                        badRecord(CONFLICT, component));

        assertRefusedGet(dir, controller, sources, "Bad", name);
    }

    /** {@code new Bad(<default of the one component>)}. */
    @NotNull
    private static String nullArgumentsOfBad(@NotNull String component) {
        if (component.startsWith("int ")) {
            return "new Bad(1)";
        }
        if (component.contains("List")) {
            return "new Bad(java.util.List.of())";
        }
        return "new Bad(\"x\")";
    }

    // Pins WEB-HANDLER-OUTCOME-9, WEB-HANDLER-OUTCOME-12.
    @Test
    @DisplayName(
            "ERROR: a refusal whose code is also the code of a type the route throws fails the build, naming "
                    + "the route, the record and the code")
    void aCodeBothReturnedAndThrownFailsTheBuild(@TempDir Path dir) throws Exception {
        Map<String, String> sources = new LinkedHashMap<>();
        sources.put("com.example.Item", OutcomeFixtures.ITEM_SOURCE);
        sources.put(
                "com.example.Bad",
                refusalRecord(
                        "Bad",
                        "KekropRefusal",
                        "@StatusCode(409) @ErrorCode(\"CONFLICT\")",
                        "int n",
                        "\"bad\""));
        sources.put(
                "com.example.ThrowingController",
                controller(
                        "ThrowingController",
                        """
                            @Get("/items/probe")
                            public static @NotNull Outcome<Item, Bad> probe() throws KekropConflictException {
                                return Outcome.refuse(new Bad(1));
                            }
                        """));
        Prepared prepared = OutcomeFixtures.prepare(dir, "ThrowingController", sources);

        assertThatThrownBy(() -> prepared.generate(HttpVerb.GET))
                .hasMessageContaining("com.example.ThrowingController")
                .hasMessageContaining("probe")
                .hasMessageContaining("Bad")
                .hasMessageContaining("CONFLICT");
    }

    // Pins WEB-HANDLER-OUTCOME-9, WEB-HANDLER-OUTCOME-12.
    @Test
    @DisplayName(
            "ERROR: the clash is checked whatever the status: a 410 refusal with the code of a thrown 409 "
                    + "type fails the build")
    void aCodeBothReturnedAndThrownFailsWhateverTheStatus(@TempDir Path dir) throws Exception {
        Map<String, String> sources = new LinkedHashMap<>();
        sources.put("com.example.Item", OutcomeFixtures.ITEM_SOURCE);
        sources.put(
                "com.example.Bad",
                refusalRecord(
                        "Bad",
                        "KekropRefusal",
                        "@StatusCode(410) @ErrorCode(\"CONFLICT\")",
                        "int n",
                        "\"bad\""));
        sources.put(
                "com.example.OtherStatusController",
                controller(
                        "OtherStatusController",
                        """
                            @Get("/items/probe")
                            public static @NotNull Outcome<Item, Bad> probe() throws KekropConflictException {
                                return Outcome.refuse(new Bad(1));
                            }
                        """));
        Prepared prepared = OutcomeFixtures.prepare(dir, "OtherStatusController", sources);

        assertThatThrownBy(() -> prepared.generate(HttpVerb.GET))
                .hasMessageContaining("com.example.OtherStatusController")
                .hasMessageContaining("Bad")
                .hasMessageContaining("CONFLICT");
    }

    // Pins WEB-HANDLER-OUTCOME-9, WEB-HANDLER-OUTCOME-12.
    @Test
    @DisplayName(
            "ERROR: a refusal with a code the framework emits itself for the route, MALFORMED_REQUEST of a "
                    + "route with a @Body, fails the build, naming the route, the record and the code")
    void aFrameworkCodeAsARefusalCodeFailsTheBuild(@TempDir Path dir) throws Exception {
        Map<String, String> sources = new LinkedHashMap<>();
        sources.put("com.example.Item", OutcomeFixtures.ITEM_SOURCE);
        sources.put(
                "com.example.Bad",
                refusalRecord(
                        "Bad",
                        "KekropRefusal",
                        "@StatusCode(409) @ErrorCode(\"MALFORMED_REQUEST\")",
                        "int n",
                        "\"bad\""));
        sources.put(
                "com.example.BodyController",
                controller(
                        "BodyController",
                        """
                            @Post("/items/probe")
                            public static @NotNull Outcome<Item, Bad> probe(@Body @NotNull Item body) {
                                return Outcome.refuse(new Bad(1));
                            }
                        """));
        Prepared prepared = OutcomeFixtures.prepare(dir, "BodyController", sources);

        assertThatThrownBy(() -> prepared.generate(HttpVerb.POST))
                .hasMessageContaining("com.example.BodyController")
                .hasMessageContaining("probe")
                .hasMessageContaining("Bad")
                .hasMessageContaining("MALFORMED_REQUEST");
    }

    // Pins WEB-HANDLER-OUTCOME-9, WEB-HANDLER-OUTCOME-12, WEB-HANDLER-FAILURECODES-10.
    @Test
    @DisplayName(
            "ERROR: a refusal with IDEMPOTENCY_KEY_IN_PROGRESS on an @Idempotent route fails the build, naming "
                    + "the route, the record and the code, so a refusal is never mistaken for the store's own answer")
    void anIdempotencyCodeAsARefusalCodeFailsTheBuild(@TempDir Path dir) throws Exception {
        Prepared prepared =
                OutcomeFixtures.prepare(
                        dir,
                        "ClashingIdempotentController",
                        idempotentSources(
                                "ClashingIdempotentController",
                                "@StatusCode(409) @ErrorCode(\"IDEMPOTENCY_KEY_IN_PROGRESS\")"));
        addTheIdempotencyModule(prepared.harness());

        assertThatThrownBy(() -> prepared.generate(HttpVerb.POST))
                .hasMessageContaining("com.example.ClashingIdempotentController")
                .hasMessageContaining("probe")
                .hasMessageContaining("Bad")
                .hasMessageContaining("IDEMPOTENCY_KEY_IN_PROGRESS");
    }

    // Pins WEB-HANDLER-OUTCOME-9, WEB-HANDLER-FAILURECODES-10.
    @Test
    @DisplayName(
            "an idempotency code is reserved only on an @Idempotent route: the same refusal on a route "
                    + "without @Idempotent generates and verifies")
    void anIdempotencyCodeIsFreeOnAPlainRoute(@TempDir Path dir) throws Exception {
        Map<String, String> sources =
                sourcesOf(
                        "PlainClashController",
                        "Outcome<Item, Bad>",
                        "new Bad(1)",
                        badRecord(
                                "@StatusCode(409) @ErrorCode(\"IDEMPOTENCY_KEY_IN_PROGRESS\")",
                                "int n"));
        Prepared prepared = OutcomeFixtures.prepare(dir, "PlainClashController", sources);

        prepared.generate(HttpVerb.GET);
        prepared.harness().buildWriteAndVerifyGenerated();

        assertThat(dir.resolve("com/example/PlainClashController$GetKekropRegistrar.class"))
                .exists();
    }

    // Pins WEB-HANDLER-OUTCOME-13, WEB-HANDLER-OUTCOME-9.
    @Test
    @DisplayName(
            "an @Idempotent route returning Outcome with a refusal of its own code generates and verifies")
    void anIdempotentOutcomeRouteGenerates(@TempDir Path dir) throws Exception {
        Prepared prepared =
                OutcomeFixtures.prepare(
                        dir,
                        "FineIdempotentController",
                        idempotentSources("FineIdempotentController", CONFLICT));
        addTheIdempotencyModule(prepared.harness());

        prepared.generate(HttpVerb.POST);
        prepared.harness().buildWriteAndVerifyGenerated();

        assertThat(dir.resolve("com/example/FineIdempotentController$PostKekropRegistrar.class"))
                .exists();
    }

    // Pins WEB-HANDLER-OUTCOME-20, WEB-HANDLER-OUTCOME-13.
    @Test
    @DisplayName("an @Idempotent route returning Outcome<Void, R> generates and verifies")
    void anIdempotentBodilessOutcomeRouteGenerates(@TempDir Path dir) throws Exception {
        Map<String, String> sources =
                plus(
                        OutcomeFixtures.twoConflictSources(),
                        "com.example.BodilessIdempotentController",
                        controller(
                                "BodilessIdempotentController",
                                """
                                    @Post("/orders") @Idempotent
                                    public static @NotNull Outcome<Void, Refusal> probe() {
                                        return Outcome.ok();
                                    }
                                """));
        Prepared prepared = OutcomeFixtures.prepare(dir, "BodilessIdempotentController", sources);
        addTheIdempotencyModule(prepared.harness());

        prepared.generate(HttpVerb.POST);
        prepared.harness().buildWriteAndVerifyGenerated();

        assertThat(
                        dir.resolve(
                                "com/example/BodilessIdempotentController$PostKekropRegistrar.class"))
                .exists();
    }

    @NotNull
    private static Map<String, String> idempotentSources(
            @NotNull String name, @NotNull String refusalAnnotations) {
        Map<String, String> sources = new LinkedHashMap<>();
        sources.put("com.example.Item", OutcomeFixtures.ITEM_SOURCE);
        sources.put(
                "com.example.Bad",
                refusalRecord("Bad", "KekropRefusal", refusalAnnotations, "int n", "\"bad\""));
        sources.put(
                "com.example." + name,
                controller(
                        name,
                        """
                            @Post("/orders") @Idempotent
                            public static @NotNull Outcome<Item, Bad> probe() {
                                return Outcome.refuse(new Bad(1));
                            }
                        """));
        return sources;
    }

    // Pins WEB-HANDLER-OUTCOME-10, WEB-HANDLER-OUTCOME-12.
    @Test
    @DisplayName(
            "ERROR: two refusal records of one route with the same code and the same status fail the build, "
                    + "naming the route, both records and the code")
    void twoRefusalsWithOneCodeFailTheBuild(@TempDir Path dir) throws Exception {
        Map<String, String> sources =
                twinSources(
                        "TwinController",
                        "@StatusCode(409) @ErrorCode(\"SAME_CODE\")",
                        "@StatusCode(409) @ErrorCode(\"SAME_CODE\")");

        assertRefusedGet(dir, "TwinController", sources, "Left", "Right", "SAME_CODE");
    }

    // Pins WEB-HANDLER-OUTCOME-10, WEB-HANDLER-OUTCOME-12.
    @Test
    @DisplayName(
            "ERROR: two refusal records with the same code fail the build also when their statuses differ")
    void twoRefusalsWithOneCodeFailTheBuildWhateverTheStatus(@TempDir Path dir) throws Exception {
        Map<String, String> sources =
                twinSources(
                        "TwinStatusController",
                        "@StatusCode(409) @ErrorCode(\"SAME_CODE\")",
                        "@StatusCode(410) @ErrorCode(\"SAME_CODE\")");

        assertRefusedGet(dir, "TwinStatusController", sources, "Left", "Right", "SAME_CODE");
    }

    @NotNull
    private static Map<String, String> twinSources(
            @NotNull String controller,
            @NotNull String leftAnnotations,
            @NotNull String rightAnnotations) {
        Map<String, String> declarations = new LinkedHashMap<>();
        declarations.put(
                "com.example.Twins",
                """
                package com.example;
                import org.kekrop.web.KekropRefusal;
                public sealed interface Twins extends KekropRefusal permits Left, Right {
                }
                """);
        declarations.put(
                "com.example.Left",
                refusalRecord("Left", "Twins", leftAnnotations, "int n", "\"left\""));
        declarations.put(
                "com.example.Right",
                refusalRecord("Right", "Twins", rightAnnotations, "int n", "\"right\""));
        return sourcesOf(controller, "Outcome<Item, Twins>", "new Left(1)", declarations);
    }

    // Pins WEB-HANDLER-OUTCOME-11, WEB-HANDLER-OUTCOME-12.
    @Test
    @DisplayName(
            "ERROR: an Outcome return marked @Nullable fails the build, naming the route and @Nullable")
    void aNullableOutcomeFailsTheBuild(@TempDir Path dir) throws Exception {
        Map<String, String> sources =
                plus(
                        OutcomeFixtures.twoConflictSources(),
                        "com.example.NullableController",
                        controller(
                                "NullableController",
                                """
                                    @Get("/items/probe") @Nullable
                                    public static Outcome<Item, Refusal> probe() {
                                        return Outcome.refuse(new OutOfStock("A-1", 0));
                                    }
                                """));

        assertRefusedGet(dir, "NullableController", sources, "@Nullable");
    }

    // Pins WEB-HANDLER-ROUTETABLE-18, WEB-HANDLER-OUTCOME-20.
    @Test
    @DisplayName(
            "ERROR: @ConditionalGet on an Outcome<Void, R> route fails the build, naming the route and that "
                    + "a success without a body cannot be compared")
    void aConditionalGetOnABodilessOutcomeFailsTheBuild(@TempDir Path dir) throws Exception {
        Map<String, String> sources =
                plus(
                        OutcomeFixtures.twoConflictSources(),
                        "com.example.ConditionalVoidController",
                        controller(
                                "ConditionalVoidController",
                                """
                                    @Get("/items/probe") @ConditionalGet
                                    public static @NotNull Outcome<Void, Refusal> probe() {
                                        return Outcome.refuse(new OutOfStock("A-1", 0));
                                    }
                                """));

        assertRefusedGet(
                dir, "ConditionalVoidController", sources, "@ConditionalGet", "Void", "body");
    }

    // Pins WEB-HANDLER-OUTCOME-11, WEB-HANDLER-OUTCOME-20.
    @Test
    @DisplayName(
            "ERROR: an Outcome<Void, R> return marked @Nullable fails the build, naming the route and "
                    + "@Nullable")
    void aNullableBodilessOutcomeFailsTheBuild(@TempDir Path dir) throws Exception {
        Map<String, String> sources =
                plus(
                        OutcomeFixtures.twoConflictSources(),
                        "com.example.NullableVoidController",
                        controller(
                                "NullableVoidController",
                                """
                                    @Get("/items/probe") @Nullable
                                    public static Outcome<Void, Refusal> probe() {
                                        return Outcome.refuse(new OutOfStock("A-1", 0));
                                    }
                                """));

        assertRefusedGet(dir, "NullableVoidController", sources, "@Nullable");
    }

    // Pins WEB-HANDLER-OUTCOME-1, WEB-HANDLER-OUTCOME-4.
    @Test
    @DisplayName(
            "a well-formed refusal set generates and verifies: the neighbouring valid shape of every error case")
    void aWellFormedRefusalSetGenerates(@TempDir Path dir) throws Exception {
        Map<String, String> sources =
                plus(
                        OutcomeFixtures.twoConflictSources(),
                        "com.example.FineController",
                        controller(
                                "FineController",
                                refusingRoute(
                                        "probe",
                                        "/items/probe",
                                        "Outcome<Item, Refusal>",
                                        "new OutOfStock(\"A-1\", 0)")));
        Prepared prepared = OutcomeFixtures.prepare(dir, "FineController", sources);

        prepared.generate(HttpVerb.GET);
        prepared.harness().buildWriteAndVerifyGenerated();

        assertThat(dir.resolve("com/example/FineController$GetKekropRegistrar.class")).exists();
    }
}
