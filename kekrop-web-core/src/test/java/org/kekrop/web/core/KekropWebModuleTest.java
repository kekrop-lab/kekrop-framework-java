package org.kekrop.web.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.MalformedURLException;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.net.URL;
import java.net.URLConnection;
import java.net.URLStreamHandler;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.ServiceLoader;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.lifecycle.KekropConfigSource;
import org.kekrop.lifecycle.KekropModule;
import org.kekrop.lifecycle.KekropModuleRegistry;
import org.kekrop.web.core.config.KekropWebConfig;
import org.kekrop.web.core.server.KekropWeb;

/**
 * Bucket-A contract oracle for {@link KekropWebModule} this module's own "visiting card" as an
 * ordinary {@code KekropModule} participant. Every server this suite opens is stopped in
 * {@link #stopEverything()} — the same defensive cleanup discipline {@code KekropWebLifecycleTest}
 * already uses.
 *
 * <p>Pins {@code WEB-CORE-LIFECYCLE-1}, {@code WEB-CORE-LIFECYCLE-2}, {@code WEB-CORE-LIFECYCLE-3}, {@code WEB-CORE-LIFECYCLE-4}, {@code WEB-CORE-LIFECYCLE-7},
 * {@code WEB-CORE-LIFECYCLE-8}.
 *
 * <p>Pins {@code WEB-CORE-LIFECYCLE-6}: the bind-collision tests (both orders, #loaderThenManualOnSamePortFailsAddressed and #manualThenLoaderOnSamePortFailsAddressed); the two-ports clause is pinned by KekropWebRequestConfigEndToEndTest.
 */
@DisplayName("KekropWebModule contract")
class KekropWebModuleTest {

    private KekropWebModule module;
    private KekropWeb manual;

    @AfterEach
    void stopEverything() {
        if (module != null) {
            module.shutdown();
        }
        if (manual != null) {
            manual.stop();
        }
    }

    private static @NotNull KekropWebConfig configWithPort(int port) {
        return KekropWebConfig.builder().port(port).build();
    }

    /** A free TCP port, momentarily reserved and released — precedent: this project's own bind-collision
     * test idiom for a config carrying a real, non-ephemeral port. */
    private static int findFreePort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        }
    }

    @Test
    @DisplayName(
            "KekropWebModule is actually discovered via ServiceLoader against the META-INF/services "
                    + "file naming it, exactly once — a services file is correct by inspection and broken in "
                    + "practice (a typo, a wrong loader, a resource that never reaches the jar), so this proves "
                    + "the lookup rather than reading the file")
    void discoveredViaServiceLoader() {
        List<KekropModule> discovered = new ArrayList<>();
        for (KekropModule found :
                ServiceLoader.load(
                        KekropModule.class, KekropWebModuleTest.class.getClassLoader())) {
            discovered.add(found);
        }

        assertThat(discovered)
                .as(
                        "this module's own compiled classpath must carry exactly one ServiceLoader-discoverable "
                                + "KekropModule, KekropWebModule itself")
                .hasSize(1)
                .first()
                .isInstanceOf(KekropWebModule.class);
    }

    @Test
    @DisplayName("init() prepares the server without opening the port")
    void initPreparesWithoutOpeningThePort() {
        module = new KekropWebModule();
        KekropModuleRegistry registry =
                KekropModuleRegistry.builder()
                        .put(KekropWebConfig.class, configWithPort(0))
                        .build();

        module.init(registry);

        // preparedWeb() is owned by module and closed via module.shutdown() in @AfterEach - never a
        // resource this test method itself should close.
        KekropWeb preparedWeb = module.preparedWeb();
        assertThat(preparedWeb).isNotNull();
        assertThat(preparedWeb.port()).isEqualTo(-1);
    }

    @Test
    @DisplayName("started() opens the port only after init() has already prepared the server")
    void startedOpensThePort() throws Exception {
        module = new KekropWebModule();
        KekropModuleRegistry registry =
                KekropModuleRegistry.builder()
                        .put(KekropWebConfig.class, configWithPort(0))
                        .build();
        module.init(registry);

        module.started();

        int port =
                Objects.requireNonNull(
                                module.preparedWeb(),
                                "init() must have already prepared the server")
                        .port();
        assertThat(port).isPositive();
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress("localhost", port), 2000);
            assertThat(socket.isConnected()).isTrue();
        }
    }

    // --- ready(): true only between a successful started() and shutdown() ---

    @Test
    @DisplayName("ready() is false before init() has run")
    void readyIsFalseBeforeInit() {
        module = new KekropWebModule();

        assertThat(module.ready()).isFalse();
    }

    @Test
    @DisplayName("ready() is still false after init() but before started() has opened the port")
    void readyIsFalseAfterInitButBeforeStarted() {
        module = new KekropWebModule();
        KekropModuleRegistry registry =
                KekropModuleRegistry.builder()
                        .put(KekropWebConfig.class, configWithPort(0))
                        .build();

        module.init(registry);

        assertThat(module.ready()).isFalse();
    }

    @Test
    @DisplayName("ready() is true once started() has actually opened the port")
    void readyIsTrueAfterStarted() {
        module = new KekropWebModule();
        KekropModuleRegistry registry =
                KekropModuleRegistry.builder()
                        .put(KekropWebConfig.class, configWithPort(0))
                        .build();
        module.init(registry);

        module.started();

        assertThat(module.ready()).isTrue();
    }

    @Test
    @DisplayName("ready() is false again once shutdown() begins")
    void readyIsFalseOnceShutdownBegins() {
        module = new KekropWebModule();
        KekropModuleRegistry registry =
                KekropModuleRegistry.builder()
                        .put(KekropWebConfig.class, configWithPort(0))
                        .build();
        module.init(registry);
        module.started();

        module.shutdown();

        assertThat(module.ready()).isFalse();
    }

    @Test
    @DisplayName(
            "ready() stays false after a failed started() (a bind collision) - the flag is only set "
                    + "once KekropWeb#open() has already returned without throwing")
    void readyStaysFalseAfterFailedStarted() throws Exception {
        int port = findFreePort();
        manual = KekropWeb.start(configWithPort(port));
        module = new KekropWebModule();
        KekropModuleRegistry registry =
                KekropModuleRegistry.builder()
                        .put(KekropWebConfig.class, configWithPort(port))
                        .build();
        module.init(registry);

        assertThatThrownBy(() -> module.started()).isInstanceOf(KekropWebCoreException.class);

        assertThat(module.ready()).isFalse();
    }

    @Test
    @DisplayName("shutdown() stops exactly the server this module opened")
    void shutdownStopsTheOpenedServer() throws Exception {
        module = new KekropWebModule();
        KekropModuleRegistry registry =
                KekropModuleRegistry.builder()
                        .put(KekropWebConfig.class, configWithPort(0))
                        .build();
        module.init(registry);
        module.started();
        int port =
                Objects.requireNonNull(
                                module.preparedWeb(),
                                "init() must have already prepared the server")
                        .port();

        module.shutdown();

        assertThatThrownBy(
                        () -> {
                            try (Socket socket = new Socket()) {
                                socket.connect(new InetSocketAddress("localhost", port), 2000);
                            }
                        })
                .isInstanceOf(IOException.class);
    }

    @Test
    @DisplayName("shutdown() before init() is a harmless no-op")
    void shutdownBeforeInitIsNoOp() {
        assertThatCode(() -> new KekropWebModule().shutdown()).doesNotThrowAnyException();
    }

    @Test
    @DisplayName(
            "shutdown() after init() but before started() is a harmless no-op (the loader's own "
                    + "rollback path: this module's init() may have succeeded while a later module's own init() "
                    + "then failed, so started() never ran on any module)")
    void shutdownAfterInitButBeforeStartedIsNoOp() {
        module = new KekropWebModule();
        KekropModuleRegistry registry =
                KekropModuleRegistry.builder()
                        .put(KekropWebConfig.class, configWithPort(0))
                        .build();
        module.init(registry);

        assertThatCode(() -> module.shutdown()).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("started() before init() is a harmless no-op")
    void startedBeforeInitIsNoOp() {
        assertThatCode(() -> new KekropWebModule().started()).doesNotThrowAnyException();
    }

    // --- stopping() / shutdown() split (WEB-CORE-LIFECYCLE-7, WEB-CORE-LIFECYCLE-8) ---

    private @NotNull KekropWebModule initializedModule(@NotNull Consumer<KekropWeb> serverStopper) {
        KekropWebModule created = new KekropWebModule(serverStopper);
        created.init(
                KekropModuleRegistry.builder()
                        .put(KekropWebConfig.class, configWithPort(0))
                        .build());
        module = created;
        return created;
    }

    private static boolean portAccepts(int port) {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress("localhost", port), 2000);
            return true;
        } catch (IOException refused) {
            return false;
        }
    }

    @Test
    @DisplayName("stopping() closes the port and leaves ready() false (WEB-CORE-LIFECYCLE-7)")
    void stoppingClosesThePortAndClearsReady() {
        KekropWebModule web = initializedModule(KekropWeb::stop);
        web.started();
        int port = Objects.requireNonNull(web.preparedWeb()).port();
        assertThat(web.ready()).isTrue();

        web.stopping();

        assertThat(web.ready()).isFalse();
        assertThat(portAccepts(port))
                .as("the port must be closed once stopping() returns")
                .isFalse();
    }

    @Test
    @DisplayName("ready() is already false when the server stop begins (WEB-CORE-LIFECYCLE-7)")
    void readyIsFalseWhenTheServerStopBegins() {
        AtomicReference<Boolean> readyAtStop = new AtomicReference<>();
        AtomicReference<KekropWebModule> self = new AtomicReference<>();
        KekropWebModule web =
                initializedModule(server -> {
                    readyAtStop.set(self.get().ready());
                    server.stop();
                });
        self.set(web);
        web.started();

        web.stopping();

        assertThat(readyAtStop.get())
                .as("ready() observed at the instant the stop begins")
                .isFalse();
    }

    @Test
    @DisplayName("stopping() stops the server although started() failed (WEB-CORE-LIFECYCLE-7)")
    void stoppingStopsTheServerAfterAFailedStarted() throws Exception {
        int port = findFreePort();
        manual = KekropWeb.start(configWithPort(port));
        AtomicInteger stops = new AtomicInteger();
        module =
                new KekropWebModule(server -> {
                    stops.incrementAndGet();
                    server.stop();
                });
        module.init(
                KekropModuleRegistry.builder()
                        .put(KekropWebConfig.class, configWithPort(port))
                        .build());
        assertThatThrownBy(() -> module.started()).isInstanceOf(KekropWebCoreException.class);

        module.stopping();

        assertThat(stops).hasValue(1);
        assertThat(module.ready()).isFalse();
    }

    @Test
    @DisplayName(
            "stopping() stops the prepared server although started() never ran (WEB-CORE-LIFECYCLE-7)")
    void stoppingStopsThePreparedServerWhenStartedNeverRan() {
        AtomicInteger stops = new AtomicInteger();
        KekropWebModule web =
                initializedModule(server -> {
                    stops.incrementAndGet();
                    server.stop();
                });

        web.stopping();

        assertThat(stops).hasValue(1);
    }

    @Test
    @DisplayName(
            "a failing server stop in stopping() propagates as KekropWebCoreException and ready() stays "
                    + "false (WEB-CORE-LIFECYCLE-7)")
    void stoppingPropagatesAServerStopFailure() {
        KekropWebCoreException failure =
                new KekropWebCoreException("boom", new IllegalStateException("cause"));
        AtomicInteger attempts = new AtomicInteger();
        KekropWebModule web =
                initializedModule(server -> {
                    // Fails once only: the @AfterEach shutdown() retries the stop and must be able
                    // to release the port.
                    if (attempts.incrementAndGet() == 1) {
                        throw failure;
                    }
                    server.stop();
                });
        web.started();

        assertThatThrownBy(web::stopping).isSameAs(failure);
        assertThat(web.ready()).isFalse();
    }

    @Test
    @DisplayName(
            "when stopping() returns no handler thread is still running: a request blocked inside its "
                    + "handler is aborted and the handler has finished (WEB-CORE-LIFECYCLE-7)")
    void stoppingReturnsOnlyAfterTheBlockedHandlerHasFinished() throws Exception {
        BlockingRouteRegistrar.reset();
        KekropWebModule web = initializedModule(KekropWeb::stop);
        web.started();
        int port = Objects.requireNonNull(web.preparedWeb()).port();
        try (HttpClient client = HttpClient.newHttpClient()) {
            client.sendAsync(
                    HttpRequest.newBuilder(
                                    URI.create(
                                            "http://localhost:"
                                                    + port
                                                    + BlockingRouteRegistrar.BLOCKING_PATH))
                            .build(),
                    HttpResponse.BodyHandlers.discarding());
            try {
                assertThat(BlockingRouteRegistrar.ENTERED.get().await(10, TimeUnit.SECONDS))
                        .as("the handler must have been entered before stopping() is called")
                        .isTrue();

                web.stopping();

                assertThat(BlockingRouteRegistrar.handlerFinished)
                        .as("the handler body must have completed by the time stopping() returns")
                        .isTrue();
                Thread handlerThread =
                        Objects.requireNonNull(BlockingRouteRegistrar.HANDLER_THREAD.get());
                assertThat(handlerThread.isAlive())
                        .as("the handler thread must not be running when stopping() returns")
                        .isFalse();
            } finally {
                // Releases the handler even when an assertion above failed, so nothing is left
                // blocked.
                BlockingRouteRegistrar.RELEASE.get().countDown();
            }
        }
    }

    @Test
    @DisplayName(
            "shutdown() after stopping() succeeds and stops nothing a second time (WEB-CORE-LIFECYCLE-8)")
    void shutdownAfterStoppingStopsNothingTwice() {
        AtomicInteger stops = new AtomicInteger();
        KekropWebModule web =
                initializedModule(server -> {
                    stops.incrementAndGet();
                    server.stop();
                });
        web.started();
        web.stopping();

        assertThatCode(web::shutdown).doesNotThrowAnyException();

        assertThat(stops).hasValue(1);
        assertThat(web.ready()).isFalse();
    }

    @Test
    @DisplayName(
            "shutdown() without stopping() (rollback after a failed init) still stops the prepared server "
                    + "and clears ready() (WEB-CORE-LIFECYCLE-8)")
    void shutdownWithoutStoppingStopsThePreparedServer() {
        AtomicInteger stops = new AtomicInteger();
        KekropWebModule web =
                initializedModule(server -> {
                    stops.incrementAndGet();
                    server.stop();
                });
        web.started();
        int port = Objects.requireNonNull(web.preparedWeb()).port();

        web.shutdown();

        assertThat(stops).hasValue(1);
        assertThat(web.ready()).isFalse();
        assertThat(portAccepts(port)).isFalse();
    }

    @Test
    @DisplayName("a repeated shutdown() is safe and stops nothing twice (WEB-CORE-LIFECYCLE-8)")
    void repeatedShutdownIsSafe() {
        AtomicInteger stops = new AtomicInteger();
        KekropWebModule web =
                initializedModule(server -> {
                    stops.incrementAndGet();
                    server.stop();
                });
        web.started();
        web.shutdown();

        assertThatCode(web::shutdown).doesNotThrowAnyException();

        assertThat(stops).hasValue(1);
    }

    @Test
    @DisplayName(
            "shutdown() retries the server stop when stopping() failed to stop it (WEB-CORE-LIFECYCLE-8)")
    void shutdownRetriesAfterAFailedStopping() {
        AtomicInteger attempts = new AtomicInteger();
        KekropWebModule web =
                initializedModule(server -> {
                    if (attempts.incrementAndGet() == 1) {
                        throw new KekropWebCoreException(
                                "first stop fails", new IllegalStateException("cause"));
                    }
                    server.stop();
                });
        web.started();
        assertThatThrownBy(web::stopping).isInstanceOf(KekropWebCoreException.class);

        assertThatCode(web::shutdown).doesNotThrowAnyException();

        assertThat(attempts).hasValue(2);
    }

    @Test
    @DisplayName("stopping() before init() is a harmless no-op (WEB-CORE-LIFECYCLE-2)")
    void stoppingBeforeInitIsNoOp() {
        assertThatCode(() -> new KekropWebModule().stopping()).doesNotThrowAnyException();
    }

    // --- Config resolution: registry vs. shared config source fallback (mirrors
    // KekropDatabaseModule) ---

    /**
     * A class loader serving a synthetic {@value KekropConfigSource#RESOURCE_NAME} resource with the
     * given content, delegating every other lookup to this test class's own loader — precedent:
     * {@code KekropDatabaseModuleTest}'s identical technique, needed here because
     * {@code KekropConfigSource#forTesting} is package-private to {@code kekrop-lifecycle}.
     * <p>
     * <b>Overrides both {@code getResourceAsStream} and {@code getResources}, consistently.</b>
     * {@code KekropConfigSource#load} now reads the classpath exclusively through
     * {@code ClassLoader#getResources} (to enforce its own one-file rule); a double overriding only
     * {@code getResourceAsStream} would silently look empty to it. {@code getResourceAsStream} is kept
     * serving the identical content regardless, so this double never disagrees with itself about what it
     * serves, whichever of the two methods a caller happens to use.
     */
    private static @NotNull ClassLoader classLoaderServing(@NotNull String propertiesContent) {
        return new ClassLoader(KekropWebModuleTest.class.getClassLoader()) {
            @Override
            public InputStream getResourceAsStream(String name) {
                if (KekropConfigSource.RESOURCE_NAME.equals(name)) {
                    return new ByteArrayInputStream(
                            propertiesContent.getBytes(StandardCharsets.UTF_8));
                }
                return super.getResourceAsStream(name);
            }

            @Override
            public Enumeration<URL> getResources(String name) throws IOException {
                if (KekropConfigSource.RESOURCE_NAME.equals(name)) {
                    return Collections.enumeration(List.of(fakeResourceUrl(propertiesContent)));
                }
                return super.getResources(name);
            }
        };
    }

    /**
     * Builds a {@code URL} backed by a hand-supplied {@link URLStreamHandler} so its content is served
     * straight from {@code content}, with no real file on disk — {@link URL#of(URI, URLStreamHandler)}
     * bypasses the JVM-wide handler-factory lookup entirely (same technique as
     * {@code KekropConfigSourceTest}'s own fake-resource helper in {@code kekrop-lifecycle}).
     */
    @NotNull
    private static URL fakeResourceUrl(@NotNull String content) throws MalformedURLException {
        return URL.of(
                URI.create("test:/kekrop-web-core/" + KekropConfigSource.RESOURCE_NAME),
                new URLStreamHandler() {
                    @Override
                    protected URLConnection openConnection(URL url) {
                        return new URLConnection(url) {
                            @Override
                            public void connect() {
                                // No real connection to establish - content is served directly
                                // below.
                            }

                            @Override
                            public InputStream getInputStream() {
                                return new ByteArrayInputStream(
                                        content.getBytes(StandardCharsets.UTF_8));
                            }
                        };
                    }
                });
    }

    @Test
    @DisplayName(
            "a registry entry always wins over the shared config source, even when the source "
                    + "could supply one")
    void registryEntryWinsOverConfigSource() {
        KekropWebConfig fromRegistry = configWithPort(0);
        KekropModuleRegistry registry =
                KekropModuleRegistry.builder().put(KekropWebConfig.class, fromRegistry).build();
        ClassLoader classLoaderWithUnusedFile = classLoaderServing("web.port=9\n");

        KekropWebConfig resolved =
                KekropWebModule.resolveConfig(registry, classLoaderWithUnusedFile);

        assertThat(resolved).isSameAs(fromRegistry);
    }

    @Test
    @DisplayName(
            "init() falls back to the shared config source when the registry carries no "
                    + "KekropWebConfig at all: hand-building the registry stays supported, it merely stops "
                    + "being mandatory")
    void resolveConfigFallsBackToConfigSourceWhenRegistryHasNone() {
        KekropModuleRegistry emptyRegistry = KekropModuleRegistry.builder().build();
        ClassLoader classLoader = classLoaderServing("web.port=0\nweb.access-log-enabled=false\n");

        // Explicit empty environment: without it, a real WEB_PORT/WEB_ACCESS_LOG_ENABLED on the
        // machine
        // running the build could silently override the file values asserted below.
        KekropWebConfig resolved =
                KekropWebModule.resolveConfig(emptyRegistry, classLoader, Map.of());

        assertThat(resolved.port()).isZero();
        assertThat(resolved.accessLogEnabled()).isFalse();
    }

    @Test
    @DisplayName(
            "the config-source fallback honors KekropConfigSource's own environment-over-file "
                    + "precedence")
    void resolveConfigFallsBackUsingEnvironmentOverride() {
        KekropModuleRegistry emptyRegistry = KekropModuleRegistry.builder().build();
        ClassLoader classLoader = classLoaderServing("web.port=0\nweb.access-log-enabled=false\n");
        Map<String, String> environment = Map.of("WEB_ACCESS_LOG_ENABLED", "true");

        KekropWebConfig resolved =
                KekropWebModule.resolveConfig(emptyRegistry, classLoader, environment);

        assertThat(resolved.accessLogEnabled())
                .as("the environment entry must win over the file's own value")
                .isTrue();
        // A key with no matching environment entry still comes from the file.
        assertThat(resolved.port()).isZero();
    }

    // --- Coexistence with the manual path: the loader and KekropWeb.start(...) under the same port
    // ---

    @Test
    @DisplayName(
            "running the loader AND opening by hand under the same port is addressed, not "
                    + "accidental: whichever binds second fails loudly, naming the port and the two collision "
                    + "shapes, never a bare wrapped BindException")
    void loaderThenManualOnSamePortFailsAddressed() throws Exception {
        int port = findFreePort();
        manual = KekropWeb.start(configWithPort(port));

        module = new KekropWebModule();
        KekropModuleRegistry registry =
                KekropModuleRegistry.builder()
                        .put(KekropWebConfig.class, configWithPort(port))
                        .build();
        module.init(registry);

        assertThatThrownBy(() -> module.started())
                .isInstanceOf(KekropWebCoreException.class)
                .hasMessageContaining(String.valueOf(port))
                .hasMessageContaining("already bound");
    }

    @Test
    @DisplayName("...and the reverse ordering is addressed the same way")
    void manualThenLoaderOnSamePortFailsAddressed() throws Exception {
        int port = findFreePort();
        module = new KekropWebModule();
        KekropModuleRegistry registry =
                KekropModuleRegistry.builder()
                        .put(KekropWebConfig.class, configWithPort(port))
                        .build();
        module.init(registry);
        module.started();

        assertThatThrownBy(() -> manual = KekropWeb.start(configWithPort(port)))
                .isInstanceOf(KekropWebCoreException.class)
                .hasMessageContaining(String.valueOf(port))
                .hasMessageContaining("already bound");
    }

    @Test
    @DisplayName("the module id is kekrop-web")
    void moduleIdIsKekropWeb() {
        assertThat(KekropWebModule.ID).isEqualTo("kekrop-web");
    }
}
