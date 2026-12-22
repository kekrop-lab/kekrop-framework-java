package org.kekrop.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.engine.e4.EditedAlpha;
import org.kekrop.engine.handlerfailure.FailingHandleHandler;
import org.kekrop.engine.handlerfailure.FailingRunCompleteHandler;
import org.kekrop.engine.handlerfailure.HandlerFailureWrites;

/**
 * Engine-run oracle for a failing handler: the {@link RuntimeException} thrown by {@link Handler#handle} or
 * {@link Handler#runComplete} leaves a real {@link KekropEngine#run(EngineInput)} unwrapped, and the run
 * aborts before the end-of-run write-back, so the resource, build artifact and new class the handler had
 * registered are never written and the trigger class is untouched.
 */
@DisplayName("A handler failure propagates unwrapped out of run() and nothing is written back")
class KekropEngineHandlerFailureTest {

    private static final String HANDLER_SERVICE = "META-INF/services/" + Handler.class.getName();

    // Pins ENGINE-RUN-16.
    @Test
    @DisplayName("a RuntimeException from handle() leaves run() as it is and writes nothing")
    void handleFailurePropagatesUnwrappedAndWritesNothing(
            @TempDir Path root, @TempDir Path serviceDir) throws Exception {
        Path classesDir = Files.createDirectories(root.resolve("classes"));
        Path handledFile = copyCompiledClassInto(classesDir, EditedAlpha.class);
        byte[] handledBefore = Files.readAllBytes(handledFile);
        ClassLoader handlers = isolatedHandlers(serviceDir, FailingHandleHandler.class.getName());

        assertThatThrownBy(() -> new KekropEngine().run(new EngineInput(classesDir, handlers)))
                .isExactlyInstanceOf(IllegalStateException.class)
                .hasMessage(FailingHandleHandler.MESSAGE);

        assertNothingWritten(root, classesDir, handledFile, handledBefore);
    }

    // Pins ENGINE-RUN-16.
    @Test
    @DisplayName("a RuntimeException from runComplete() leaves run() as it is and writes nothing")
    void runCompleteFailurePropagatesUnwrappedAndWritesNothing(
            @TempDir Path root, @TempDir Path serviceDir) throws Exception {
        Path classesDir = Files.createDirectories(root.resolve("classes"));
        Path handledFile = copyCompiledClassInto(classesDir, EditedAlpha.class);
        byte[] handledBefore = Files.readAllBytes(handledFile);
        ClassLoader handlers =
                isolatedHandlers(serviceDir, FailingRunCompleteHandler.class.getName());

        assertThatThrownBy(() -> new KekropEngine().run(new EngineInput(classesDir, handlers)))
                .isExactlyInstanceOf(IllegalStateException.class)
                .hasMessage(FailingRunCompleteHandler.MESSAGE);

        assertNothingWritten(root, classesDir, handledFile, handledBefore);
    }

    private static void assertNothingWritten(
            @NotNull Path root,
            @NotNull Path classesDir,
            @NotNull Path handledFile,
            byte @NotNull [] handledBefore)
            throws IOException {
        assertThat(Files.readAllBytes(handledFile))
                .as("trigger class untouched")
                .isEqualTo(handledBefore);
        assertThat(classesDir.resolve(HandlerFailureWrites.RESOURCE_PATH))
                .as("registered resource")
                .doesNotExist();
        assertThat(
                        classesDir.resolve(
                                HandlerFailureWrites.CREATED_QNAME.replace('.', '/') + ".class"))
                .as("created class")
                .doesNotExist();
        assertThat(classesDir.resolveSibling("kekrop").resolve(HandlerFailureWrites.ARTIFACT_PATH))
                .as("registered build artifact")
                .doesNotExist();
        try (Stream<Path> written = Files.walk(root)) {
            assertThat(written.filter(Files::isRegularFile).toList())
                    .as("every file under the run root")
                    .containsExactly(handledFile);
        }
    }

    // --- Fixture helpers (mirror KekropEngineRegisterBuildArtifactWriteBackTest)
    // -------------------------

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
