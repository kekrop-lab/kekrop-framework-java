package org.kekrop.engine;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.engine.e4.AddAlphaHandler;
import org.kekrop.engine.e4.EditedAlpha;
import org.kekrop.engine.e5.EditNeighborHandler;
import org.kekrop.engine.e5.Outer;

/**
 * The run-level oracle for the additive <b>neighbor-load summary</b> line {@link KekropEngine} emits
 * through {@link EngineLog}: a per-run {@code "stitched N neighbor(s)"} line reporting how many neighbors
 * were loaded on demand during the pass, where {@code N} is {@link ClassWorld#neighborsLoaded()}.
 * <p>
 * The line is additive — it sits beside the existing {@code "pass complete: ..."} line, not a rewrite — and
 * is emitted <b>only when {@code N > 0}</b> (the common, no-neighbor path
 * stays quiet). This test drives a live {@link KekropEngine#run(EngineInput)} with a <b>capturing</b>
 * {@link EngineLog} (the {@code CapturingLog} idiom from {@code HandlerChainTest} — a real fake, never a
 * Mockito mock of {@code EngineLog}) and asserts:
 * <ul>
 *   <li><b>Loaded &rarr; reported.</b> A run in which a handler reaches one neighbor emits exactly
 *       {@code "stitched 1 neighbor(s)"}.</li>
 *   <li><b>None loaded &rarr; suppressed.</b> A run whose handler edits only the handled class (no neighbor
 *       reach) emits <b>no</b> {@code stitched} line at all.</li>
 * </ul>
 * Each scenario supplies an <b>isolated</b> handler set through a custom class loader (the
 * {@code IsolatingServiceClassLoader} idiom) so the real test-classpath registrations never leak into the
 * chain under test.
 * <p>
 * The loaded-&rarr;reported case asserts that the {@code stitched} summary line is emitted.
 */
@DisplayName("KekropEngine.run reports 'stitched N neighbor(s)' only when neighbors were loaded")
class KekropEngineNeighborLoadSummaryTest {

    private static final String HANDLER_SERVICE = "META-INF/services/" + Handler.class.getName();

    // --- neighbors loaded -> the summary carries the line with the right N
    // ----------------------------

    // Pins ENGINE-LOGGING-7.
    @Test
    @DisplayName("a run that loads one neighbor reports 'stitched 1 neighbor(s)' in the summary")
    void runLoadingOneNeighborReportsStitchedCount(
            @TempDir Path classesDir, @TempDir Path serviceDir) throws Exception {
        // Arrange: stage the handled class (@FeatureA) and the neighbor it reaches; load a single
        // handler
        // that reaches exactly one neighbor (Outer$Inner) via editNeighbor.
        copyCompiledClassInto(classesDir, EditedAlpha.class);
        copyCompiledClassInto(classesDir, Outer.Inner.class);
        ClassLoader handlers = isolatedHandlers(serviceDir, EditNeighborHandler.class.getName());
        CapturingLog log = new CapturingLog();

        // Act: one pass with the capturing log injected.
        new KekropEngine(log).run(new EngineInput(classesDir, handlers));

        // Assert: exactly one neighbor was loaded, so the additive summary line reports N == 1.
        assertThat(log.infos).contains("stitched 1 neighbor(s)");
    }

    // --- no neighbor loaded -> the line is suppressed (N == 0)
    // -----------------------------------------

    // Pins ENGINE-LOGGING-7.
    @Test
    @DisplayName("a run that loads no neighbor emits no 'stitched' line at all")
    void runLoadingNoNeighborEmitsNoStitchedLine(@TempDir Path classesDir, @TempDir Path serviceDir)
            throws Exception {
        // Arrange: a handled class edited via editClass() only — the handler never reaches a
        // neighbor.
        copyCompiledClassInto(classesDir, EditedAlpha.class);
        ClassLoader handlers = isolatedHandlers(serviceDir, AddAlphaHandler.class.getName());
        CapturingLog log = new CapturingLog();

        // Act.
        new KekropEngine(log).run(new EngineInput(classesDir, handlers));

        // Assert: the common, no-neighbor path stays quiet — no 'stitched' line is emitted.
        assertThat(log.infos).noneSatisfy(line -> assertThat(line).startsWith("stitched"));
    }

    // --- Fixture helpers (mirror KekropEngineNeighborWriteBackTest + the HandlerChainTest
    // CapturingLog)

    /**
     * A real (non-mock) capturing {@link EngineLog}: it records every {@code info} / {@code warn} line so a
     * test can assert which summary lines were emitted. Mocking is reserved for infrastructure boundaries; a
     * sink this trivial is better verified with a real fake (the same idiom as {@code HandlerChainTest}).
     */
    private static final class CapturingLog implements EngineLog {
        @NotNull final List<String> infos = new ArrayList<>();

        // Symmetric recording fixture: both channels are captured so any test can assert either;
        // this
        // test asserts on `infos`, so `warns` is written but deliberately not queried.
        @SuppressWarnings("MismatchedQueryAndUpdateOfCollection")
        @NotNull
        final List<String> warns = new ArrayList<>();

        @Override
        public void info(@NotNull String message) {
            infos.add(message);
        }

        @Override
        public void warn(@NotNull String message) {
            warns.add(message);
        }
    }

    @NotNull
    private ClassLoader isolatedHandlers(@NotNull Path serviceDir, @NotNull String... handlerFqns)
            throws IOException {
        Path serviceFile = serviceDir.resolve("handler-registration");
        Files.write(serviceFile, List.of(handlerFqns));
        return new IsolatingServiceClassLoader(
                getClass().getClassLoader(), HANDLER_SERVICE, serviceFile.toUri().toURL());
    }

    @NotNull
    private Path copyCompiledClassInto(@NotNull Path classesDir, @NotNull Class<?> type)
            throws IOException {
        String resource = type.getName().replace('.', '/') + ".class";
        Path target = classesDir.resolve(resource);
        Files.createDirectories(target.getParent());
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(resource)) {
            assertThat(in).as("compiled .class for " + type.getName()).isNotNull();
            Files.copy(in, target);
        }
        return target;
    }

    /**
     * A class loader that serves a single caller-supplied URL for one service-registration resource and
     * otherwise delegates (class loading delegates to the parent), so the listed handler resolves against the
     * real test classpath while only the {@code META-INF/services} lookup is overridden.
     */
    private static final class IsolatingServiceClassLoader extends ClassLoader {
        @NotNull private final String serviceResourceName;
        @NotNull private final URL serviceUrl;

        IsolatingServiceClassLoader(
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
