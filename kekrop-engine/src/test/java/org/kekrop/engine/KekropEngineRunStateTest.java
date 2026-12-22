package org.kekrop.engine;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.engine.runstate.RunStateHandlerA;
import org.kekrop.engine.runstate.RunStateHandlerB;
import org.kekrop.engine.runstate.RunStateRecorder;
import org.kekrop.engine.runstate.RunStateTarget;

/**
 * Engine-run oracle for {@link Context#runState}: two handlers of one real
 * {@link KekropEngine#run(EngineInput)} pass, and their {@code runComplete} calls, see the same run-scoped
 * object; a second run sees a different one. Handler sets are isolated through a custom class loader (the
 * {@code KekropEngineContextLogWiringTest} idiom).
 */
@DisplayName("Context#runState is shared across handlers and runComplete of one run only")
class KekropEngineRunStateTest {

    private static final String HANDLER_SERVICE = "META-INF/services/" + Handler.class.getName();

    // Pins ENGINE-RUNSTATE-2.
    @Test
    @DisplayName("two handlers and both runComplete calls of one run see the same instance")
    void sameInstanceAcrossHandlersAndRunComplete(
            @TempDir Path classesDir, @TempDir Path serviceDir) throws Exception {
        RunStateRecorder.reset();

        runOnce(classesDir, serviceDir);

        Map<String, Object> seen = RunStateRecorder.seen();
        assertThat(seen).containsOnlyKeys("handleA", "handleB", "completeA", "completeB");
        Object shared = seen.get("handleA");
        assertThat(shared).isNotNull();
        assertThat(seen.values()).allSatisfy(v -> assertThat(v).isSameAs(shared));
    }

    // Pins ENGINE-RUNSTATE-3.
    @Test
    @DisplayName("a second run gets a fresh instance, never the first run's")
    void secondRunGetsFreshInstance(
            @TempDir Path firstDir, @TempDir Path secondDir, @TempDir Path serviceDir)
            throws Exception {
        RunStateRecorder.reset();
        runOnce(firstDir, serviceDir);
        Object firstRun = RunStateRecorder.seen().get("completeA");

        RunStateRecorder.reset();
        runOnce(secondDir, serviceDir);
        Object secondRun = RunStateRecorder.seen().get("completeA");

        assertThat(firstRun).isNotNull();
        assertThat(secondRun).isNotNull().isNotSameAs(firstRun);
    }

    private void runOnce(@NotNull Path classesDir, @NotNull Path serviceDir) throws IOException {
        copyCompiledClassInto(classesDir, RunStateTarget.class);
        ClassLoader handlers =
                isolatedHandlers(
                        serviceDir,
                        RunStateHandlerA.class.getName(),
                        RunStateHandlerB.class.getName());
        new KekropEngine().run(new EngineInput(classesDir, handlers));
    }

    // --- Fixture helpers (mirror KekropEngineContextLogWiringTest)
    // ---------------------------------------

    @NotNull
    private ClassLoader isolatedHandlers(@NotNull Path serviceDir, @NotNull String... handlerFqns)
            throws IOException {
        Path serviceFile = serviceDir.resolve("handler-registration");
        Files.write(serviceFile, List.of(handlerFqns));
        return new IsolatingServiceClassLoader(
                getClass().getClassLoader(), HANDLER_SERVICE, serviceFile.toUri().toURL());
    }

    private void copyCompiledClassInto(@NotNull Path classesDir, @NotNull Class<?> type)
            throws IOException {
        String resource = type.getName().replace('.', '/') + ".class";
        Path target = classesDir.resolve(resource);
        Files.createDirectories(target.getParent());
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(resource)) {
            assertThat(in).as("compiled .class for " + type.getName()).isNotNull();
            Files.copy(in, target);
        }
    }

    /** Serves one caller-supplied URL for the handler service resource and delegates everything else. */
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
