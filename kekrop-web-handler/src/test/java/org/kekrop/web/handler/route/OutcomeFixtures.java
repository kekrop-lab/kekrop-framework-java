package org.kekrop.web.handler.route;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.kekrop.engine.EngineLog;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.web.handler.route.DispatcherGeneratorTest.Harness;

/**
 * Shared fixtures of the {@code Outcome} tests (Task #981): real Java sources for a sealed refusal interface of
 * two {@code 409} records, helpers to build a controller around route declarations, and the compile, generate,
 * verify and load steps, all through the real {@code javac}, the real model and the shared
 * {@code ClassFile.verify} helper. Package-private; used by {@code OutcomeDispatcherGeneratorTest},
 * {@code OutcomeBuildRefusalTest} and {@code OutcomeOpenApiTest}.
 */
final class OutcomeFixtures {

    static final String PACKAGE_PREFIX = "com.example.";

    /** The success body of every route. */
    static final String ITEM_SOURCE =
            """
            package com.example;
            import org.jetbrains.annotations.NotNull;
            public record Item(@NotNull String name) {
            }
            """;

    private OutcomeFixtures() {}

    /** One refusal record: its annotations, components and implemented type as given, and a fixed detail. */
    @NotNull
    static String refusalRecord(
            @NotNull String name,
            @NotNull String implementsType,
            @NotNull String annotations,
            @NotNull String components,
            @NotNull String detail) {
        return """
        package com.example;
        import org.jetbrains.annotations.NotNull;
        import org.kekrop.web.*;
        %s
        public record %s(%s) implements %s {
            @Override
            public @NotNull String detail() {
                return %s;
            }
        }
        """
                .formatted(annotations, name, components, implementsType, detail);
    }

    /**
     * The sealed interface {@code Refusal} of two {@code 409} records with different codes:
     * {@code OutOfStock(sku, left)} with {@code OUT_OF_STOCK} and {@code PriceChanged(current)} with
     * {@code PRICE_CHANGED}, and the success body {@code Item}.
     */
    @NotNull
    static Map<String, String> twoConflictSources() {
        Map<String, String> sources = new LinkedHashMap<>();
        sources.put("com.example.Item", ITEM_SOURCE);
        sources.put(
                "com.example.Refusal",
                """
                package com.example;
                import org.kekrop.web.KekropRefusal;
                public sealed interface Refusal extends KekropRefusal permits OutOfStock, PriceChanged {
                }
                """);
        sources.put(
                "com.example.OutOfStock",
                refusalRecord(
                        "OutOfStock",
                        "Refusal",
                        "@StatusCode(409) @ErrorCode(\"OUT_OF_STOCK\")",
                        "@NotNull String sku, int left",
                        "\"No stock left for \" + sku"));
        sources.put(
                "com.example.PriceChanged",
                refusalRecord(
                        "PriceChanged",
                        "Refusal",
                        "@StatusCode(409) @ErrorCode(\"PRICE_CHANGED\")",
                        "long current",
                        "\"The price is now \" + current"));
        return sources;
    }

    /** A copy of {@code base} with one more source. */
    @NotNull
    static Map<String, String> plus(
            @NotNull Map<String, String> base, @NotNull String qName, @NotNull String source) {
        Map<String, String> sources = new LinkedHashMap<>(base);
        sources.put(qName, source);
        return sources;
    }

    /** The source of a public controller class declaring the given route methods verbatim. */
    @NotNull
    static String controller(@NotNull String name, @NotNull String... routes) {
        return "package com.example;\n"
                + "import org.jetbrains.annotations.NotNull;\n"
                + "import org.jetbrains.annotations.Nullable;\n"
                + "import org.kekrop.web.*;\n"
                + "public class "
                + name
                + " {\n"
                + String.join("\n", routes)
                + "\n}\n";
    }

    /** A {@code GET} route {@code path} returning the refusal {@code expression} as the declared outcome type. */
    @NotNull
    static String refusingRoute(
            @NotNull String method,
            @NotNull String path,
            @NotNull String outcomeType,
            @NotNull String expression) {
        return "    @Get(\""
                + path
                + "\")\n"
                + "    public static @NotNull "
                + outcomeType
                + " "
                + method
                + "() {\n"
                + "        return Outcome.refuse("
                + expression
                + ");\n    }\n";
    }

    /** A {@code GET} route {@code path} returning a success of the declared outcome type. */
    @NotNull
    static String succeedingRoute(
            @NotNull String method, @NotNull String path, @NotNull String outcomeType) {
        return "    @Get(\""
                + path
                + "\")\n"
                + "    public static @NotNull "
                + outcomeType
                + " "
                + method
                + "() {\n"
                + "        return Outcome.ok(Response.of(new Item(\"a\")));\n    }\n";
    }

    /** A controller compiled into the directory with its neighbors, ready to be generated. */
    record Prepared(
            @NotNull Harness harness,
            @NotNull KekropPlainClass controller,
            @NotNull KekropClass<?>[] neighbors) {

        /** Generates the dispatcher of one verb; nothing is written yet. */
        void generate(@NotNull HttpVerb verb) {
            harness.generate(controller, verb, neighbors);
        }
    }

    /** A generated, verified and loaded controller of one verb. */
    record Generated(@NotNull Harness harness, @NotNull String registrar) {

        @NotNull
        Harness.CapturedResponse call(@NotNull String verb, @NotNull String path) throws Exception {
            return harness.invokeRegistrar(
                    registrar,
                    harness.newRequest(verb, path, Map.of(), Map.of(), Map.of(), Map.of()));
        }

        /** As above, into {@code captured}, which stays readable when the handler throws. */
        void call(
                @NotNull String verb,
                @NotNull String path,
                @NotNull Harness.CapturedResponse captured)
                throws Exception {
            harness.invokeRegistrar(
                    registrar,
                    harness.newRequest(verb, path, Map.of(), Map.of(), Map.of(), Map.of()),
                    captured);
        }
    }

    /** Compiles {@code sources} (the controller {@code name} is one of them) and reads them back. */
    @NotNull
    static Prepared prepare(
            @NotNull Path dir, @NotNull String name, @NotNull Map<String, String> sources)
            throws Exception {
        Map<String, KekropClass<?>> compiled =
                DispatcherGeneratorTest.compileRecordsIntoDir(dir, sources);
        List<KekropClass<?>> neighbors = new ArrayList<>();
        compiled.forEach((qName, model) -> {
            if (!qName.equals(PACKAGE_PREFIX + name)) {
                neighbors.add(model);
            }
        });
        Harness harness = new Harness(dir);
        harness.addRealClassToUniverse(org.kekrop.web.KekropRefusal.class);
        harness.addRealClassToUniverse(org.kekrop.web.Outcome.class);
        harness.addRealClassToUniverse(org.kekrop.web.KekropWebException.class);
        harness.addRealClassToUniverse(org.kekrop.web.KekropConflictException.class);
        return new Prepared(
                harness,
                (KekropPlainClass) compiled.get(PACKAGE_PREFIX + name),
                neighbors.toArray(new KekropClass<?>[0]));
    }

    /** Generates, verifies through {@code ClassFile.verify} and loads the controller for one verb. */
    @NotNull
    static Generated generate(
            @NotNull Path dir,
            @NotNull String name,
            @NotNull Map<String, String> sources,
            @NotNull HttpVerb verb,
            @NotNull String registrarVerb)
            throws Exception {
        Prepared prepared = prepare(dir, name, sources);
        prepared.generate(verb);
        prepared.harness().buildWriteAndVerifyGenerated();
        prepared.harness().loadAll();
        return new Generated(
                prepared.harness(),
                PACKAGE_PREFIX + name + "$" + registrarVerb + "KekropRegistrar");
    }

    /** The route table of every compiled class: the build-time view of the routes. */
    @NotNull
    static RouteTable routeTable(@NotNull Path dir, @NotNull Map<String, String> sources)
            throws Exception {
        Map<String, KekropClass<?>> compiled =
                DispatcherGeneratorTest.compileRecordsIntoDir(dir, sources);
        return RouteTableBuilder.build(new ArrayList<>(compiled.values()), EngineLog.console());
    }

    @NotNull
    static String bodyText(@NotNull Harness.CapturedResponse response) {
        return new String(response.body, StandardCharsets.UTF_8);
    }

    /** A refusal answer has the problem content type as its only header and no cookie. */
    static void assertOnlyProblemContentType(@NotNull Harness.CapturedResponse response) {
        assertThat(response.headers).containsOnlyKeys("Content-Type");
        assertThat(response.headers.get("Content-Type"))
                .singleElement()
                .asString()
                .contains("application/problem+json");
        assertThat(response.cookies).isEmpty();
    }
}
