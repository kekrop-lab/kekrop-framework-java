package org.kekrop.database.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.SchemaMode;
import org.kekrop.database.core.metadata.EntityRegistry;
import org.kekrop.database.core.metadata.KekropEntityRegistrar;
import org.kekrop.database.core.metadata.TableMeta;

// Pins DATABASE-CORE-REGISTRY-13, DATABASE-CORE-REGISTRY-14, DATABASE-CORE-REGISTRY-15.
/**
 * The multi-provider half of fix — {@link
 * KekropDatabase#invokeGeneratedRegistrarOnce(ClassLoader)}'s replacement of the earlier fixed-name
 * {@code Class.forName} lookup with {@link
 * java.util.ServiceLoader} discovery over {@link KekropEntityRegistrar}, invoking EVERY discovered
 * provider (a fixed-name lookup would run only the first one found). See
 * {@link KekropDatabaseRegistrarAbsentTest} for the genuine-zero-providers case through the real {@code
 * open(...)} path (unchanged — this module's own test classpath still registers no {@code
 * KekropEntityRegistrar} via {@code META-INF/services}) and {@link KekropDatabaseRegistrarStickyFailureTest}
 * for the sticky-failure latch mechanics seeded directly via reflection.
 *
 * <p><b>Why every test here goes through {@link KekropDatabase#invokeGeneratedRegistrarOnce(ClassLoader)}
 * directly, a package-private test seam, rather than the public {@code open(...)}.</b> A real {@code
 * META-INF/services} registration for {@link KekropEntityRegistrar} on this module's own shared test
 * classpath would leak into every OTHER test in this module that calls {@code open(...)} in the same JVM
 * (surefire runs a module's test classes in one JVM by default) — breaking {@link
 * KekropDatabaseRegistrarAbsentTest}'s own zero-providers premise on that same classpath. Each test below
 * instead builds a purpose-built {@link ClassLoader} (precedent: {@code DialectResolverTest}'s {@code
 * SingleServiceClassLoader}) serving a test-scoped, {@code @TempDir}-backed {@code META-INF/services}
 * resource, so the real {@link java.util.ServiceLoader} discovery/instantiation/ordering contract is
 * genuinely exercised without touching the shared classpath. The seam's own once-per-JVM latch is the
 * exact mechanism {@code open(...)} calls first, unconditionally, before schema reconciliation — invoking
 * it directly isolates that mechanism precisely, the same discipline {@code
 * KekropDatabaseRegistrarStickyFailureTest} already applies to the sticky-failure half.
 *
 * <p>Every test resets {@link KekropDatabase#resetRegistrarLatch} before and after — the latch is
 * static, process-wide state shared with every other test class in this module. {@link EntityRegistry}
 * is cleared once this whole test class has run, by {@link org.kekrop.database.core.metadata.EntityRegistryResetExtension},
 * auto-registered module-wide via JUnit 5 extension autodetection ({@code
 * junit-platform.properties}) rather than an opt-in per-class annotation — every probe entity/provider
 * class below is unique to this file and never reused within it, but leaving them registered would
 * still leak into whichever test class the JVM happens to run next.
 */
class KekropDatabaseRegistrarDiscoveryTest {

    private static final TableMeta PROBE_META =
            new TableMeta("probe", SchemaMode.MANAGED, List.of(), List.of());

    @BeforeEach
    void resetLatchBefore() {
        KekropDatabase.resetRegistrarLatch();
    }

    @AfterEach
    void resetLatchAfter() {
        KekropDatabase.resetRegistrarLatch();
    }

    // ------------------------------------------------------------------------------------------------
    // Group 1: two providers on the classpath, both invoked (a fixed-name lookup would run only the
    // first).
    // ------------------------------------------------------------------------------------------------

    private static final class DiscoveryEntityA implements KekropEntity {}

    private static final class DiscoveryEntityB implements KekropEntity {}

    public static final class DiscoveryProviderA implements KekropEntityRegistrar {
        @Override
        public void registerAll() {
            EntityRegistry.register(DiscoveryEntityA.class, PROBE_META);
        }
    }

    public static final class DiscoveryProviderB implements KekropEntityRegistrar {
        @Override
        public void registerAll() {
            EntityRegistry.register(DiscoveryEntityB.class, PROBE_META);
        }
    }

    @Test
    @DisplayName(
            "two KekropEntityRegistrar providers on the classpath are BOTH invoked, "
                    + "not only the first one found")
    void twoProvidersOnTheClasspathAreBothInvoked(@TempDir Path tempDir) throws IOException {
        ClassLoader loader =
                providerClassLoader(
                        tempDir,
                        List.of(
                                DiscoveryProviderA.class.getName(),
                                DiscoveryProviderB.class.getName()));

        assertThatCode(() -> KekropDatabase.invokeGeneratedRegistrarOnce(loader))
                .doesNotThrowAnyException();

        assertThat(EntityRegistry.metaOf(DiscoveryEntityA.class)).isSameAs(PROBE_META);
        assertThat(EntityRegistry.metaOf(DiscoveryEntityB.class)).isSameAs(PROBE_META);
    }

    // ------------------------------------------------------------------------------------------------
    // Group 2: a single provider still works unchanged.
    // ------------------------------------------------------------------------------------------------

    private static final class SoloEntity implements KekropEntity {}

    public static final class SoloProvider implements KekropEntityRegistrar {
        @Override
        public void registerAll() {
            EntityRegistry.register(SoloEntity.class, PROBE_META);
        }
    }

    @Test
    @DisplayName("a single KekropEntityRegistrar provider still registers its entities unchanged")
    void aSingleProviderStillWorksUnchanged(@TempDir Path tempDir) throws IOException {
        ClassLoader loader = providerClassLoader(tempDir, List.of(SoloProvider.class.getName()));

        assertThatCode(() -> KekropDatabase.invokeGeneratedRegistrarOnce(loader))
                .doesNotThrowAnyException();

        assertThat(EntityRegistry.metaOf(SoloEntity.class)).isSameAs(PROBE_META);
    }

    // ------------------------------------------------------------------------------------------------
    // Group 3: zero providers is a legitimate configuration — no failure, and the WARNING naming
    // the
    // likely cause is directly assertable (precedent: SchemaReconciler#orphanColumnsWarning/
    // #orphanTablesWarning — the "no failure" half is KekropDatabaseRegistrarAbsentTest's own job
    // on
    // the real open(...) path; this test covers only the warning text itself, without intercepting
    // the log).
    // ------------------------------------------------------------------------------------------------

    @Test
    @DisplayName(
            "zeroProvidersWarning() names the likely cause (no @Table entities on this classpath, "
                    + "or the kekrop build did not run over them)")
    void zeroProvidersWarningNamesTheLikelyCause() {
        String warning = KekropDatabase.zeroProvidersWarning();

        assertThat(warning)
                .contains("KekropEntityRegistrar")
                .contains("ServiceLoader")
                .containsIgnoringCase("raw-lane-only");
    }

    // ------------------------------------------------------------------------------------------------
    // Group 4: one of two providers throws — sticky failure, and every later attempt re-throws the
    // same wrapped cause.
    // ------------------------------------------------------------------------------------------------

    private static final class PartialSuccessEntity implements KekropEntity {}

    public static final class PartialSuccessProvider implements KekropEntityRegistrar {
        @Override
        public void registerAll() {
            EntityRegistry.register(PartialSuccessEntity.class, PROBE_META);
        }
    }

    public static final class ThrowingProvider implements KekropEntityRegistrar {
        @Override
        public void registerAll() {
            throw new IllegalStateException("boom (injected)");
        }
    }

    @Test
    @DisplayName(
            "one of two providers throwing fails the whole batch stickily — the first attempt "
                    + "propagates the thrown RuntimeException unwrapped, leaving the earlier provider's "
                    + "registration in place, and every later attempt re-throws an addressed "
                    + "KekropDatabaseException pointing at that same original cause")
    void oneOfTwoProvidersThrowingIsStickyAcrossFurtherAttempts(@TempDir Path tempDir)
            throws IOException {
        ClassLoader loader =
                providerClassLoader(
                        tempDir,
                        List.of(
                                PartialSuccessProvider.class.getName(),
                                ThrowingProvider.class.getName()));

        assertThatThrownBy(() -> KekropDatabase.invokeGeneratedRegistrarOnce(loader))
                .as("the first attempt must propagate the thrown RuntimeException unwrapped")
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("boom");

        // Partial registration: the earlier provider in discovery order already ran before the
        // second
        // one threw — EntityRegistry is left with that registration, which is precisely why the
        // failure below must be sticky rather than silently retried.
        assertThat(EntityRegistry.metaOf(PartialSuccessEntity.class)).isSameAs(PROBE_META);

        assertThatThrownBy(() -> KekropDatabase.invokeGeneratedRegistrarOnce(loader))
                .as(
                        "a further attempt must be addressed and reference the original cause, never be "
                                + "silently retried against the now-partially-populated EntityRegistry")
                .isInstanceOf(KekropDatabaseException.class)
                .hasCauseInstanceOf(IllegalStateException.class)
                .cause()
                .hasMessageContaining("boom");
    }

    // ------------------------------------------------------------------------------------------------
    // Group 5: the once-per-JVM latch still holds across two invocations with two providers —
    // nobody
    // is registered twice.
    // ------------------------------------------------------------------------------------------------

    private static final class LatchEntityX implements KekropEntity {}

    private static final class LatchEntityY implements KekropEntity {}

    public static final class LatchProviderX implements KekropEntityRegistrar {
        static final AtomicInteger INVOCATIONS = new AtomicInteger();

        @Override
        public void registerAll() {
            INVOCATIONS.incrementAndGet();
            EntityRegistry.register(LatchEntityX.class, PROBE_META);
        }
    }

    public static final class LatchProviderY implements KekropEntityRegistrar {
        static final AtomicInteger INVOCATIONS = new AtomicInteger();

        @Override
        public void registerAll() {
            INVOCATIONS.incrementAndGet();
            EntityRegistry.register(LatchEntityY.class, PROBE_META);
        }
    }

    @Test
    @DisplayName(
            "the once-per-JVM latch holds across two invocations with two providers — nobody is "
                    + "registered twice, and neither provider's registerAll() runs a second time")
    void theOncePerJvmLatchHoldsAcrossTwoInvocationsWithTwoProviders(@TempDir Path tempDir)
            throws IOException {
        ClassLoader loader =
                providerClassLoader(
                        tempDir,
                        List.of(LatchProviderX.class.getName(), LatchProviderY.class.getName()));

        assertThatCode(() -> KekropDatabase.invokeGeneratedRegistrarOnce(loader))
                .doesNotThrowAnyException();
        assertThatCode(() -> KekropDatabase.invokeGeneratedRegistrarOnce(loader))
                .as(
                        "the second invocation must be a latched no-op — a real second registration attempt "
                                + "would fail EntityRegistry's own duplicate-registration guard")
                .doesNotThrowAnyException();

        assertThat(LatchProviderX.INVOCATIONS)
                .as("provider X's registerAll() must run exactly once")
                .hasValue(1);
        assertThat(LatchProviderY.INVOCATIONS)
                .as("provider Y's registerAll() must run exactly once")
                .hasValue(1);
        assertThat(EntityRegistry.metaOf(LatchEntityX.class)).isSameAs(PROBE_META);
        assertThat(EntityRegistry.metaOf(LatchEntityY.class)).isSameAs(PROBE_META);
    }

    // ------------------------------------------------------------------------------------------------
    // Group 5 (extra, carried over): the once-per-JVM latch is a synchronized COMPLETION barrier
    // under
    // genuine concurrent contention, not merely a sequential no-op on the second call — moved here
    // from
    // the handler module's own (now-retired) KekropDatabaseRegistrarDiscoveryTest, whose entire
    // premise
    // (a fixture at the old fixed qName) no longer exists once discovery moved to ServiceLoader.
    // This
    // preserves that adversarial coverage rather than silently dropping it.
    // ------------------------------------------------------------------------------------------------

    private static final class RaceEntityZ implements KekropEntity {}

    public static final class RaceProviderZ implements KekropEntityRegistrar {
        static final AtomicInteger INVOCATIONS = new AtomicInteger();

        @Override
        public void registerAll() {
            INVOCATIONS.incrementAndGet();
            EntityRegistry.register(RaceEntityZ.class, PROBE_META);
        }
    }

    @Test
    @DisplayName(
            "under concurrent racing callers, invokeGeneratedRegistrarOnce(loader) still invokes the "
                    + "provider's registerAll() EXACTLY once total — the once-per-JVM latch is a synchronized "
                    + "COMPLETION barrier, not merely a CAS 'decision' flag a race could slip past before the "
                    + "first invocation actually finishes")
    void invokeGeneratedRegistrarOnceUnderConcurrentRaceInvokesProviderExactlyOnce(
            @TempDir Path tempDir) throws IOException, InterruptedException {
        ClassLoader loader = providerClassLoader(tempDir, List.of(RaceProviderZ.class.getName()));

        int threadCount = 8;
        // ExecutorService is AutoCloseable since Java 19; try-with-resources still starts all
        // threadCount worker threads up front and races them via the ready/start latches below —
        // close() only changes how the pool is torn down AFTER every future has already completed
        // (awaited via future.get() below), never how the submitted tasks are scheduled, so the
        // race
        // this test asserts is unaffected by the switch away from a manual shutdownNow() in
        // finally.
        try (ExecutorService pool = Executors.newFixedThreadPool(threadCount)) {
            CountDownLatch ready = new CountDownLatch(threadCount);
            CountDownLatch start = new CountDownLatch(1);
            List<Future<?>> futures = new ArrayList<>();
            for (int i = 0; i < threadCount; i++) {
                futures.add(
                        pool.submit(() -> {
                            ready.countDown();
                            try {
                                start.await();
                            } catch (InterruptedException e) {
                                Thread.currentThread().interrupt();
                                return;
                            }
                            KekropDatabase.invokeGeneratedRegistrarOnce(loader);
                        }));
            }
            // Release every racing thread at (as close to) the same instant, maximizing the chance
            // that
            // more than one observes the latch still false at invokeGeneratedRegistrarOnce()'s
            // entry.
            ready.await();
            start.countDown();

            for (Future<?> future : futures) {
                assertThatCode(future::get).doesNotThrowAnyException();
            }
        }

        assertThat(RaceProviderZ.INVOCATIONS)
                .as(
                        "EXACTLY one of the "
                                + threadCount
                                + " concurrently racing invocations may ever "
                                + "trigger registerAll() — a double invocation would itself blow up on "
                                + "EntityRegistry's own duplicate-registration guard")
                .hasValue(1);
        assertThat(EntityRegistry.metaOf(RaceEntityZ.class)).isSameAs(PROBE_META);
    }

    // ------------------------------------------------------------------------------------------------
    // Shared plumbing: a purpose-built ClassLoader serving a test-scoped META-INF/services
    // resource.
    // ------------------------------------------------------------------------------------------------

    /**
     * Builds a real {@code META-INF/services/org.kekrop.database.core.metadata.KekropEntityRegistrar}
     * provider-configuration file listing {@code providerClassNames} (one per line, real {@link
     * java.util.ServiceLoader} format — preserving discovery order for a single provider-configuration
     * file/URL) under {@code tempDir}, and wraps it in a {@link SingleServiceClassLoader} that serves
     * only that one resource lookup, delegating every other lookup — including loading the listed
     * provider classes themselves, via standard {@link ClassLoader} parent delegation — to this test
     * class's own class loader.
     */
    @NotNull
    private static ClassLoader providerClassLoader(
            @NotNull Path tempDir, @NotNull List<@NotNull String> providerClassNames)
            throws IOException {
        Path serviceFile = tempDir.resolve("kekrop-entity-registrar-provider-registration");
        Files.write(serviceFile, providerClassNames);
        URL serviceUrl = serviceFile.toUri().toURL();
        return new SingleServiceClassLoader(
                KekropDatabaseRegistrarDiscoveryTest.class.getClassLoader(),
                "META-INF/services/" + KekropEntityRegistrar.class.getName(),
                serviceUrl);
    }

    /**
     * A class loader that serves a single, caller-supplied URL for one service-registration resource
     * name and otherwise delegates. Class loading itself delegates to the parent (standard delegation),
     * so a listed provider class resolves against the real test classpath; only the {@code
     * META-INF/services} lookup is overridden — this isolates the test-scoped registration from this
     * module's shared test classpath (precedent: {@code DialectResolverTest}'s own {@code
     * SingleServiceClassLoader}, itself precedented by {@code kekrop-engine}'s {@code
     * HandlerLoaderTest.SingleServiceClassLoader}).
     */
    private static final class SingleServiceClassLoader extends ClassLoader {
        private final @NotNull String serviceResourceName;
        private final @NotNull URL serviceUrl;

        SingleServiceClassLoader(
                @NotNull ClassLoader parent,
                @NotNull String serviceResourceName,
                @NotNull URL serviceUrl) {
            super(parent);
            this.serviceResourceName = serviceResourceName;
            this.serviceUrl = serviceUrl;
        }

        @Override
        public Enumeration<URL> getResources(String name) throws IOException {
            if (serviceResourceName.equals(name)) {
                return Collections.enumeration(Collections.singletonList(serviceUrl));
            }
            return super.getResources(name);
        }
    }
}
