package org.kekrop.web.handler.route;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.InputStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.kekrop.bytecode.BytecodeMapper;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.web.handler.route.VariantsFixtures.FragmentContext;

/**
 * Shared fixtures of the {@code DownloadFile} OpenAPI tests (Task #1062): real Java sources compiled by the real
 * {@code javac} and read back through the model, one controller per scenario, and the step that runs the
 * fragment generator over it. Package-private; used by {@code DownloadOpenApiTest},
 * {@code DownloadTypeBuildRefusalTest} and {@code DownloadOtherRoutesUnchangedTest}.
 *
 * <p>The annotation {@code org.kekrop.web.DownloadType} is compiled from its own source here
 * ({@link #DOWNLOAD_TYPE_SOURCE}), in the shape of its contract, so that these tests do not depend on the
 * production annotation to compile: the generator reads an annotation by its name from the model, and the
 * source of the fixture wins over a class of the same name on the class path.
 */
final class DownloadFixtures {

    static final String PACKAGE_PREFIX = "com.example.";

    /** The annotation as its contract describes it: METHOD only, CLASS retention, {@code String[] value()}. */
    static final String DOWNLOAD_TYPE_SOURCE =
            """
            package org.kekrop.web;
            import java.lang.annotation.ElementType;
            import java.lang.annotation.Retention;
            import java.lang.annotation.RetentionPolicy;
            import java.lang.annotation.Target;
            @Target(ElementType.METHOD)
            @Retention(RetentionPolicy.CLASS)
            public @interface DownloadType {
                String[] value();
            }
            """;

    private DownloadFixtures() {}

    /** The sources every scenario has: the annotation, the success body {@code Item} and the refusals. */
    @NotNull
    static Map<String, String> baseSources() {
        Map<String, String> sources = new LinkedHashMap<>(OutcomeFixtures.twoConflictSources());
        sources.put("org.kekrop.web.DownloadType", DOWNLOAD_TYPE_SOURCE);
        return sources;
    }

    /**
     * One {@code GET} route: the verb annotation for {@code path}, then {@code modifiers} (any further annotation,
     * such as {@code @DownloadType} or {@code @Nullable}, or nothing), then a static method returning
     * {@code returnType} that never completes normally, since only the declaration is read.
     */
    @NotNull
    static String route(
            @NotNull String method,
            @NotNull String path,
            @NotNull String modifiers,
            @NotNull String returnType) {
        return """
            @Get("%s") %s
            public static %s %s() {
                throw new UnsupportedOperationException("fixture");
            }
        """
                .formatted(path, modifiers, returnType, method);
    }

    /** A route with no further annotation. */
    @NotNull
    static String route(@NotNull String method, @NotNull String path, @NotNull String returnType) {
        return route(method, path, "", returnType);
    }

    /** A method of the controller that is no route: no verb annotation. */
    @NotNull
    static String helper(
            @NotNull String method, @NotNull String modifiers, @NotNull String returnType) {
        return """
            %s
            public static %s %s() {
                throw new UnsupportedOperationException("fixture");
            }
        """
                .formatted(modifiers, returnType, method);
    }

    /** The compiled sources, ready for the fragment generator. */
    record Prepared(@NotNull FragmentContext context, @NotNull String controllerQName) {

        void generate(@NotNull HttpVerb verb) {
            OpenApiFragmentGenerator.generate(context, verb);
        }

        /** The one {@code GET} fragment that was registered. */
        @NotNull
        Map<String, Object> getFragment() throws Exception {
            generate(HttpVerb.GET);
            return context.fragment();
        }

        /** The text of the one {@code GET} fragment that was registered, exactly as written. */
        @NotNull
        String getFragmentText() {
            generate(HttpVerb.GET);
            return context.rawFragment();
        }
    }

    /**
     * Compiles the base sources and the controller {@code name} (declaring {@code routes}) plus
     * {@code extraSources}, and puts the real framework classes the engine would also see in the class universe.
     */
    @NotNull
    static Prepared prepare(
            @NotNull Path dir,
            @NotNull String name,
            @NotNull Map<String, String> extraSources,
            @NotNull String... routes)
            throws Exception {
        Map<String, String> sources = baseSources();
        sources.putAll(extraSources);
        sources.put(PACKAGE_PREFIX + name, OutcomeFixtures.controller(name, routes));
        Map<String, KekropClass<?>> compiled = VariantsFixtures.compile(dir, sources);
        List<KekropClass<?>> neighbors =
                new ArrayList<>(
                        List.of(VariantsFixtures.neighborsOf(compiled, PACKAGE_PREFIX + name)));
        neighbors.add(realClass(org.kekrop.web.KekropRefusal.class));
        neighbors.add(realClass(org.kekrop.web.Outcome.class));
        neighbors.add(realClass(org.kekrop.web.DownloadFile.class));
        FragmentContext context =
                new FragmentContext(
                        VariantsFixtures.plainClassOf(compiled, PACKAGE_PREFIX + name),
                        neighbors.toArray(new KekropClass<?>[0]));
        return new Prepared(context, PACKAGE_PREFIX + name);
    }

    /** {@link #prepare(Path, String, Map, String...)} with no extra sources. */
    @NotNull
    static Prepared prepare(@NotNull Path dir, @NotNull String name, @NotNull String... routes)
            throws Exception {
        return prepare(dir, name, Map.of(), routes);
    }

    @NotNull
    private static KekropClass<?> realClass(@NotNull Class<?> type) throws Exception {
        try (InputStream in =
                type.getClassLoader()
                        .getResourceAsStream(type.getName().replace('.', '/') + ".class")) {
            assertThat(in).as("compiled .class of %s", type.getName()).isNotNull();
            return new BytecodeMapper().read(in.readAllBytes());
        }
    }
}
