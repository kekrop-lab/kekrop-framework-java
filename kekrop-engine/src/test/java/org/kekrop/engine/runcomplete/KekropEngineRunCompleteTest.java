package org.kekrop.engine.runcomplete;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.engine.Context;
import org.kekrop.engine.EngineInput;
import org.kekrop.engine.Handler;
import org.kekrop.engine.KekropEngine;

/**
 * The end-to-end oracle for {@link Handler#runComplete(Context)}: the
 * run-complete phase fires exactly once per loaded handler, whether or not it matched any class this run,
 * in chain order, before write-back — and shares that SAME write-back with everything else in the run.
 * Every scenario here uses an EMPTY {@code classesDir} (no {@code .class} file at all), so the single
 * per-class pass matches nothing and {@link Handler#handle(Context)} is never reached on any handler —
 * proving {@code runComplete} does not depend on a per-class dispatch ever having happened.
 */
@DisplayName("Handler#runComplete(Context): a whole-run completion signal")
class KekropEngineRunCompleteTest {

    private static final String HANDLER_SERVICE = "META-INF/services/" + Handler.class.getName();

    // Pins ENGINE-RUNCOMPLETE-3.
    // Pins FRAMEWORK-ORDERING-13
    @Test
    @DisplayName(
            "runComplete fires, in chain (after()) order, for every loaded handler — even one that "
                    + "matched zero classes this run")
    void runCompleteFiresInChainOrderForEveryHandler(
            @TempDir Path classesDir, @TempDir Path serviceDir) throws Exception {
        RunCompleteOrderRecorder.reset();
        ClassLoader handlers =
                isolatedHandlers(
                        serviceDir,
                        // Registered in REVERSE chain order on purpose: SecondOrderHandler's own
                        // after(FeatureA)
                        // must still place it after FirstOrderHandler regardless of
                        // ServiceLoader/registration order.
                        SecondOrderHandler.class.getName(),
                        FirstOrderHandler.class.getName());

        new KekropEngine().run(new EngineInput(classesDir, handlers));

        assertThat(RunCompleteOrderRecorder.calls()).containsExactly("first", "second");
    }

    // Pins ENGINE-RUNCOMPLETE-4.
    @Test
    @DisplayName(
            "registerResource/createClass called from runComplete are materialized at the ordinary "
                    + "end-of-run write-back point")
    void registerResourceAndCreateClassFromRunCompleteAreWrittenBack(
            @TempDir Path classesDir, @TempDir Path serviceDir) throws Exception {
        ClassLoader handlers =
                isolatedHandlers(serviceDir, RunCompleteWritesHandler.class.getName());

        new KekropEngine().run(new EngineInput(classesDir, handlers));

        Path resourceFile = classesDir.resolve(RunCompleteWritesHandler.RESOURCE_PATH);
        assertThat(Files.exists(resourceFile))
                .as("resource registered from runComplete written to disk")
                .isTrue();
        assertThat(Files.readAllBytes(resourceFile)).isEqualTo(RunCompleteWritesHandler.CONTENT);

        Path generatedFile =
                classesDir.resolve("org/kekrop/engine/runcomplete/RunCompleteGenerated.class");
        assertThat(Files.exists(generatedFile))
                .as("class created from runComplete written to disk")
                .isTrue();
    }

    // Pins ENGINE-RUNCOMPLETE-5.
    @Test
    @DisplayName(
            "Context#currentClass()/editClass() are unavailable from runComplete — the call fails "
                    + "fast instead of silently returning a stale class")
    void currentClassFromRunCompleteFailsFast(@TempDir Path classesDir, @TempDir Path serviceDir)
            throws Exception {
        ClassLoader handlers =
                isolatedHandlers(serviceDir, RunCompleteCurrentClassHandler.class.getName());

        assertThatThrownBy(() -> new KekropEngine().run(new EngineInput(classesDir, handlers)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("runComplete");
    }

    // --- Fixture helpers (mirror KekropEngineRegisterResourceWriteBackTest /
    // KekropEngineNewClassWriteBackTest) ---

    @NotNull
    private ClassLoader isolatedHandlers(@NotNull Path serviceDir, @NotNull String... handlerFqns)
            throws IOException {
        Path serviceFile = serviceDir.resolve("handler-registration");
        Files.write(serviceFile, List.of(handlerFqns));
        return new IsolatingServiceClassLoader(
                getClass().getClassLoader(), HANDLER_SERVICE, serviceFile.toUri().toURL());
    }

    /**
     * A class loader that serves a single caller-supplied URL for one service-registration resource and
     * otherwise delegates (class loading delegates to the parent), so the listed handler(s) resolve against
     * the real test classpath while only the {@code META-INF/services} lookup is overridden.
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
