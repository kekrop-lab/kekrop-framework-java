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
import org.kekrop.engine.log.LogWarnHandler;
import org.kekrop.engine.log.LogWarnTarget;

/**
 * The engine-run wiring oracle for {@link Context#log()}: a handler
 * running inside a REAL {@link KekropEngine#run(EngineInput)} pass observes the SAME {@link EngineLog}
 * instance the engine was constructed with ({@link KekropEngine#KekropEngine(EngineLog)}) — the seam the
 * build-time WARN ({@code TableHandler}, kekrop-database-handler) rides: a handler's
 * {@code ctx.log().warn(...)} call must land in whichever log this run injected, console by default or a
 * capturing fixture under test.
 * <p>
 * Drives a live engine pass with a <b>capturing</b> {@link EngineLog} (the {@code CapturingLog} idiom
 * from {@code KekropEngineNeighborLoadSummaryTest}/{@code HandlerChainTest} — a real fake, never a
 * Mockito mock of {@code EngineLog}) and an <b>isolated</b> handler set through a custom class loader (the
 * {@code IsolatingServiceClassLoader} idiom, same precedent) so the real test-classpath registrations
 * never leak into the chain under test.
 */
@DisplayName("a handler's ctx.log() reaches the SAME EngineLog KekropEngine was constructed with")
class KekropEngineContextLogWiringTest {

    private static final String HANDLER_SERVICE = "META-INF/services/" + Handler.class.getName();

    // Pins ENGINE-LOGGING-5.
    @Test
    @DisplayName(
            "a handler's ctx.log().warn(...) call lands in the EngineLog injected via KekropEngine(EngineLog)")
    void handlerWarnLandsInTheInjectedEngineLog(@TempDir Path classesDir, @TempDir Path serviceDir)
            throws Exception {
        // Arrange: stage the handled class and an isolated handler set carrying exactly
        // LogWarnHandler.
        copyCompiledClassInto(classesDir, LogWarnTarget.class);
        ClassLoader handlers = isolatedHandlers(serviceDir, LogWarnHandler.class.getName());
        CapturingLog log = new CapturingLog();

        // Act: one pass with the capturing log injected — the SAME instance the handler's ctx.log()
        // must
        // reach.
        new KekropEngine(log).run(new EngineInput(classesDir, handlers));

        // Assert: the handler's warn line landed in exactly this injected log, and nowhere else.
        assertThat(log.warns).containsExactly(LogWarnHandler.WARN_MESSAGE);
    }

    // --- Fixture helpers (mirror KekropEngineNeighborLoadSummaryTest)
    // ------------------------------------

    /**
     * A real (non-mock) capturing {@link EngineLog}: it records every {@code info}/{@code warn} line so a
     * test can assert which lines were emitted. Mocking is reserved for infrastructure boundaries; a sink
     * this trivial is better verified with a real fake (the same idiom as {@code HandlerChainTest}/
     * {@code KekropEngineNeighborLoadSummaryTest}).
     */
    private static final class CapturingLog implements EngineLog {
        // Symmetric recording fixture: both channels are captured so any test can assert either;
        // this test
        // asserts on `warns`, so `infos` is written but deliberately not queried.
        @SuppressWarnings("MismatchedQueryAndUpdateOfCollection")
        @NotNull
        final List<String> infos = new ArrayList<>();

        @NotNull final List<String> warns = new ArrayList<>();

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
