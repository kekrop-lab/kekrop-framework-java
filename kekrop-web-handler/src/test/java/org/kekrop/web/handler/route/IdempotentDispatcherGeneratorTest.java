package org.kekrop.web.handler.route;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.interface_.KekropInterface;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.web.handler.route.DispatcherGeneratorTest.Harness;

/**
 * The generated dispatcher of an {@code @Idempotent} route, proven on real bytecode: the build refuses a
 * route when {@code kekrop-web-idempotency} is not on the classpath, the dispatcher refuses a bad or missing
 * {@code Idempotency-Key} before the route (and the store) is reached, the interceptors answer before the
 * key is read, and a route without {@code @Idempotent} carries no idempotency handling at all.
 *
 * <p>The fixtures are real Java sources compiled by {@code javac} and read back through the model, so the
 * annotations are the real ones. Everything that needs the store's database (replay, scope, fingerprint,
 * the store's refusals) is the end-to-end suite of {@code kekrop-web-e2e}; here the module is never
 * initialised, so a dispatcher that reached the store would fail with 500 and the assertions would show it.
 */
class IdempotentDispatcherGeneratorTest {

    private static final String ORDER_PATH = "/orders/7";
    private static final String KEY_HEADER = "idempotency-key";
    private static final String V4_KEY = "9b2c6f1e-4d3a-4f6b-8a1c-0e5d7b3a9c21";
    private static final String V1_KEY = "c232ab00-9414-11ec-b3c8-9e6bdeced846";

    /**
     * The route of a controller: counts its runs in {@code Calls.count} (a controller may hold no mutable
     * static field) and answers the JSON string {@code "ok"}. The route binds the {@code IdPath} group, as a
     * path template {@code /orders/{id}} requires.
     */
    @NotNull
    private static String controllerSource(
            @NotNull String name,
            @NotNull String routeAnnotations,
            @NotNull String classAnnotations) {
        return """
        package com.example;
        import org.kekrop.web.*;
        %s
        public class %s {
            %s
            public static String create(IdPath path) {
                Calls.count++;
                return "ok";
            }
        }
        """
                .formatted(classAnnotations, name, routeAnnotations);
    }

    /** The path group and the run counter every controller of this suite uses. */
    @NotNull
    private static Map<String, String> commonSources() {
        Map<String, String> sources = new LinkedHashMap<>();
        sources.put(
                "com.example.IdPath",
                """
                package com.example;
                import org.kekrop.web.PathGroup;
                @PathGroup
                public interface IdPath {
                    long id();
                }
                """);
        sources.put(
                "com.example.Calls",
                """
                package com.example;
                public final class Calls {
                    public static int count;
                    private Calls() {
                    }
                }
                """);
        return sources;
    }

    /** A marker on the controller whose interceptor refuses every request with 401. */
    @NotNull
    private static Map<String, String> gateSources() {
        Map<String, String> sources = new LinkedHashMap<>();
        sources.put(
                "com.example.Gated",
                """
                package com.example;
                import java.lang.annotation.*;
                import org.kekrop.web.Intercepts;
                @Retention(RetentionPolicy.CLASS)
                @Target({ElementType.TYPE})
                @Intercepts(GateInterceptor.class)
                public @interface Gated {
                }
                """);
        sources.put(
                "com.example.GateInterceptor",
                """
                package com.example;
                import org.jetbrains.annotations.NotNull;
                import org.kekrop.web.Interceptor;
                import org.kekrop.web.KekropUnauthorizedException;
                public final class GateInterceptor implements Interceptor<String> {
                    public @NotNull String before() throws KekropUnauthorizedException {
                        throw new KekropUnauthorizedException("refused");
                    }
                }
                """);
        return sources;
    }

    /** The store's execute form with the request target and body, as the generated call names it. */
    private static final String EXECUTE_WITH_FINGERPRINT =
            "(Ljava/lang/String;Ljava/lang/String;Ljava/util/UUID;"
                    + "Ljava/time/Duration;Ljava/lang/String;[BLjava/util/function/Supplier;)"
                    + "Lorg/kekrop/web/idempotency/IdempotentResponse;";

    /** The store's execute form without target and body, as the generated call names it. */
    private static final String EXECUTE_WITHOUT_FINGERPRINT =
            "(Ljava/lang/String;Ljava/lang/String;Ljava/util/UUID;"
                    + "Ljava/time/Duration;Ljava/util/function/Supplier;)Lorg/kekrop/web/idempotency/IdempotentResponse;";

    /** A multipart body type: one {@code UploadedFile} field, the shape of WEB-HANDLER-MAXBODYSIZE-3. */
    @NotNull
    private static Map<String, String> multipartSources(
            @NotNull String controllerName,
            @NotNull String routeAnnotations,
            @NotNull String classAnnotations,
            @NotNull String ownBodyParameter) {
        Map<String, String> sources = new LinkedHashMap<>();
        sources.put(
                "com.example.Upload",
                """
                package com.example;
                import org.kekrop.web.UploadedFile;
                public class Upload {
                    public UploadedFile file;
                }
                """);
        sources.put(
                "com.example." + controllerName,
                """
                package com.example;
                import org.kekrop.web.*;
                %s
                public class %s {
                    %s
                    public static String create(IdPath path%s) {
                        Calls.count++;
                        return "ok";
                    }
                }
                """
                        .formatted(
                                classAnnotations,
                                controllerName,
                                routeAnnotations,
                                ownBodyParameter));
        return sources;
    }

    /** A marker on the controller whose interceptor binds a multipart {@code @Body}. */
    @NotNull
    private static Map<String, String> multipartInterceptorSources() {
        Map<String, String> sources = new LinkedHashMap<>();
        sources.put(
                "com.example.Uploading",
                """
                package com.example;
                import java.lang.annotation.*;
                import org.kekrop.web.Intercepts;
                @Retention(RetentionPolicy.CLASS)
                @Target({ElementType.TYPE})
                @Intercepts(UploadInterceptor.class)
                public @interface Uploading {
                }
                """);
        sources.put(
                "com.example.UploadInterceptor",
                """
                package com.example;
                import org.jetbrains.annotations.NotNull;
                import org.kekrop.web.Body;
                import org.kekrop.web.Interceptor;
                public final class UploadInterceptor implements Interceptor<String> {
                    public @NotNull String before(@Body Upload upload) {
                        return "seen";
                    }
                }
                """);
        return sources;
    }

    /** What a generated route holds: its harness, its registrar name and the generated class bytes as text. */
    private record Generated(
            @NotNull Harness harness,
            @NotNull String registrar,
            @NotNull String controller,
            @NotNull String generatedText) {

        @NotNull
        Harness.CapturedResponse post(@NotNull Map<String, List<String>> headers) throws Exception {
            return harness.invokeRegistrar(
                    registrar,
                    harness.newRequest(
                            "POST",
                            ORDER_PATH,
                            Map.of("id", "7"),
                            Map.of(),
                            headers,
                            Map.of(),
                            "{}".getBytes(StandardCharsets.UTF_8)));
        }

        int calls() throws Exception {
            return harness.readStaticIntField("com.example.Calls", "count");
        }
    }

    /** A controller compiled into {@code dir}, with its neighbors, ready to be generated. */
    private record Prepared(
            @NotNull Harness harness,
            @NotNull KekropPlainClass controller,
            @NotNull List<KekropClass<?>> neighbors) {}

    /**
     * Compiles the controller {@code name} (route and class annotations as given) with the common sources and
     * any {@code extraSources}, and writes the implementation of its path group. Nothing is generated yet.
     */
    @NotNull
    private static Prepared prepare(
            @NotNull Path dir,
            @NotNull String name,
            @NotNull String routeAnnotations,
            @NotNull String classAnnotations,
            @NotNull Map<String, String> extraSources)
            throws Exception {
        Map<String, String> sources = new LinkedHashMap<>(commonSources());
        sources.putAll(extraSources);
        sources.putIfAbsent(
                "com.example." + name, controllerSource(name, routeAnnotations, classAnnotations));
        Map<String, KekropClass<?>> compiled =
                DispatcherGeneratorTest.compileRecordsIntoDir(dir, sources);
        List<KekropClass<?>> neighbors = new ArrayList<>();
        for (Map.Entry<String, KekropClass<?>> entry : compiled.entrySet()) {
            if (!entry.getKey().equals("com.example." + name)) {
                neighbors.add(entry.getValue());
            }
        }
        Harness h = new Harness(dir);
        h.generateGroupImplViaHandler((KekropInterface) compiled.get("com.example.IdPath"));
        return new Prepared(h, (KekropPlainClass) compiled.get("com.example." + name), neighbors);
    }

    private static void addClasspathOfTheIdempotencyModule(@NotNull Harness h) throws Exception {
        h.addRealClassToUniverse(org.kekrop.web.idempotency.KekropIdempotencyStore.class);
        h.addRealClassToUniverse(org.kekrop.web.idempotency.KekropIdempotencyModule.class);
        h.addRealClassToUniverse(
                org.kekrop.web.idempotency.KekropIdempotencyInProgressException.class);
        h.addRealClassToUniverse(
                org.kekrop.web.idempotency.KekropIdempotencyKeyReusedException.class);
        h.addRealClassToUniverse(org.kekrop.web.idempotency.KekropIdempotencyCookieException.class);
        h.addRealClassToUniverse(org.kekrop.web.KekropUnauthorizedException.class);
    }

    /**
     * Generates, verifies and loads the controller {@code name}, with the idempotency module on the
     * classpath of the build.
     */
    @NotNull
    private static Generated generate(
            @NotNull Path dir,
            @NotNull String name,
            @NotNull String routeAnnotations,
            @NotNull String classAnnotations,
            @NotNull Map<String, String> extraSources)
            throws Exception {
        Prepared prepared = prepare(dir, name, routeAnnotations, classAnnotations, extraSources);
        Harness h = prepared.harness();
        Set<String> sourceClassFiles = classFilesIn(dir);
        addClasspathOfTheIdempotencyModule(h);
        h.generate(
                prepared.controller(),
                HttpVerb.POST,
                prepared.neighbors().toArray(new KekropClass<?>[0]));
        h.buildWriteAndVerifyGenerated();
        h.loadAll();

        return new Generated(
                h,
                "com.example." + name + "$PostKekropRegistrar",
                "com.example." + name,
                textOfGeneratedClasses(dir, sourceClassFiles));
    }

    @NotNull
    private static Set<String> classFilesIn(@NotNull Path dir) throws Exception {
        try (Stream<Path> files = Files.walk(dir)) {
            return files.filter(p -> p.toString().endsWith(".class"))
                    .map(p -> dir.relativize(p).toString())
                    .collect(java.util.stream.Collectors.toSet());
        }
    }

    /** The bytes of every class generated after {@code before} was taken, as ISO-8859-1 text to search for names. */
    @NotNull
    private static String textOfGeneratedClasses(@NotNull Path dir, @NotNull Set<String> before)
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

    @NotNull
    private static Map<String, List<String>> keyHeader(@NotNull String... values) {
        return Map.of(KEY_HEADER, List.of(values));
    }

    @NotNull
    private static Map<String, Object> problemOf(@NotNull Harness.CapturedResponse response)
            throws Exception {
        return DispatcherGeneratorTest.bodyOf(response);
    }

    // Pins WEB-HANDLER-IDEMPOTENT-3.
    @Test
    @DisplayName(
            "an @Idempotent route in a build without kekrop-web-idempotency fails, naming the controller, the "
                    + "method and the missing module")
    void aMissingIdempotencyModuleFailsTheBuild(@TempDir Path dir) throws Exception {
        Prepared prepared =
                prepare(
                        dir,
                        "NoModuleController",
                        "@Post(\"/orders/{id}\") @Idempotent",
                        "",
                        Map.of());

        assertThatThrownBy(() ->
                        prepared.harness()
                                .generate(
                                        prepared.controller(),
                                        HttpVerb.POST,
                                        prepared.neighbors().toArray(new KekropClass<?>[0])))
                .hasMessageContaining("com.example.NoModuleController")
                .hasMessageContaining("create")
                .hasMessageContaining("kekrop-web-idempotency");
    }

    // Pins WEB-HANDLER-IDEMPOTENT-3.
    @Test
    @DisplayName(
            "a route without @Idempotent needs no kekrop-web-idempotency: it generates without the module")
    void aPlainRouteNeedsNoIdempotencyModule(@TempDir Path dir) throws Exception {
        Prepared prepared =
                prepare(dir, "PlainOrderController", "@Post(\"/orders/{id}\")", "", Map.of());
        Harness h = prepared.harness();

        h.generate(
                prepared.controller(),
                HttpVerb.POST,
                prepared.neighbors().toArray(new KekropClass<?>[0]));
        h.buildWriteAndVerifyGenerated();
        h.loadAll();

        Harness.CapturedResponse response =
                h.invokeRegistrar(
                        "com.example.PlainOrderController$PostKekropRegistrar",
                        h.newRequest(
                                "POST",
                                ORDER_PATH,
                                Map.of("id", "7"),
                                Map.of(),
                                Map.of(),
                                Map.of(),
                                "{}".getBytes(StandardCharsets.UTF_8)));
        assertThat(response.status).isEqualTo(200);
    }

    // Pins WEB-HANDLER-IDEMPOTENT-5, WEB-HANDLER-IDEMPOTENT-9.
    @Test
    @DisplayName(
            "with the module present the dispatcher verifies, loads, and names the route id as declared, "
                    + "the module accessor and the capture")
    void anIdempotentDispatcherNamesTheRouteIdTheModuleAndTheCapture(@TempDir Path dir)
            throws Exception {
        Generated route =
                generate(
                        dir,
                        "WiredController",
                        "@Post(\"/orders/{id}\") @Idempotent",
                        "",
                        Map.of());

        assertThat(route.generatedText())
                .contains("POST /orders/{id}")
                .contains("KekropIdempotencyModule")
                .contains("ResponseCapture")
                .contains("writeStored")
                .contains("Idempotent-Replayed");
    }

    // Pins WEB-HANDLER-IDEMPOTENT-5.
    @Test
    @DisplayName("the route id keeps the path template as written, not a request value")
    void theRouteIdKeepsTheTemplate(@TempDir Path dir) throws Exception {
        Generated route =
                generate(
                        dir,
                        "TemplateController",
                        "@Post(\"/orders/{id}\") @Idempotent",
                        "",
                        Map.of());

        assertThat(route.generatedText())
                .contains("POST /orders/{id}")
                .doesNotContain("POST /orders/7");
    }

    // Pins WEB-HANDLER-IDEMPOTENT-11.
    @Test
    @DisplayName(
            "a route without @Idempotent generates no reference to the store, the capture, the key header "
                    + "or the replay header")
    void aPlainRouteGeneratesNoIdempotencyHandling(@TempDir Path dir) throws Exception {
        Generated plain =
                generate(dir, "NothingController", "@Post(\"/orders/{id}\")", "", Map.of());

        assertThat(plain.generatedText())
                .doesNotContainIgnoringCase("idempotency")
                .doesNotContainIgnoringCase("idempotent")
                .doesNotContain("ResponseCapture")
                .doesNotContain("writeStored");
    }

    // Pins WEB-HANDLER-IDEMPOTENT-6.
    @Test
    @DisplayName(
            "a text that is no UUID answers 400 INVALID_IDEMPOTENCY_KEY and the route does not run")
    void aNonUuidKeyAnswers400(@TempDir Path dir) throws Exception {
        Generated route =
                generate(
                        dir,
                        "NonUuidController",
                        "@Post(\"/orders/{id}\") @Idempotent",
                        "",
                        Map.of());

        Harness.CapturedResponse response = route.post(keyHeader("not-a-uuid"));

        assertThat(response.status).isEqualTo(400);
        assertThat(problemOf(response)).containsEntry("code", "INVALID_IDEMPOTENCY_KEY");
        assertThat(route.calls()).isZero();
    }

    // Pins WEB-HANDLER-IDEMPOTENT-6.
    @Test
    @DisplayName("a version 1 UUID is refused with 400 INVALID_IDEMPOTENCY_KEY")
    void aVersionOneUuidAnswers400(@TempDir Path dir) throws Exception {
        Generated route =
                generate(
                        dir,
                        "VersionOneController",
                        "@Post(\"/orders/{id}\") @Idempotent",
                        "",
                        Map.of());

        Harness.CapturedResponse response = route.post(keyHeader(V1_KEY));

        assertThat(response.status).isEqualTo(400);
        assertThat(problemOf(response)).containsEntry("code", "INVALID_IDEMPOTENCY_KEY");
        assertThat(route.calls()).isZero();
    }

    // Pins WEB-HANDLER-IDEMPOTENT-6.
    @Test
    @DisplayName(
            "an empty key, a UUID without hyphens, a UUID with braces and a non-RFC variant are refused")
    void otherMalformedKeysAnswer400(@TempDir Path dir) throws Exception {
        Generated route =
                generate(
                        dir,
                        "MalformedController",
                        "@Post(\"/orders/{id}\") @Idempotent",
                        "",
                        Map.of());

        for (String bad :
                List.of(
                        "",
                        "9b2c6f1e4d3a4f6b8a1c0e5d7b3a9c21",
                        "{" + V4_KEY + "}",
                        "9b2c6f1e-4d3a-4f6b-ca1c-0e5d7b3a9c21",
                        " " + V4_KEY,
                        V4_KEY + "-0")) {
            Harness.CapturedResponse response = route.post(keyHeader(bad));

            assertThat(response.status).as("key '" + bad + "'").isEqualTo(400);
            assertThat(problemOf(response)).containsEntry("code", "INVALID_IDEMPOTENCY_KEY");
        }
        assertThat(route.calls()).isZero();
    }

    // Pins WEB-HANDLER-IDEMPOTENT-6.
    @Test
    @DisplayName("a key header sent on several lines is refused")
    void aKeySentOnSeveralLinesAnswers400(@TempDir Path dir) throws Exception {
        Generated route =
                generate(
                        dir,
                        "TwoLinesController",
                        "@Post(\"/orders/{id}\") @Idempotent",
                        "",
                        Map.of());

        Harness.CapturedResponse response =
                route.post(keyHeader(V4_KEY, UUID.randomUUID().toString()));

        assertThat(response.status).isEqualTo(400);
        assertThat(problemOf(response)).containsEntry("code", "INVALID_IDEMPOTENCY_KEY");
        assertThat(route.calls()).isZero();
    }

    // Pins WEB-HANDLER-IDEMPOTENT-6, WEB-HANDLER-IDEMPOTENT-7.
    @Test
    @DisplayName("a malformed key is refused under required = false as well")
    void aMalformedKeyIsRefusedWhenTheKeyIsOptional(@TempDir Path dir) throws Exception {
        Generated route =
                generate(
                        dir,
                        "OptionalMalformedController",
                        "@Post(\"/orders/{id}\") @Idempotent(required = false)",
                        "",
                        Map.of());

        Harness.CapturedResponse response = route.post(keyHeader("not-a-uuid"));

        assertThat(response.status).isEqualTo(400);
        assertThat(problemOf(response)).containsEntry("code", "INVALID_IDEMPOTENCY_KEY");
        assertThat(route.calls()).isZero();
    }

    // Pins WEB-HANDLER-IDEMPOTENT-7.
    @Test
    @DisplayName(
            "a missing key answers 400 IDEMPOTENCY_KEY_REQUIRED by default and the route does not run")
    void aMissingKeyAnswers400ByDefault(@TempDir Path dir) throws Exception {
        Generated route =
                generate(
                        dir,
                        "RequiredController",
                        "@Post(\"/orders/{id}\") @Idempotent",
                        "",
                        Map.of());

        Harness.CapturedResponse response = route.post(Map.of());

        assertThat(response.status).isEqualTo(400);
        assertThat(problemOf(response)).containsEntry("code", "IDEMPOTENCY_KEY_REQUIRED");
        assertThat(route.calls()).isZero();
    }

    // Pins WEB-HANDLER-IDEMPOTENT-7.
    @Test
    @DisplayName(
            "a missing key with required = false runs the route as without @Idempotent: the store is not "
                    + "touched and there is no replay header")
    void aMissingKeyRunsTheRouteWhenOptional(@TempDir Path dir) throws Exception {
        Generated route =
                generate(
                        dir,
                        "OptionalController",
                        "@Post(\"/orders/{id}\") @Idempotent(required = false)",
                        "",
                        Map.of());

        Harness.CapturedResponse response = route.post(Map.of());

        assertThat(response.status).isEqualTo(200);
        assertThat(new String(response.body, StandardCharsets.UTF_8)).isEqualTo("\"ok\"");
        assertThat(response.headers.keySet())
                .noneMatch(name -> name.equalsIgnoreCase("Idempotent-Replayed"));
        assertThat(route.calls()).isEqualTo(1);
    }

    // Pins WEB-HANDLER-IDEMPOTENT-12.
    @Test
    @DisplayName(
            "the interceptor's 401 answers before any key refusal: a malformed key and a missing key both "
                    + "meet the 401, and the route does not run")
    void anInterceptorRefusalAnswersBeforeTheKeyChecks(@TempDir Path dir) throws Exception {
        Generated route =
                generate(
                        dir,
                        "GatedOrderController",
                        "@Post(\"/orders/{id}\") @Idempotent",
                        "@Gated",
                        gateSources());

        Harness.CapturedResponse malformed = route.post(keyHeader("not-a-uuid"));
        Harness.CapturedResponse missing = route.post(Map.of());

        assertThat(malformed.status).isEqualTo(401);
        assertThat(missing.status).isEqualTo(401);
        assertThat(route.calls()).isZero();
    }

    // Pins WEB-HANDLER-HEADERS-4.
    @Test
    @DisplayName(
            "the registrar of a controller with an @Idempotent route also reports Idempotency-Key")
    void theRegistrarReportsTheKeyHeader(@TempDir Path dir) throws Exception {
        Generated route =
                generate(
                        dir, "CorsController", "@Post(\"/orders/{id}\") @Idempotent", "", Map.of());

        Set<String> reported = route.harness().declaredHeaderNames(route.registrar());

        assertThat(reported).contains("Idempotency-Key");
    }

    // Pins WEB-HANDLER-HEADERS-4.
    @Test
    @DisplayName(
            "the registrar of a controller with no @Idempotent route does not report Idempotency-Key")
    void aPlainRegistrarDoesNotReportTheKeyHeader(@TempDir Path dir) throws Exception {
        Generated route =
                generate(dir, "NoCorsKeyController", "@Post(\"/orders/{id}\")", "", Map.of());

        Set<String> reported = route.harness().declaredHeaderNames(route.registrar());

        assertThat(reported).doesNotContain("Idempotency-Key");
    }

    // Pins WEB-HANDLER-IDEMPOTENT-17.
    @Test
    @DisplayName(
            "with requestFingerprint = false the dispatcher verifies, loads and calls the store's execute "
                    + "without target and body, never the form with them")
    void aNoFingerprintDispatcherCallsTheFormWithoutTargetAndBody(@TempDir Path dir)
            throws Exception {
        Generated route =
                generate(
                        dir,
                        "NoFingerprintController",
                        "@Post(\"/orders/{id}\") @Idempotent(requestFingerprint = false)",
                        "",
                        Map.of());

        assertThat(route.generatedText())
                .contains(EXECUTE_WITHOUT_FINGERPRINT)
                .doesNotContain(EXECUTE_WITH_FINGERPRINT);
    }

    // Pins WEB-HANDLER-IDEMPOTENT-17, WEB-HANDLER-IDEMPOTENT-8.
    @Test
    @DisplayName(
            "with requestFingerprint = false a route without a @Body reads no raw body: the dispatcher never "
                    + "reads the request body to its end")
    void aNoFingerprintDispatcherReadsNoRawBody(@TempDir Path dir) throws Exception {
        Generated route =
                generate(
                        dir,
                        "NoBodyReadController",
                        "@Post(\"/orders/{id}\") @Idempotent(requestFingerprint = false)",
                        "",
                        Map.of());

        assertThat(route.generatedText()).doesNotContain("readAllBytes");
    }

    // Pins WEB-HANDLER-IDEMPOTENT-17.
    @Test
    @DisplayName(
            "with requestFingerprint = false the key checks still answer before the route and the store: a "
                    + "malformed key is 400 INVALID_IDEMPOTENCY_KEY and a missing key is 400 IDEMPOTENCY_KEY_REQUIRED")
    void aNoFingerprintDispatcherKeepsTheKeyChecks(@TempDir Path dir) throws Exception {
        Generated route =
                generate(
                        dir,
                        "NoFingerprintKeyController",
                        "@Post(\"/orders/{id}\") @Idempotent(requestFingerprint = false)",
                        "",
                        Map.of());

        Harness.CapturedResponse malformed = route.post(keyHeader("not-a-uuid"));
        Harness.CapturedResponse missing = route.post(Map.of());

        assertThat(malformed.status).isEqualTo(400);
        assertThat(problemOf(malformed)).containsEntry("code", "INVALID_IDEMPOTENCY_KEY");
        assertThat(missing.status).isEqualTo(400);
        assertThat(problemOf(missing)).containsEntry("code", "IDEMPOTENCY_KEY_REQUIRED");
        assertThat(route.calls()).isZero();
    }

    // Pins WEB-HANDLER-IDEMPOTENT-16, WEB-HANDLER-IDEMPOTENT-8.
    @Test
    @DisplayName(
            "a route with the default fingerprint, and one writing requestFingerprint = true, call the store "
                    + "with target and body, read the raw body and never call the form without them")
    void aDefaultDispatcherCallsTheFormWithTargetAndBody(@TempDir Path dir) throws Exception {
        Generated implicit =
                generate(
                        Files.createDirectories(dir.resolve("implicit")),
                        "DefaultFingerprintController",
                        "@Post(\"/orders/{id}\") @Idempotent",
                        "",
                        Map.of());
        Generated explicit =
                generate(
                        Files.createDirectories(dir.resolve("explicit")),
                        "ExplicitFingerprintController",
                        "@Post(\"/orders/{id}\") @Idempotent(requestFingerprint = true)",
                        "",
                        Map.of());

        for (Generated route : List.of(implicit, explicit)) {
            assertThat(route.generatedText())
                    .contains(EXECUTE_WITH_FINGERPRINT)
                    .doesNotContain(EXECUTE_WITHOUT_FINGERPRINT)
                    .contains("readAllBytes");
        }
    }

    // Pins WEB-HANDLER-IDEMPOTENT-13, WEB-HANDLER-IDEMPOTENT-17.
    @Test
    @DisplayName(
            "with requestFingerprint = false a route with a multipart @Body builds, verifies and calls the "
                    + "store without target and body")
    void aNoFingerprintMultipartRouteBuilds(@TempDir Path dir) throws Exception {
        Generated route =
                generate(
                        dir,
                        "NoFingerprintUploadController",
                        "@Post(\"/orders/{id}\") @Idempotent(requestFingerprint = false)",
                        "",
                        multipartSources(
                                "NoFingerprintUploadController",
                                "@Post(\"/orders/{id}\") @Idempotent(requestFingerprint = false)",
                                "",
                                ", @Body Upload body"));

        assertThat(route.generatedText())
                .contains(EXECUTE_WITHOUT_FINGERPRINT)
                .doesNotContain(EXECUTE_WITH_FINGERPRINT);
    }

    // Pins WEB-HANDLER-IDEMPOTENT-13, WEB-HANDLER-IDEMPOTENT-17.
    @Test
    @DisplayName(
            "with requestFingerprint = false a route whose interceptor binds a multipart @Body builds, "
                    + "verifies and calls the store without target and body")
    void aNoFingerprintRouteWithAMultipartInterceptorBuilds(@TempDir Path dir) throws Exception {
        Map<String, String> sources =
                multipartSources(
                        "NoFingerprintUploadingController",
                        "@Post(\"/orders/{id}\") @Idempotent(requestFingerprint = false)",
                        "@Uploading",
                        "");
        sources.putAll(multipartInterceptorSources());

        Generated route =
                generate(
                        dir,
                        "NoFingerprintUploadingController",
                        "@Post(\"/orders/{id}\") @Idempotent(requestFingerprint = false)",
                        "@Uploading",
                        sources);

        assertThat(route.generatedText())
                .contains(EXECUTE_WITHOUT_FINGERPRINT)
                .doesNotContain(EXECUTE_WITH_FINGERPRINT);
    }

    // Pins WEB-HANDLER-IDEMPOTENT-13, WEB-HANDLER-IDEMPOTENT-16.
    @Test
    @DisplayName(
            "ERROR: with the default fingerprint a route with a multipart @Body still fails the build, "
                    + "naming the controller, the method and that an idempotent route takes no multipart body")
    void aDefaultMultipartRouteStillFailsTheBuild(@TempDir Path dir) throws Exception {
        Prepared prepared =
                prepare(
                        dir,
                        "DefaultUploadController",
                        "",
                        "",
                        multipartSources(
                                "DefaultUploadController",
                                "@Post(\"/orders/{id}\") @Idempotent",
                                "",
                                ", @Body Upload body"));
        addClasspathOfTheIdempotencyModule(prepared.harness());

        assertThatThrownBy(() ->
                        prepared.harness()
                                .generate(
                                        prepared.controller(),
                                        HttpVerb.POST,
                                        prepared.neighbors().toArray(new KekropClass<?>[0])))
                .hasMessageContaining("com.example.DefaultUploadController")
                .hasMessageContaining("create")
                .hasMessageContaining("multipart");
    }

    // Pins WEB-HANDLER-IDEMPOTENT-13, WEB-HANDLER-IDEMPOTENT-16.
    @Test
    @DisplayName(
            "ERROR: with the default fingerprint a route whose interceptor binds a multipart @Body still "
                    + "fails the build, naming the interceptor")
    void aDefaultRouteWithAMultipartInterceptorStillFailsTheBuild(@TempDir Path dir)
            throws Exception {
        Map<String, String> sources =
                multipartSources(
                        "DefaultUploadingController",
                        "@Post(\"/orders/{id}\") @Idempotent",
                        "@Uploading",
                        "");
        sources.putAll(multipartInterceptorSources());
        Prepared prepared = prepare(dir, "DefaultUploadingController", "", "", sources);
        addClasspathOfTheIdempotencyModule(prepared.harness());

        assertThatThrownBy(() ->
                        prepared.harness()
                                .generate(
                                        prepared.controller(),
                                        HttpVerb.POST,
                                        prepared.neighbors().toArray(new KekropClass<?>[0])))
                .hasMessageContaining("com.example.DefaultUploadingController")
                .hasMessageContaining("com.example.UploadInterceptor")
                .hasMessageContaining("multipart");
    }

    /** Generates, verifies and loads the {@code @Put @Idempotent} dispatcher, then sends it a PUT with {@code headers}. */
    @NotNull
    private static Harness.CapturedResponse putWith(
            @NotNull Path dir,
            @NotNull String name,
            @NotNull Map<String, List<String>> headers,
            @NotNull String[] generatedTextOut)
            throws Exception {
        Prepared prepared = prepare(dir, name, "@Put(\"/orders/{id}\") @Idempotent", "", Map.of());
        Harness h = prepared.harness();
        Set<String> sourceClassFiles = classFilesIn(dir);
        addClasspathOfTheIdempotencyModule(h);
        h.generate(
                prepared.controller(),
                HttpVerb.PUT,
                prepared.neighbors().toArray(new KekropClass<?>[0]));
        h.buildWriteAndVerifyGenerated();
        h.loadAll();
        generatedTextOut[0] = textOfGeneratedClasses(dir, sourceClassFiles);
        return h.invokeRegistrar(
                "com.example." + name + "$PutKekropRegistrar",
                h.newRequest(
                        "PUT",
                        ORDER_PATH,
                        Map.of("id", "7"),
                        Map.of(),
                        headers,
                        Map.of(),
                        "{}".getBytes(StandardCharsets.UTF_8)));
    }

    // Pins WEB-HANDLER-IDEMPOTENT-1, WEB-HANDLER-IDEMPOTENT-5, WEB-HANDLER-IDEMPOTENT-7.
    @Test
    @DisplayName(
            "an @Idempotent @Put route generates verified bytecode naming the route id PUT /orders/{id}, and a "
                    + "missing key answers 400 IDEMPOTENCY_KEY_REQUIRED before the route runs")
    void anIdempotentPutDispatcherBuildsAndRefusesAMissingKey(@TempDir Path dir) throws Exception {
        String[] text = new String[1];

        Harness.CapturedResponse response = putWith(dir, "PutRequiredController", Map.of(), text);

        assertThat(text[0])
                .contains("PUT /orders/{id}")
                .contains("KekropIdempotencyModule")
                .contains("ResponseCapture")
                .contains("Idempotent-Replayed");
        assertThat(response.status).isEqualTo(400);
        assertThat(problemOf(response)).containsEntry("code", "IDEMPOTENCY_KEY_REQUIRED");
    }

    // Pins WEB-HANDLER-IDEMPOTENT-1, WEB-HANDLER-IDEMPOTENT-6.
    @Test
    @DisplayName(
            "an @Idempotent @Put route refuses a malformed key with 400 INVALID_IDEMPOTENCY_KEY")
    void anIdempotentPutDispatcherRefusesAMalformedKey(@TempDir Path dir) throws Exception {
        String[] text = new String[1];

        Harness.CapturedResponse response =
                putWith(dir, "PutMalformedController", keyHeader("not-a-uuid"), text);

        assertThat(response.status).isEqualTo(400);
        assertThat(problemOf(response)).containsEntry("code", "INVALID_IDEMPOTENCY_KEY");
    }
}
