package org.kekrop.engine;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.bytecode.testing.BytecodeAssertions;
import org.kekrop.engine.e4.AddAlphaHandler;
import org.kekrop.engine.srcfile.SourceLineTarget;

/**
 * End-to-end oracle for BYTECODE-GAPS-2: a class re-emitted by a real handler pass (here
 * {@link AddAlphaHandler}, which adds a method, so the class is written with its original bytes and the
 * existing method body is copied verbatim as an opaque body) keeps its {@code SourceFile}, so a stack trace
 * through that body reads {@code SourceLineTarget.java:<line>} and not {@code (Unknown Source)}. Driven through
 * a real {@link KekropEngine} run over the compiled fixture.
 */
@DisplayName("a class written back by the engine keeps its source file name in stack traces")
class KekropEngineSourceFileWriteBackTest {

    private static final String HANDLER_SERVICE = "META-INF/services/" + Handler.class.getName();
    private static final String SOURCE_FILE = "SourceLineTarget.java";
    private static final Path FIXTURE_SOURCE =
            Path.of("src/test/java/org/kekrop/engine/srcfile/SourceLineTarget.java");

    // BYTECODE-GAPS-2
    @Test
    @DisplayName("the frame of an opaque body in a written-back class reads <Source>.java:<line>")
    void stackTraceThroughAnOpaqueBodyReadsSourceFileAndLine(
            @TempDir Path classesDir, @TempDir Path serviceDir) throws Exception {
        Path targetFile = copyCompiledClassInto(classesDir, SourceLineTarget.class);
        ClassLoader handlers = isolatedHandlers(serviceDir, AddAlphaHandler.class.getName());
        int expectedLine = markedThrowLine();

        new KekropEngine().run(new EngineInput(classesDir, handlers));

        BytecodeAssertions.assertValid(Files.readAllBytes(targetFile));
        StackTraceElement frame = boomFrame(classesDir);
        assertThat(frame.toString())
                .as("the frame of the copied body must name its source file and line")
                .contains(SOURCE_FILE + ":" + expectedLine);
        assertThat(frame.getFileName()).isEqualTo(SOURCE_FILE);
        assertThat(frame.getLineNumber()).isEqualTo(expectedLine);
    }

    @NotNull
    private static StackTraceElement boomFrame(@NotNull Path classesDir) throws Exception {
        try (URLClassLoader loader =
                new URLClassLoader(
                        new URL[] {classesDir.toUri().toURL()},
                        ClassLoader.getPlatformClassLoader())) {
            Class<?> woven = Class.forName(SourceLineTarget.class.getName(), true, loader);
            Object instance = woven.getDeclaredConstructor().newInstance();

            Throwable thrown = null;
            try {
                woven.getMethod("boom").invoke(instance);
            } catch (InvocationTargetException e) {
                thrown = e.getCause();
            }

            assertThat(thrown).isInstanceOf(IllegalStateException.class);
            // The assertion above proves the exception is non-null; state it for the null-flow
            // analysis too.
            List<StackTraceElement> frames =
                    List.of(Objects.requireNonNull(thrown).getStackTrace());
            return frames.stream()
                    .filter(f -> f.getClassName().equals(SourceLineTarget.class.getName()))
                    .filter(f -> f.getMethodName().equals("boom"))
                    .findFirst()
                    .orElseThrow(() -> new AssertionError("no boom frame in " + frames));
        }
    }

    private static int markedThrowLine() throws IOException {
        List<String> lines = Files.readAllLines(FIXTURE_SOURCE);
        for (int i = 0; i < lines.size(); i++) {
            if (lines.get(i).contains("// THROW-LINE")) {
                return i + 1;
            }
        }
        throw new AssertionError("no THROW-LINE marker in " + FIXTURE_SOURCE);
    }

    @NotNull
    private ClassLoader isolatedHandlers(@NotNull Path serviceDir, @NotNull String... handlerFqns)
            throws IOException {
        Path serviceFile = serviceDir.resolve("handler-registration");
        Files.write(serviceFile, List.of(handlerFqns));
        URL serviceUrl = serviceFile.toUri().toURL();
        return new ClassLoader(getClass().getClassLoader()) {
            @Override
            public Enumeration<URL> getResources(String name) throws IOException {
                if (HANDLER_SERVICE.equals(name)) {
                    return Collections.enumeration(Collections.singletonList(serviceUrl));
                }
                return super.getResources(name);
            }
        };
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
}
