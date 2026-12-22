package org.kekrop.web.handler.route;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.bytecode.BytecodeMapper;
import org.kekrop.engine.EngineLog;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.web.handler.route.DispatcherGeneratorTest.Harness;
import org.kekrop.web.handler.route.VariantsFixtures.FragmentContext;

/**
 * Shared fixtures of the body type tests (Task #1070). The real engine resolves a JDK class from the compile
 * classpath; a fixture universe that lacks it makes the body check skip the type, which would let a test pass
 * without any fix. Every build here therefore hands the generators the models of the JDK types in {@link #JDK}.
 */
final class BodyTypeFixtures {

    /** The closed list of WEB-HANDLER-BODYTYPES-1 and -6. */
    static final List<Class<?>> REFUSED =
            List.of(
                    java.time.LocalDateTime.class,
                    java.time.LocalTime.class,
                    java.time.OffsetDateTime.class,
                    java.time.OffsetTime.class,
                    java.time.ZonedDateTime.class,
                    java.time.Year.class,
                    java.time.YearMonth.class,
                    java.time.MonthDay.class,
                    java.time.Duration.class,
                    java.time.Period.class,
                    java.time.ZoneId.class,
                    java.time.ZoneOffset.class);

    private static final List<Class<?>> JDK = jdkTypes();

    private BodyTypeFixtures() {}

    @NotNull
    private static List<Class<?>> jdkTypes() {
        List<Class<?>> types = new ArrayList<>(REFUSED);
        types.addAll(
                List.of(
                        java.time.LocalDate.class,
                        java.time.Instant.class,
                        java.time.DayOfWeek.class,
                        java.time.Month.class,
                        java.util.UUID.class,
                        java.net.URI.class,
                        java.util.Locale.class,
                        java.util.Currency.class,
                        java.util.Date.class,
                        java.util.regex.Pattern.class,
                        java.nio.charset.Charset.class,
                        java.util.TimeZone.class,
                        java.util.List.class,
                        java.util.Set.class,
                        java.util.Map.class));
        return List.copyOf(types);
    }

    /** The models of the JDK types, read from the running JDK. */
    @NotNull
    static List<KekropClass<?>> jdkModels() throws Exception {
        List<KekropClass<?>> models = new ArrayList<>();
        for (Class<?> type : JDK) {
            String resource = type.getName().replace('.', '/') + ".class";
            try (var in = ClassLoader.getSystemResourceAsStream(resource)) {
                models.add(new BytecodeMapper().read(Objects.requireNonNull(in).readAllBytes()));
            }
        }
        return models;
    }

    /** A fragment context for {@code qName} over the compiled sources and the JDK models. */
    @NotNull
    static FragmentContext context(
            @NotNull Map<String, KekropClass<?>> compiled, @NotNull String qName) throws Exception {
        List<KekropClass<?>> neighbors =
                new ArrayList<>(List.of(VariantsFixtures.neighborsOf(compiled, qName)));
        neighbors.addAll(jdkModels());
        return new FragmentContext(
                VariantsFixtures.plainClassOf(compiled, qName),
                neighbors.toArray(new KekropClass<?>[0]));
    }

    /** A harness whose universe holds the JDK types and the runtime types the generators name. */
    @NotNull
    static Harness harness(@NotNull Path dir) throws Exception {
        Harness harness = new Harness(dir);
        for (Class<?> type : JDK) {
            harness.addRealClassToUniverse(type);
        }
        harness.addRealClassToUniverse(org.kekrop.web.core.json.KekropJsonParseException.class);
        harness.addRealClassToUniverse(org.kekrop.web.PatchField.class);
        harness.addRealClassToUniverse(org.kekrop.web.KekropRefusal.class);
        harness.addRealClassToUniverse(org.kekrop.web.Outcome.class);
        harness.addRealClassToUniverse(org.kekrop.web.Response.class);
        harness.addRealClassToUniverse(org.kekrop.web.KekropWebException.class);
        harness.addRealClassToUniverse(org.kekrop.web.KekropConflictException.class);
        return harness;
    }

    /** The route build stages over the controller {@code qName}: table, OpenAPI fragment, dispatcher. */
    static void buildRoutes(
            @NotNull Path dir,
            @NotNull Map<String, String> sources,
            @NotNull String qName,
            @NotNull HttpVerb verb)
            throws Exception {
        Map<String, KekropClass<?>> compiled = VariantsFixtures.compile(dir, sources);
        RouteTableBuilder.build(new ArrayList<>(compiled.values()), EngineLog.console());
        OpenApiFragmentGenerator.generate(context(compiled, qName), verb);
        harness(dir)
                .generate(
                        VariantsFixtures.plainClassOf(compiled, qName),
                        verb,
                        VariantsFixtures.neighborsOf(compiled, qName));
    }

    /** The socket build stages over the socket {@code qName}: table, AsyncAPI fragment. */
    static void buildSocket(
            @NotNull Path dir, @NotNull Map<String, String> sources, @NotNull String qName)
            throws Exception {
        Map<String, KekropClass<?>> compiled = VariantsFixtures.compile(dir, sources);
        RouteTableBuilder.build(new ArrayList<>(compiled.values()), EngineLog.console());
        SocketAsyncApiGenerator.generate(context(compiled, qName));
    }

    /** A record {@code com.example.<name>} with the component list {@code components}. */
    @NotNull
    static String record(@NotNull String name, @NotNull String components) {
        return """
        package com.example;
        import com.fasterxml.jackson.annotation.*;
        import com.fasterxml.jackson.databind.annotation.*;
        import java.net.URI;
        import java.time.*;
        import java.util.*;
        import org.jetbrains.annotations.NotNull;
        import org.jetbrains.annotations.Nullable;
        import org.kekrop.web.*;
        public record %s(%s) {
        }
        """
                .formatted(name, components);
    }

    /** Pairs of qualified name and source. */
    @NotNull
    static Map<String, String> sources(@NotNull String... qNamesAndSources) {
        Map<String, String> sources = new LinkedHashMap<>();
        for (int i = 0; i < qNamesAndSources.length; i += 2) {
            sources.put(qNamesAndSources[i], qNamesAndSources[i + 1]);
        }
        return sources;
    }

    /** A {@code POST} route {@code probe} over the JSON body {@code bodyType}. */
    @NotNull
    static String bodyRoute(@NotNull String bodyType) {
        return "    @Post(\"/probe\")\n"
                + "    public static @NotNull String probe(@Body @NotNull "
                + bodyType
                + " body) {\n"
                + "        return \"ok\";\n    }\n";
    }

    /** A {@code GET} route {@code probe} that returns {@code returnType} and is never run. */
    @NotNull
    static String returningRoute(@NotNull String returnType) {
        return "    @Get(\"/probe\")\n"
                + "    public static @NotNull "
                + returnType
                + " probe() {\n"
                + "        throw new IllegalStateException();\n    }\n";
    }
}
