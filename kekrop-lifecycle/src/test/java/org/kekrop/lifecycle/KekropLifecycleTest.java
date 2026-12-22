package org.kekrop.lifecycle;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.Serial;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Modifier;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Oracle for {@link KekropLifecycle}: the entry point that initializes every discovered
 * {@link KekropModule} in its derived order, runs {@code started()} over the same order once every
 * {@code init} has succeeded, rolls back on a failure in either pass (a failed {@code init} must not
 * leave a live connection pool behind), and hands back a {@link KekropLifecycleHandle} that shuts down
 * in reverse.
 * <p>
 * Every scenario here drives {@link KekropLifecycle#initializeInOrder} directly against a hand-built
 * order, rather than a real {@code ServiceLoader} registration: {@code ServiceLoader} only ever
 * constructs a provider through its public no-arg constructor, so it cannot pass the per-test
 * "throw on init"/"throw on started"/"throw on shutdown" flags these scenarios need.
 * {@link #startDiscoversOrdersAndLogs()} separately exercises the full {@link KekropLifecycle#start}
 * pipeline (discovery + ordering + initialization) against the real test classpath, where
 * {@code KekropModuleLoaderTest.GoodModule} is registered.
 */
class KekropLifecycleTest {

    /**
     * A shared event log the application would normally reach through {@link KekropModuleRegistry};
     * every {@link RecordingModule} records its own {@code init}/{@code started}/{@code shutdown} calls
     * into it, so a test can assert both which modules ran and in what order.
     */
    private static final class EventLog {
        @NotNull private final List<String> events = new ArrayList<>();

        void record(@NotNull String event) {
            events.add(event);
        }

        @NotNull
        List<String> events() {
            return events;
        }
    }

    /**
     * A configurable, recording module: fixed identity per subclass, optionally throwing from
     * {@code init} and/or {@code shutdown}. Mirrors a real module that opens a resource in {@code init}
     * and must release it in {@code shutdown} — the {@link EventLog} obtained during {@code init} is
     * cached on the instance for {@code shutdown} to use, exactly as {@code shutdown()}'s own no-arg
     * signature forces a real module to do for whatever it acquired.
     */
    private abstract static class RecordingModule implements KekropModule {
        @NotNull private final String id;
        private final boolean failOnInit;
        private final boolean failOnStarted;
        private final boolean failOnShutdown;
        private EventLog eventLog;

        RecordingModule(
                @NotNull String id,
                boolean failOnInit,
                boolean failOnStarted,
                boolean failOnShutdown) {
            this.id = id;
            this.failOnInit = failOnInit;
            this.failOnStarted = failOnStarted;
            this.failOnShutdown = failOnShutdown;
        }

        @NotNull
        @Override
        public String id() {
            return id;
        }

        @Override
        public void init(@NotNull KekropModuleRegistry registry) {
            eventLog = registry.get(EventLog.class, id);
            eventLog.record(id + ":init");
            if (failOnInit) {
                throw new IllegalStateException(id + " init failed");
            }
        }

        @Override
        public void started() {
            eventLog.record(id + ":started");
            if (failOnStarted) {
                throw new IllegalStateException(id + " started failed");
            }
        }

        @Override
        public void shutdown() {
            eventLog.record(id + ":shutdown");
            if (failOnShutdown) {
                throw new IllegalStateException(id + " shutdown failed");
            }
        }
    }

    private static final class ModuleA extends RecordingModule {
        ModuleA(boolean failOnInit, boolean failOnShutdown) {
            super("a", failOnInit, false, failOnShutdown);
        }

        ModuleA(boolean failOnInit, boolean failOnStarted, boolean failOnShutdown) {
            super("a", failOnInit, failOnStarted, failOnShutdown);
        }
    }

    private static final class ModuleB extends RecordingModule {
        ModuleB(boolean failOnInit, boolean failOnShutdown) {
            super("b", failOnInit, false, failOnShutdown);
        }

        ModuleB(boolean failOnInit, boolean failOnStarted, boolean failOnShutdown) {
            super("b", failOnInit, failOnStarted, failOnShutdown);
        }
    }

    private static final class ModuleC extends RecordingModule {
        ModuleC(boolean failOnInit, boolean failOnShutdown) {
            super("c", failOnInit, false, failOnShutdown);
        }

        ModuleC(boolean failOnInit, boolean failOnStarted, boolean failOnShutdown) {
            super("c", failOnInit, failOnStarted, failOnShutdown);
        }
    }

    /**
     * A run-first ({@link KekropModule#first()} {@code true}) {@link RecordingModule},
     * for the init-first/shut-down-last scenarios below.
     */
    private static final class ModuleFirst extends RecordingModule {
        ModuleFirst(boolean failOnInit, boolean failOnStarted, boolean failOnShutdown) {
            super("first", failOnInit, failOnStarted, failOnShutdown);
        }

        @Override
        public boolean first() {
            return true;
        }
    }

    @NotNull
    private static KekropModuleRegistry registryWith(@NotNull EventLog eventLog) {
        return KekropModuleRegistry.builder().put(EventLog.class, eventLog).build();
    }

    /**
     * Runs {@code runnable} expecting it to throw a {@link KekropLifecycleException} and returns it, so
     * a test can assert on its cause/suppressed without depending on a particular AssertJ
     * {@code catchThrowableOfType} overload (precedent: {@code HandlerChainTest#cycleMessageOf}).
     */
    @NotNull
    private static KekropLifecycleException failureOf(@NotNull Runnable runnable) {
        try {
            runnable.run();
        } catch (KekropLifecycleException failure) {
            return failure;
        }
        throw new AssertionError(
                "expected a KekropLifecycleException, but no exception was thrown");
    }

    @Test
    // Pins LIFECYCLE-STARTUP-2.
    void initializesEveryModuleInOrder() {
        EventLog eventLog = new EventLog();
        ModuleA a = new ModuleA(false, false);
        ModuleB b = new ModuleB(false, false);
        ModuleC c = new ModuleC(false, false);

        KekropLifecycleHandle handle =
                KekropLifecycle.initializeInOrder(List.of(a, b, c), registryWith(eventLog));

        // Every RecordingModule also runs started() as part of the same call — see
        // startedRunsOnlyAfterEveryModuleInitHasSucceededAndInTheSameOrder() for the dedicated pin
        // on its
        // own ordering; this assertion only needs to include it to stay accurate.
        assertThat(eventLog.events())
                .containsExactly(
                        "a:init", "b:init", "c:init", "a:started", "b:started", "c:started");
        assertThat(handle.startupOrder()).containsExactly(a, b, c);
    }

    @Test
    // Pins LIFECYCLE-STARTUP-6.
    void startedRunsOnlyAfterEveryModuleInitHasSucceededAndInTheSameOrder() {
        // started() is a second pass over the SAME order, never interleaved with
        // init() — every init() must complete before the first started() runs, and started() itself
        // runs in the same order as init() (never reversed).
        EventLog eventLog = new EventLog();
        ModuleA a = new ModuleA(false, false, false);
        ModuleB b = new ModuleB(false, false, false);
        ModuleC c = new ModuleC(false, false, false);

        KekropLifecycle.initializeInOrder(List.of(a, b, c), registryWith(eventLog));

        assertThat(eventLog.events())
                .containsExactly(
                        "a:init", "b:init", "c:init", "a:started", "b:started", "c:started");
    }

    @Test
    // Pins LIFECYCLE-STARTUP-9.
    void failedStartedAbortsNamingTheFailingModuleAndPreservesItAsCause() {
        EventLog eventLog = new EventLog();
        ModuleA a = new ModuleA(false, false, false);
        ModuleB failingOnStarted = new ModuleB(false, true, false);
        ModuleC c = new ModuleC(false, false, false);

        assertThatThrownBy(() ->
                        KekropLifecycle.initializeInOrder(
                                List.of(a, failingOnStarted, c), registryWith(eventLog)))
                .isInstanceOf(KekropLifecycleException.class)
                .hasMessageContaining("'b'")
                .hasCauseInstanceOf(IllegalStateException.class)
                .cause()
                .hasMessageContaining("b started failed");
    }

    @Test
    // Pins LIFECYCLE-STARTUP-9.
    void failedStartedRollsBackEveryAlreadyInitializedModuleInReverseOrderIncludingTheFailingOne() {
        // Unlike a failed init(), a module whose started() throws DID already succeed its own
        // init() —
        // so it must be shut down like every other already-initialized module, not skipped as if it
        // never came up.
        EventLog eventLog = new EventLog();
        ModuleA a = new ModuleA(false, false, false);
        ModuleB failingOnStarted = new ModuleB(false, true, false);
        ModuleC c = new ModuleC(false, false, false);

        assertThatThrownBy(() ->
                        KekropLifecycle.initializeInOrder(
                                List.of(a, failingOnStarted, c), registryWith(eventLog)))
                .isInstanceOf(KekropLifecycleException.class);

        // All three modules' init() had already succeeded before b's started() threw (it records
        // its
        // own "started" event, then throws); c's own started() is never reached (b precedes it in
        // the
        // same-order second pass). All three are rolled back, in REVERSE order (c, b, a) — b
        // included,
        // since its init() did succeed.
        assertThat(eventLog.events())
                .containsExactly(
                        "a:init",
                        "b:init",
                        "c:init",
                        "a:started",
                        "b:started",
                        "c:shutdown",
                        "b:shutdown",
                        "a:shutdown");
    }

    @Test
    // Pins LIFECYCLE-STARTUP-10.
    void aFailureDuringRollbackAfterFailedStartedIsSuppressedAndNeverReplacesTheOriginalCause() {
        EventLog eventLog = new EventLog();
        ModuleA poisonOnShutdown = new ModuleA(false, false, true);
        ModuleB failingOnStarted = new ModuleB(false, true, false);
        ModuleC c = new ModuleC(false, false, false);

        KekropLifecycleException thrown =
                failureOf(() ->
                        KekropLifecycle.initializeInOrder(
                                List.of(poisonOnShutdown, failingOnStarted, c),
                                registryWith(eventLog)));

        assertThat(thrown.getCause())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("b started failed");
        assertThat(thrown.getSuppressed()).hasSize(1);
        assertThat(thrown.getSuppressed()[0]).hasMessageContaining("a shutdown failed");
    }

    @Test
    // Pins LIFECYCLE-MODULE-3.
    void aModuleOverridingNeitherStartedNorShutdownStillWorks() {
        // The default started() body means an existing
        // module (one overriding neither started() nor shutdown()) needs no change at all.
        KekropModule noOpModule =
                new KekropModule() {
                    @NotNull
                    @Override
                    public String id() {
                        return "no-op";
                    }

                    @Override
                    public void init(@NotNull KekropModuleRegistry registry) {
                        // Nothing to do: this module only exists to prove the two-pass sequence
                        // leaves a
                        // minimal module (no started()/shutdown() override) unaffected.
                    }
                };

        KekropLifecycleHandle handle =
                KekropLifecycle.initializeInOrder(
                        List.of(noOpModule), KekropModuleRegistry.builder().build());

        assertThat(handle.startupOrder()).containsExactly(noOpModule);
        assertThatCode(handle::shutdown).doesNotThrowAnyException();
    }

    @Test
    void resolvedSetAndStartupOrderAreAlwaysLogged() {
        // There is no allow-list, so this line is what makes the resolved set
        // visible — it must be logged unconditionally, not only on some verbose flag.
        EventLog eventLog = new EventLog();
        CapturingLog log = new CapturingLog();

        KekropLifecycle.initializeInOrder(
                List.of(new ModuleA(false, false), new ModuleB(false, false)),
                registryWith(eventLog));

        assertThat(log.infos)
                .anySatisfy(
                        line -> assertThat(line).contains("Resolved").contains("a").contains("b"));
        assertThat(log.infos)
                .anySatisfy(line ->
                        assertThat(line).contains("Startup order").contains("a").contains("b"));
    }

    @Test
    // Pins LIFECYCLE-STARTUP-7.
    void failedInitAbortsNamingTheFailingModuleAndPreservesItAsCause() {
        EventLog eventLog = new EventLog();
        ModuleA a = new ModuleA(false, false);
        ModuleB failing = new ModuleB(true, false);

        assertThatThrownBy(() ->
                        KekropLifecycle.initializeInOrder(
                                List.of(a, failing), registryWith(eventLog)))
                .isInstanceOf(KekropLifecycleException.class)
                .hasMessageContaining("'b'")
                .hasCauseInstanceOf(IllegalStateException.class)
                .cause()
                .hasMessageContaining("b init failed");
    }

    @Test
    // Pins LIFECYCLE-STARTUP-8.
    void failedInitRollsBackAlreadyInitializedModulesInReverseOrder() {
        // This is the exact hazard the filing consumer hit: a failed init must not leave an
        // already-initialized module's resource (e.g. a live connection pool) behind.
        EventLog eventLog = new EventLog();
        ModuleA a = new ModuleA(false, false);
        ModuleB b = new ModuleB(false, false);
        ModuleC failing = new ModuleC(true, false);

        assertThatThrownBy(() ->
                        KekropLifecycle.initializeInOrder(
                                List.of(a, b, failing), registryWith(eventLog)))
                .isInstanceOf(KekropLifecycleException.class);

        // a and b were initialized before c failed; both must be rolled back, in REVERSE order (b,
        // a) —
        // never the startup order, and c itself is never rolled back (its init never completed).
        assertThat(eventLog.events())
                .containsExactly("a:init", "b:init", "c:init", "b:shutdown", "a:shutdown");
    }

    @Test
    // Pins LIFECYCLE-STARTUP-10.
    void aFailureDuringRollbackIsSuppressedAndNeverReplacesTheOriginalCause() {
        // The poison module (a) throws from its own shutdown(), simulating a rollback that itself
        // fails. The original init failure (from c) must still be the thrown exception's cause; a's
        // rollback failure must be attached as suppressed, never replacing it.
        EventLog eventLog = new EventLog();
        CapturingLog log = new CapturingLog();
        ModuleA poisonOnShutdown = new ModuleA(false, true);
        ModuleB b = new ModuleB(false, false);
        ModuleC failing = new ModuleC(true, false);

        KekropLifecycleException thrown =
                failureOf(() ->
                        KekropLifecycle.initializeInOrder(
                                List.of(poisonOnShutdown, b, failing), registryWith(eventLog)));

        assertThat(thrown.getCause())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("c init failed");
        assertThat(thrown.getSuppressed()).hasSize(1);
        assertThat(thrown.getSuppressed()[0]).hasMessageContaining("a shutdown failed");

        // Rollback still proceeded past the poisoned module: b was still shut down even though a's
        // own
        // shutdown threw first (reverse order: b, then a).
        assertThat(eventLog.events())
                .containsExactly("a:init", "b:init", "c:init", "b:shutdown", "a:shutdown");

        // The rollback failure itself must also reach the log as a warning, not only end up
        // attached
        // as a suppressed exception — a caller relying on the log alone (e.g. piping it to a
        // monitoring
        // sink) must still see that module a's own rollback did not go cleanly.
        assertThat(log.warns)
                .anySatisfy(line ->
                        assertThat(line)
                                .contains("Rollback of module 'a' failed")
                                .contains("a shutdown failed"));
    }

    @Test
    // Pins LIFECYCLE-STARTUP-12.
    void handleShutdownDrivesTheReverseOfTheStartupOrder() {
        EventLog eventLog = new EventLog();
        ModuleA a = new ModuleA(false, false);
        ModuleB b = new ModuleB(false, false);
        ModuleC c = new ModuleC(false, false);

        KekropLifecycleHandle handle =
                KekropLifecycle.initializeInOrder(List.of(a, b, c), registryWith(eventLog));
        eventLog.events().clear();

        handle.shutdown();

        assertThat(eventLog.events()).containsExactly("c:shutdown", "b:shutdown", "a:shutdown");
    }

    @Test
    // Pins LIFECYCLE-STARTUP-13.
    void handleShutdownIsFailFastNotAggregating() {
        // Unlike rollback, an ordinary shutdown() propagates the first failure immediately and does
        // not
        // attempt the remaining modules — documented explicitly on KekropLifecycleHandle's own
        // javadoc.
        EventLog eventLog = new EventLog();
        ModuleA a = new ModuleA(false, false);
        ModuleB poisonOnShutdown = new ModuleB(false, true);
        ModuleC c = new ModuleC(false, false);

        KekropLifecycleHandle handle =
                KekropLifecycle.initializeInOrder(
                        List.of(a, poisonOnShutdown, c), registryWith(eventLog));
        eventLog.events().clear();

        assertThatThrownBy(handle::shutdown)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("b shutdown failed");

        // c was shut down (first in reverse order); b's own shutdown threw; a was never reached.
        assertThat(eventLog.events()).containsExactly("c:shutdown", "b:shutdown");
    }

    @Test
    // Pins LIFECYCLE-STARTUP-3.
    void startDiscoversOrdersAndLogs() {
        // End-to-end through the real ServiceLoader test classpath, where GoodModule is registered
        // (src/test/resources/META-INF/services/org.kekrop.lifecycle.KekropModule).
        CapturingLog log = new CapturingLog();
        KekropModuleRegistry registry = KekropModuleRegistry.builder().build();

        KekropLifecycleHandle handle = KekropLifecycle.start(getClass().getClassLoader(), registry);

        assertThat(handle.startupOrder())
                .hasAtLeastOneElementOfType(KekropModuleLoaderTest.GoodModule.class);
        assertThat(log.infos).anySatisfy(line -> assertThat(line).contains("Resolved"));
        assertThat(log.infos).anySatisfy(line -> assertThat(line).contains("Startup order"));
    }

    @Test
    // Pins LIFECYCLE-STARTUP-4.
    void startWithNoArgumentsDiscoversFromTheContextClassLoaderAgainstAnEmptyRegistry() {
        // The shrunk-main convenience — the current thread's context class
        // loader (where GoodModule is registered, same real test classpath as
        // startDiscoversOrdersAndLogs)
        // and an empty registry, with no explicit ClassLoader/KekropModuleRegistry argument at all.
        KekropLifecycleHandle handle = KekropLifecycle.start();

        assertThat(handle.startupOrder())
                .hasAtLeastOneElementOfType(KekropModuleLoaderTest.GoodModule.class);
    }

    @Test
    void runFirstModuleInitializesFirstAndIsRolledBackLastEvenOnFailure() {
        // A run-first module must both initialize before every other module AND
        // be torn down after every other module — including during rollback, not only an ordinary
        // shutdown() (already pinned generically by
        // handleShutdownDrivesTheReverseOfTheStartupOrder).
        // The order is derived via KekropModuleChain (its own job — KekropModuleChainTest pins the
        // run-first placement itself directly), so this test proves the two pieces compose
        // correctly
        // end-to-end.
        EventLog eventLog = new EventLog();
        ModuleFirst runFirst = new ModuleFirst(false, false, false);
        ModuleA a = new ModuleA(false, false);
        ModuleB failing = new ModuleB(true, false);

        List<KekropModule> order = KekropModuleChain.of(List.of(failing, a, runFirst)).modules();
        assertThat(order.getFirst()).isSameAs(runFirst);

        assertThatThrownBy(() -> KekropLifecycle.initializeInOrder(order, registryWith(eventLog)))
                .isInstanceOf(KekropLifecycleException.class);

        // "first" and "a" were initialized before "b" failed; both are rolled back in reverse of
        // the
        // derived order — "first", initialized before "a", is therefore rolled back AFTER it.
        assertThat(eventLog.events())
                .containsExactly("first:init", "a:init", "b:init", "a:shutdown", "first:shutdown");
    }

    @Test
    // Pins LIFECYCLE-RUNNING-6.
    void runningModulesViewIsReachableFromTheRegistryDuringInit() {
        // KekropLifecycle layers a KekropRunningModules entry onto the registry
        // before init() runs, reachable the same way as any other entry.
        EventLog eventLog = new EventLog();
        ModuleA a = new ModuleA(false, false);
        ModuleB b = new ModuleB(false, false);
        List<List<KekropRunningModules.Entry>> seenDuringInit = new ArrayList<>();
        KekropModule capturing =
                new KekropModule() {
                    @NotNull
                    @Override
                    public String id() {
                        return "capturing";
                    }

                    @Override
                    public void init(@NotNull KekropModuleRegistry registry) {
                        KekropRunningModules runningModules =
                                registry.get(KekropRunningModules.class, id());
                        seenDuringInit.add(runningModules.entries());
                    }
                };

        KekropLifecycle.initializeInOrder(List.of(a, b, capturing), registryWith(eventLog));

        assertThat(seenDuringInit).hasSize(1);
        assertThat(seenDuringInit.getFirst())
                .extracting(KekropRunningModules.Entry::id)
                .containsExactly("a", "b", "capturing");
    }

    @Test
    void kekropLifecycleIsANonInstantiableUtilityClass() throws NoSuchMethodException {
        assertThat(Modifier.isFinal(KekropLifecycle.class.getModifiers())).isTrue();

        Constructor<KekropLifecycle> constructor = KekropLifecycle.class.getDeclaredConstructor();

        assertThat(Modifier.isPrivate(constructor.getModifiers())).isTrue();
    }

    // --- Error propagation, log wording, view semantics and the full start() sequence ---

    /** An {@link Error} standing in for a JVM-level failure thrown from a module. */
    private static final class TestError extends Error {
        @Serial private static final long serialVersionUID = 1L;

        TestError(@NotNull String message) {
            super(message);
        }
    }

    /** A module that throws an {@link Error} (not a {@link RuntimeException}) from init or started. */
    private static final class ErrorModule implements KekropModule {
        @NotNull
        private final TestError error = new TestError("boom: an Error, not a RuntimeException");

        private final boolean onInit;
        private EventLog eventLog;

        ErrorModule(boolean onInit) {
            this.onInit = onInit;
        }

        @NotNull
        @Override
        public String id() {
            return "e";
        }

        @Override
        public void init(@NotNull KekropModuleRegistry registry) {
            eventLog = registry.get(EventLog.class, id());
            eventLog.record("e:init");
            if (onInit) {
                throw error;
            }
        }

        @Override
        public void started() {
            eventLog.record("e:started");
            if (!onInit) {
                throw error;
            }
        }

        @Override
        public void shutdown() {
            eventLog.record("e:shutdown");
        }
    }

    /**
     * A module that keeps the {@link KekropRunningModules} view it was handed in {@code init}, and the
     * ids the view listed at that moment, so a test can read both after the startup returned.
     */
    private static final class ViewCapturingModule implements KekropModule {
        private volatile boolean ready;
        private KekropRunningModules view;
        private List<String> idsListedDuringInit = List.of();

        @NotNull
        @Override
        public String id() {
            return "view";
        }

        @Override
        public void init(@NotNull KekropModuleRegistry registry) {
            view = registry.get(KekropRunningModules.class, id());
            idsListedDuringInit =
                    view.entries().stream().map(KekropRunningModules.Entry::id).toList();
        }

        @Override
        public boolean ready() {
            return ready;
        }
    }

    /**
     * A module discoverable through a {@code ServiceLoader} registration served by {@link #probeLoader},
     * recording everything it observes into the static {@link #EVENTS} (a provider is constructed by
     * {@code ServiceLoader} itself, so it can reach the test only through static state; every test that
     * uses it clears the list before and after).
     */
    public static final class ProbeModule implements KekropModule {
        static final List<String> EVENTS = new ArrayList<>();
        static KekropModuleRegistry lastRegistry;

        public ProbeModule() {
            // ServiceLoader requires an accessible public no-arg constructor.
        }

        @NotNull
        @Override
        public String id() {
            return "probe";
        }

        @Override
        public void init(@NotNull KekropModuleRegistry registry) {
            lastRegistry = registry;
            EVENTS.add("probe:init");
        }

        @Override
        public void started() {
            EVENTS.add("probe:started");
        }
    }

    /** A class loader serving a fixed list of URLs for the named resources and delegating every other name. */
    private static final class ResourcesClassLoader extends ClassLoader {
        @NotNull private final Map<String, List<URL>> resources;

        ResourcesClassLoader(
                @NotNull ClassLoader parent, @NotNull Map<String, List<URL>> resources) {
            super(parent);
            this.resources = resources;
        }

        @Override
        public Enumeration<URL> getResources(String name) throws IOException {
            List<URL> own = resources.get(name);
            return own != null ? Collections.enumeration(own) : super.getResources(name);
        }
    }

    /**
     * A class loader that discovers exactly {@link ProbeModule}, no {@code kekrop.properties} and either no
     * config descriptor or the given descriptor text.
     */
    @NotNull
    private static ClassLoader probeLoader(@NotNull Path directory, String descriptorText)
            throws IOException {
        Path services =
                Files.writeString(
                        directory.resolve("services"), ProbeModule.class.getName() + "\n");
        Map<String, List<URL>> resources = new HashMap<>();
        resources.put(
                "META-INF/services/" + KekropModule.class.getName(),
                List.of(services.toUri().toURL()));
        resources.put(KekropConfigSource.RESOURCE_NAME, List.of());
        if (descriptorText == null) {
            resources.put(KekropConfigDescriptorReader.RESOURCE_NAME, List.of());
        } else {
            Path descriptor =
                    Files.writeString(directory.resolve("descriptor.properties"), descriptorText);
            resources.put(
                    KekropConfigDescriptorReader.RESOURCE_NAME,
                    List.of(descriptor.toUri().toURL()));
        }
        return new ResourcesClassLoader(KekropLifecycleTest.class.getClassLoader(), resources);
    }

    @Test
    void failedInitDoesNotInitializeAnyLaterModule() {
        // Pins LIFECYCLE-STARTUP-7: "no later module is initialized".
        EventLog eventLog = new EventLog();
        ModuleA a = new ModuleA(false, false);
        ModuleB failing = new ModuleB(true, false);
        ModuleC later = new ModuleC(false, false);

        assertThatThrownBy(() ->
                        KekropLifecycle.initializeInOrder(
                                List.of(a, failing, later), registryWith(eventLog)))
                .isInstanceOf(KekropLifecycleException.class);

        assertThat(eventLog.events()).containsExactly("a:init", "b:init", "a:shutdown");
    }

    @Test
    void anErrorFromInitPropagatesUnwrappedWithoutRollback() {
        // Pins LIFECYCLE-STARTUP-11: only a RuntimeException triggers the rollback.
        EventLog eventLog = new EventLog();
        CapturingLog log = new CapturingLog();
        ModuleA a = new ModuleA(false, false);
        ErrorModule failing = new ErrorModule(true);
        ModuleC later = new ModuleC(false, false);

        assertThatThrownBy(() ->
                        KekropLifecycle.initializeInOrder(
                                List.of(a, failing, later), registryWith(eventLog)))
                .isSameAs(failing.error);

        assertThat(eventLog.events()).containsExactly("a:init", "e:init");
        assertThat(log.warns).isEmpty();
    }

    @Test
    void anErrorFromStartedPropagatesUnwrappedWithoutRollback() {
        // Pins LIFECYCLE-STARTUP-11, the started() half.
        EventLog eventLog = new EventLog();
        CapturingLog log = new CapturingLog();
        ModuleA a = new ModuleA(false, false);
        ErrorModule failing = new ErrorModule(false);
        ModuleC later = new ModuleC(false, false);

        assertThatThrownBy(() ->
                        KekropLifecycle.initializeInOrder(
                                List.of(a, failing, later), registryWith(eventLog)))
                .isSameAs(failing.error);

        assertThat(eventLog.events())
                .containsExactly("a:init", "e:init", "c:init", "a:started", "e:started");
        assertThat(log.warns).isEmpty();
    }

    @Test
    void theResolvedSetAndStartupOrderLinesHaveTheFixedWording() {
        // Pins LIFECYCLE-STARTUP-18 (the two startup lines).
        CapturingLog log = new CapturingLog();

        KekropLifecycle.initializeInOrder(
                List.of(
                        new ModuleA(false, false),
                        new ModuleB(false, false),
                        new ModuleC(false, false)),
                registryWith(new EventLog()));

        assertThat(log.infos)
                .containsExactly("Resolved 3 module(s): [a, b, c]", "Startup order: [a, b, c]");
    }

    @Test
    void theFailureWarningNamesThePassAndTheRollbackScopeAndEachRolledBackModuleIsLogged() {
        // Pins LIFECYCLE-STARTUP-18 (failure message, rollback lines).
        CapturingLog initLog = new CapturingLog();
        ModuleB failingB = new ModuleB(true, false);
        assertThatThrownBy(() ->
                        KekropLifecycle.initializeInOrder(
                                List.of(new ModuleA(false, false), failingB),
                                registryWith(new EventLog())))
                .isInstanceOf(KekropLifecycleException.class);

        CapturingLog firstLog = new CapturingLog();
        ModuleA failingFirst = new ModuleA(true, false);
        assertThatThrownBy(() ->
                        KekropLifecycle.initializeInOrder(
                                List.of(failingFirst, new ModuleB(false, false)),
                                registryWith(new EventLog())))
                .isInstanceOf(KekropLifecycleException.class);

        CapturingLog startedLog = new CapturingLog();
        ModuleB failingOnStarted = new ModuleB(false, true, false);
        assertThatThrownBy(() ->
                        KekropLifecycle.initializeInOrder(
                                List.of(new ModuleA(false, false), failingOnStarted),
                                registryWith(new EventLog())))
                .isInstanceOf(KekropLifecycleException.class);

        assertThat(initLog.warns)
                .containsExactly(
                        "Module 'b' ("
                                + ModuleB.class.getName()
                                + ") failed to initialize; rolling back 1 already-initialized module(s) in reverse order.");
        assertThat(initLog.infos).contains("Rolled back module 'a'.");
        assertThat(firstLog.warns)
                .containsExactly(
                        "Module 'a' ("
                                + ModuleA.class.getName()
                                + ") failed to initialize; no other module had started yet.");
        assertThat(startedLog.warns)
                .containsExactly(
                        "Module 'b' ("
                                + ModuleB.class.getName()
                                + ") failed to start; rolling back 2 already-initialized module(s) in reverse order.");
        assertThat(startedLog.infos)
                .containsSequence("Rolled back module 'b'.", "Rolled back module 'a'.");
    }

    @Test
    void theHandleLogsEachModuleBeforeShuttingItDown() {
        // Pins LIFECYCLE-STARTUP-18 (shutdown lines).
        CapturingLog log = new CapturingLog();
        KekropLifecycleHandle handle =
                KekropLifecycle.initializeInOrder(
                        List.of(
                                new ModuleA(false, false),
                                new ModuleB(false, false),
                                new ModuleC(false, false)),
                        registryWith(new EventLog()));

        handle.shutdown();

        assertThat(log.infos)
                .containsSequence(
                        "Shutting down module 'c'.",
                        "Shutting down module 'b'.",
                        "Shutting down module 'a'.");
    }

    @Test
    void reflectiveInstantiationOfTheUtilityClassFailsWithAnAssertionError()
            throws NoSuchMethodException {
        // The private constructor does not merely exist, it throws.
        Constructor<KekropLifecycle> constructor = KekropLifecycle.class.getDeclaredConstructor();
        constructor.setAccessible(true);

        assertThatThrownBy(constructor::newInstance)
                .isInstanceOf(InvocationTargetException.class)
                .hasCauseInstanceOf(AssertionError.class);
    }

    @Test
    void theRunningModulesViewListsEveryModuleBeforeItsInitAndReadsTheRunningInstanceLive() {
        // Pins LIFECYCLE-RUNNING-7 and LIFECYCLE-RUNNING-1: the view wraps the very instances being
        // started, lists every module whether or not its init has run yet, filters nothing by
        // readiness,
        // and stays usable after init returned when the module keeps the reference.
        EventLog eventLog = new EventLog();
        ViewCapturingModule first = new ViewCapturingModule();
        ModuleA a = new ModuleA(false, false);
        ModuleB b = new ModuleB(false, false);

        KekropLifecycle.initializeInOrder(List.of(first, a, b), registryWith(eventLog));

        assertThat(first.idsListedDuringInit).containsExactly("view", "a", "b");
        assertThat(first.view.entries().getFirst().ready()).isFalse();

        first.ready = true;

        assertThat(first.view.entries().getFirst().ready()).isTrue();
    }

    @Test
    void startWithNoArgumentsUsesTheContextClassLoaderAndAnEmptyRegistry(@TempDir Path tempDir)
            throws Exception {
        // Pins LIFECYCLE-STARTUP-4 in full: a context class loader that serves only ProbeModule
        // decides
        // what is discovered, and the registry the module is handed carries nothing but the layered
        // running-modules view (read reflectively: the registry offers no way to enumerate itself).
        ClassLoader original = Thread.currentThread().getContextClassLoader();
        ProbeModule.EVENTS.clear();
        ProbeModule.lastRegistry = null;
        try {
            Thread.currentThread().setContextClassLoader(probeLoader(tempDir, null));

            KekropLifecycleHandle handle = KekropLifecycle.start();

            assertThat(handle.startupOrder()).singleElement().isInstanceOf(ProbeModule.class);
            Field values = KekropModuleRegistry.class.getDeclaredField("values");
            values.setAccessible(true);
            Map<?, ?> held = (Map<?, ?>) values.get(ProbeModule.lastRegistry);
            assertThat(held.size()).isEqualTo(1);
            assertThat(held.containsKey(KekropRunningModules.class)).isTrue();
        } finally {
            Thread.currentThread().setContextClassLoader(original);
            ProbeModule.EVENTS.clear();
            ProbeModule.lastRegistry = null;
        }
    }

    @Test
    void startRunsTheSettingsLogThenTheResolvedLinesThenInitThenStartedInOneFixedSequence(
            @TempDir Path tempDir) throws Exception {
        // Pins LIFECYCLE-STARTUP-1 (the sequence), LIFECYCLE-STARTUP-5 (the resolved lines come
        // before the
        // first init), LIFECYCLE-CONFIGLOG-8 (the settings log is written by start, ahead of the
        // resolved
        // lines) and LIFECYCLE-CONFIGLOG-1 (effective value and source of a declared key).
        ProbeModule.EVENTS.clear();
        try {
            ClassLoader loader =
                    probeLoader(
                            tempDir,
                            """
                            probe.port.type=int
                            probe.port.default=1
                            probe.port.description=The probe port.
                            probe.port.secret=false
                            """);

            new CapturingLog(ProbeModule.EVENTS);
            KekropLifecycleHandle handle =
                    KekropLifecycle.start(loader, KekropModuleRegistry.builder().build());

            assertThat(ProbeModule.EVENTS)
                    .containsExactly(
                            "log:config[probe]: probe.port = 1 (default)",
                            "log:Resolved 1 module(s): [probe]",
                            "log:Startup order: [probe]",
                            "probe:init",
                            "probe:started");
            assertThat(handle.startupOrder()).singleElement().isInstanceOf(ProbeModule.class);
        } finally {
            ProbeModule.EVENTS.clear();
        }
    }

    @Test
    void aBrokenDescriptorFailsStartBeforeAnythingIsLoggedOrInitialized(@TempDir Path tempDir)
            throws Exception {
        // Pins LIFECYCLE-CONFIGLOG-7: the settings step runs before the first init and fails the
        // startup.
        ProbeModule.EVENTS.clear();
        try {
            ClassLoader loader = probeLoader(tempDir, "probe.port.typo=int\n");

            new CapturingLog(ProbeModule.EVENTS);
            assertThatThrownBy(() ->
                            KekropLifecycle.start(loader, KekropModuleRegistry.builder().build()))
                    .isInstanceOf(KekropLifecycleException.class)
                    .hasMessageContaining("probe.port.typo");

            assertThat(ProbeModule.EVENTS).isEmpty();
        } finally {
            ProbeModule.EVENTS.clear();
        }
    }

    @Test
    // Pins LIFECYCLE-STARTUP-20.
    void startRejectsANullClassLoaderOrRegistryNamingTheArgument() {
        ClassLoader loader = getClass().getClassLoader();
        KekropModuleRegistry registry = KekropModuleRegistry.builder().build();
        CapturingLog log = new CapturingLog();

        assertThatThrownBy(() -> KekropLifecycle.start(nothing(), registry))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("classLoader");
        assertThatThrownBy(() -> KekropLifecycle.start(loader, nothing()))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("registry");
        assertThatThrownBy(() -> KekropLifecycle.start(nothing(), registry))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("classLoader");
        assertThatThrownBy(() -> KekropLifecycle.start(loader, nothing()))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("registry");

        // Rejected before any discovery: nothing was logged.
        assertThat(log.infos).isEmpty();
        assertThat(log.warns).isEmpty();
    }

    @Test
    // Pins LIFECYCLE-STARTUP-21.
    void startupOrderIsAnUnmodifiableCopyAndASecondShutdownShutsEveryModuleDownAgain() {
        EventLog eventLog = new EventLog();
        List<KekropModule> order =
                new ArrayList<>(List.of(new ModuleA(false, false), new ModuleB(false, false)));

        KekropLifecycleHandle handle =
                KekropLifecycle.initializeInOrder(order, registryWith(eventLog));
        order.clear();

        assertThat(handle.startupOrder()).hasSize(2);
        assertThatThrownBy(() -> clearAll(handle.startupOrder()))
                .isInstanceOf(UnsupportedOperationException.class);

        eventLog.events().clear();
        handle.shutdown();
        handle.shutdown();

        assertThat(eventLog.events())
                .containsExactly("b:shutdown", "a:shutdown", "b:shutdown", "a:shutdown");
    }

    @Test
    // Pins LIFECYCLE-STARTUP-21.
    void aSecondShutdownIsFailFastAgainJustLikeTheFirst() {
        EventLog eventLog = new EventLog();
        KekropLifecycleHandle handle =
                KekropLifecycle.initializeInOrder(
                        List.of(new ModuleA(false, false), new ModuleB(false, true)),
                        registryWith(eventLog));
        eventLog.events().clear();

        assertThatThrownBy(handle::shutdown).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(handle::shutdown).isInstanceOf(IllegalStateException.class);

        assertThat(eventLog.events()).containsExactly("b:shutdown", "b:shutdown");
    }

    /** A module whose id() can be switched to {@code null} after it has started. */
    private static final class VanishingIdModule implements KekropModule {
        private String id;
        private final List<String> shutdownCalls = new ArrayList<>();

        VanishingIdModule(String id) {
            this.id = id;
        }

        void dropId() {
            id = null;
        }

        @NotNull
        @Override
        public String id() {
            return id;
        }

        @Override
        public void init(@NotNull KekropModuleRegistry registry) {
            // nothing to open
        }

        @Override
        public void shutdown() {
            shutdownCalls.add("shutdown");
        }
    }

    @Test
    // Pins LIFECYCLE-ORDERING-15.
    void aNullIdInTheResolvedSetLineFailsNamingTheClass() {
        VanishingIdModule module = new VanishingIdModule("x");
        module.dropId();

        assertThatThrownBy(() ->
                        KekropLifecycle.initializeInOrder(
                                List.of(module), KekropModuleRegistry.builder().build()))
                .isInstanceOf(KekropLifecycleException.class)
                .hasMessageContaining(VanishingIdModule.class.getName())
                .hasMessageContaining("null from id()");
    }

    @Test
    // Pins LIFECYCLE-ORDERING-15.
    void aNullIdInTheRollbackLineFailsNamingTheClass() {
        VanishingIdModule first = new VanishingIdModule("first");
        // The failing module drops the first module's id while the startup is in flight.
        KekropModule failing =
                new KekropModule() {
                    @NotNull
                    @Override
                    public String id() {
                        return "failing";
                    }

                    @Override
                    public void init(@NotNull KekropModuleRegistry registry) {
                        first.dropId();
                        throw new IllegalStateException("failing init");
                    }
                };

        assertThatThrownBy(() ->
                        KekropLifecycle.initializeInOrder(
                                List.of(first, failing), KekropModuleRegistry.builder().build()))
                .isInstanceOf(KekropLifecycleException.class)
                .hasMessageContaining(VanishingIdModule.class.getName())
                .hasMessageContaining("null from id()");
    }

    @Test
    // Pins LIFECYCLE-ORDERING-15.
    void aNullIdAtShutdownFailsNamingTheClassBeforeTheModuleIsShutDown() {
        VanishingIdModule module = new VanishingIdModule("x");
        KekropLifecycleHandle handle =
                KekropLifecycle.initializeInOrder(
                        List.of(module), KekropModuleRegistry.builder().build());
        module.dropId();

        assertThatThrownBy(handle::shutdown)
                .isInstanceOf(KekropLifecycleException.class)
                .hasMessageContaining(VanishingIdModule.class.getName())
                .hasMessageContaining("null from id()");
        assertThat(module.shutdownCalls).isEmpty();
    }

    @Test
    // Pins LIFECYCLE-ORDERING-15.
    void aNullIdOnARunningModulesEntryFailsNamingTheClass() {
        VanishingIdModule module = new VanishingIdModule("x");
        List<KekropRunningModules.Entry> seen = new ArrayList<>();
        KekropModule reader =
                new KekropModule() {
                    @NotNull
                    @Override
                    public String id() {
                        return "reader";
                    }

                    @Override
                    public void init(@NotNull KekropModuleRegistry registry) {
                        seen.addAll(registry.get(KekropRunningModules.class, "reader").entries());
                    }
                };
        KekropLifecycle.initializeInOrder(
                List.of(module, reader), KekropModuleRegistry.builder().build());
        assertThat(seen.getFirst().id()).isEqualTo("x");

        module.dropId();

        assertThatThrownBy(() -> seen.getFirst().id())
                .isInstanceOf(KekropLifecycleException.class)
                .hasMessageContaining(VanishingIdModule.class.getName())
                .hasMessageContaining("null from id()");
    }

    /**
     * A null the data-flow inspection cannot see through: the fail-fast tests pass it on purpose, and a literal
     * {@code null} would be reported as a violated parameter contract.
     */
    private static <T> T nothing() {
        return new java.util.concurrent.atomic.AtomicReference<T>().get();
    }

    /** Mutates through a plain {@link Collection}, so the unmodifiable-view test is not flagged as a modification. */
    private static void clearAll(@NotNull Collection<?> collection) {
        collection.clear();
    }
}
