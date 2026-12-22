package org.kekrop.bytecode;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.bytecode.testing.BytecodeAssertions;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.modifier.KekropModifier;

/**
 * Specification for the modifiers of a nested class written back with its original bytes: they live in
 * the {@code InnerClasses} self entry, of which a class header can restate only a part.
 */
class NestedClassModifiersWriteBackTest {

    private static final String SOURCE =
            """
            public class Outer {
                public interface Face {}
                public @interface Mark {}
                public record Point(int x) {}
                public static class Stat {}
                private class Hidden {}
                protected class Shielded {}
                private static class Sealed {}
            }
            """;

    private final BytecodeMapper mapper = new BytecodeMapper();

    @TempDir Path root;

    private Path compiled;

    @BeforeEach
    void compileTheNest() throws IOException {
        compiled = root.resolve("compiled");
        JavacFixtures.compile(compiled, Map.of("Outer", SOURCE));
    }

    // BYTECODE-NESTING-5
    @TestFactory
    Stream<DynamicTest> rewrittenNestedClass_answersModifiersAndKindAsTheOriginal() {
        return Stream.of("Face", "Mark", "Point", "Stat", "Hidden", "Shielded", "Sealed")
                .map(simple ->
                        DynamicTest.dynamicTest(
                                simple,
                                () -> {
                                    String name = "com.example.Outer$" + simple;
                                    Path written = rewrite(name, read(name));

                                    assertThat(answers(written, name))
                                            .isEqualTo(answers(compiled, name));
                                }));
    }

    // BYTECODE-NESTING-5
    @Test
    void rewrittenNestedInterface_canStillBeProxied() throws Exception {
        String name = "com.example.Outer$Face";
        Path written = rewrite(name, read(name));

        try (URLClassLoader loader = loader(written)) {
            Class<?> face = loader.loadClass(name);

            Object proxy =
                    Proxy.newProxyInstance(
                            loader, new Class<?>[] {face}, InvocationHandler::invokeDefault);

            assertThat(face.isInstance(proxy)).isTrue();
        }
    }

    // BYTECODE-NESTING-5
    @Test
    void finalAddedToAPrivateStaticMember_isLaidOverItsOriginalModifiers() throws Exception {
        String name = "com.example.Outer$Sealed";

        Path written =
                rewrite(
                        name,
                        read(name).createBuilder().withModifier(KekropModifier.FINAL).build());

        assertThat(answers(written, name))
                .isEqualTo(new Answers(Modifier.PRIVATE | Modifier.STATIC | Modifier.FINAL, false));
    }

    private record Answers(int modifiers, boolean isInterface) {}

    private KekropClass<?> read(String name) throws IOException {
        return mapper.read(Files.readAllBytes(JavacFixtures.classFile(compiled, name)));
    }

    private static Answers answers(Path dir, String name) throws Exception {
        try (URLClassLoader loader = loader(dir)) {
            Class<?> type = loader.loadClass(name);
            return new Answers(type.getModifiers(), type.isInterface());
        }
    }

    /** A copy of the compiled directory with {@code model} written over the named class. */
    @NotNull
    private Path rewrite(@NotNull String name, @NotNull KekropClass<?> model) throws IOException {
        Path target = Files.createTempDirectory(root, "written");
        try (Stream<Path> files = Files.walk(compiled)) {
            for (Path file : files.filter(Files::isRegularFile).toList()) {
                Path copy = target.resolve(compiled.relativize(file).toString());
                Files.createDirectories(copy.getParent());
                Files.copy(file, copy);
            }
        }
        byte[] original = Files.readAllBytes(JavacFixtures.classFile(compiled, name));
        byte[] written = mapper.write(model, WriteOptions.ofOriginalBytes(original));
        BytecodeAssertions.assertValid(written, compiled);
        Files.write(JavacFixtures.classFile(target, name), written);
        return target;
    }

    private static URLClassLoader loader(Path dir) throws IOException {
        return new URLClassLoader(
                new URL[] {dir.toUri().toURL()}, ClassLoader.getPlatformClassLoader());
    }
}
