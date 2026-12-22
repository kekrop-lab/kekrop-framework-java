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

/** Fixtures shared by the trigger recognition tests: a capturing log, handler isolation and staging. */
final class TriggerTestSupport {

    private static final String HANDLER_SERVICE = "META-INF/services/" + Handler.class.getName();

    private TriggerTestSupport() {}

    // --- Capturing log (real fake, not a mock)
    // ------------------------------------------------------

    /**
     * A real capturing {@link EngineLog} recording every {@code info} / {@code warn} line, so a test can
     * assert on the diagnostic's emissions. Mirrors {@code HandlerChainTest.CapturingLog} — mocking a sink
     * this trivial is prohibited; a real fake is used.
     */
    static final class CapturingLog implements EngineLog {
        // Symmetric recording fixture: both channels are captured so any test can assert either;
        // this
        // test asserts on `warns`, so `infos` is written but deliberately not queried.
        @NotNull final List<String> infos = new ArrayList<>();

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

    // --- Fixture helpers
    // ----------------------------------------------------------------------------

    /**
     * A class loader that exposes NO handler providers to {@code ServiceLoader} (an empty registration
     * file), so the engine loads an empty handler chain and every annotated class hits the cheap-path
     * diagnostic site. Class loading itself still delegates to the parent, so the fixture annotation
     * types resolve against the real test classpath.
     */
    @NotNull
    static ClassLoader noHandlers(@NotNull Path serviceDir) throws IOException {
        return isolatedHandlers(serviceDir);
    }

    /**
     * Builds a class loader that exposes <b>exactly</b> the given handler FQNs to {@code ServiceLoader}
     * (one provider per line; an empty list yields an empty chain) and nothing else, isolating each
     * scenario's handler set from the registrations on the shared test classpath. Mirrors
     * {@code KekropEngineChainTest}.
     */
    @NotNull
    static ClassLoader isolatedHandlers(@NotNull Path serviceDir, @NotNull String... handlerFqns)
            throws IOException {
        Path serviceFile = serviceDir.resolve("handler-registration");
        Files.write(serviceFile, List.of(handlerFqns));
        return new IsolatingServiceClassLoader(
                TriggerTestSupport.class.getClassLoader(),
                HANDLER_SERVICE,
                serviceFile.toUri().toURL());
    }

    /**
     * Copies the already-compiled {@code .class} of {@code type} from the test classpath into
     * {@code classesDir}, preserving its package path, and returns the written file. Stages a real
     * compiled class into the engine's input folder without invoking the compiler at runtime.
     */
    @NotNull
    static Path copyCompiledClassInto(@NotNull Path classesDir, @NotNull Class<?> type)
            throws IOException {
        String resource = type.getName().replace('.', '/') + ".class";
        Path target = classesDir.resolve(resource);
        Files.createDirectories(target.getParent());
        try (InputStream in =
                TriggerTestSupport.class.getClassLoader().getResourceAsStream(resource)) {
            assertThat(in).as("compiled .class for " + type.getName()).isNotNull();
            Files.copy(in, target);
        }
        return target;
    }

    /**
     * A class loader that serves a single caller-supplied URL for one service-registration resource and
     * otherwise delegates. Class loading delegates to the parent (standard delegation), so the listed
     * handler classes and the fixture annotations resolve against the real test classpath and share the
     * engine's {@link Handler} type; only the {@code META-INF/services} lookup is overridden. Copied from
     * {@code KekropEngineChainTest} so each scenario's handler set is isolated from the shared classpath.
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
