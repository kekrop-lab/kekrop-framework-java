package org.kekrop.bytecode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.bytecode.testing.BytecodeAssertions;
import org.kekrop.model.ast.class_.interface_.KekropInterface;
import org.kekrop.model.ast.class_.interface_.KekropInterfaceBuilder;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpressionBuilder;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.method.plain.KekropPlainMethodBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.returntype.KekropReturnTypeBuilder;
import org.kekrop.model.ast.statement.return_.ReturnStatementBuilder;
import org.kekrop.model.ast.statement.unparsed.UnparsedStatementBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType.SimpleTypeEnum;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

/**
 * Specification for a write with the original bytes of a type whose members the read skips: it fails,
 * naming the class and a lost member, instead of writing a class without it. Types without such members
 * are written, and a nest patch never concerns the members.
 */
class SkippedMemberWriteTest {

    /** A type that loses members on a rewrite, and the member the failure names. */
    private record Lossy(String name, String source, String named) {}

    private static final List<Lossy> LOSSY =
            List.of(
                    new Lossy(
                            "WithDefault",
                            "public interface WithDefault { default int greet() { return 1; } }",
                            "greet"),
                    new Lossy(
                            "WithStatic",
                            "public interface WithStatic { static int make() { return 1; } }",
                            "make"),
                    new Lossy(
                            "WithPrivate",
                            "public interface WithPrivate { private int secret() { return 1; } }",
                            "secret"),
                    new Lossy(
                            "WithInitializer",
                            "public interface WithInitializer { int LENGTH = \"abc\".length(); }",
                            "LENGTH"),
                    new Lossy(
                            "WithObject",
                            "public interface WithObject { Object LOCK = new Object(); }",
                            "LOCK"),
                    new Lossy(
                            "WithConstant",
                            "public interface WithConstant { int ANSWER = 3; }",
                            "ANSWER"),
                    // Only an enum has a generated values(): an interface's own one is named.
                    new Lossy(
                            "WithValues",
                            "public interface WithValues { int ANSWER = 3;"
                                    + " static int values() { return 1; } }",
                            "values"),
                    new Lossy("Mark", "public @interface Mark { int ANSWER = 3; }", "ANSWER"),
                    new Lossy("Color", "public enum Color { RED, GREEN }", "RED"),
                    // Nothing but generated members to lose.
                    new Lossy("Nothing", "public enum Nothing {}", "values"),
                    new Lossy(
                            "Tool",
                            "public enum Tool { ; public static int twice() { return 2; } }",
                            "twice"));

    /** Types that lose nothing on a rewrite, keyed by simple name. */
    private static final Map<String, String> WHOLE =
            Map.of(
                    "Empty",
                    "public interface Empty {}",
                    "Abstract",
                    "public interface Abstract { int one(); }",
                    "Tag",
                    "public @interface Tag { String value() default \"x\"; }",
                    "Narrow",
                    "public interface Narrow extends java.util.function.Supplier<String> {"
                            + " @Override String get(); }",
                    "Plain",
                    "public class Plain { static final int C = 3; static int n;"
                            + " static { n = 1; } static int one() { return n; } }",
                    "Point",
                    "public record Point(int x) { static final int C = 3; static int n;"
                            + " static { n = 1; } static int one() { return n; } }");

    private final BytecodeMapper mapper = new BytecodeMapper();

    @TempDir Path root;

    private Path compiled;

    @BeforeEach
    void compileTheTypes() throws IOException {
        compiled = root.resolve("compiled");
        Map<String, String> sources = new HashMap<>(WHOLE);
        LOSSY.forEach(type -> sources.put(type.name(), type.source()));
        JavacFixtures.compile(compiled, sources);
    }

    // BYTECODE-OPACITY-12
    @TestFactory
    Stream<DynamicTest> writeThatWouldLoseAMember_failsNamingTheClassAndTheMember() {
        return LOSSY.stream()
                .map(type ->
                        DynamicTest.dynamicTest(
                                type.name(),
                                () -> {
                                    byte[] original = bytes(type.name());

                                    assertThatThrownBy(() -> rewrite(original))
                                            .isInstanceOf(BytecodeException.class)
                                            .hasMessageContaining("com.example." + type.name())
                                            .hasMessageContaining("'" + type.named() + "'");
                                }));
    }

    // BYTECODE-OPACITY-12
    @TestFactory
    Stream<DynamicTest> typeWithoutSkippedMembers_isWrittenWithEveryMember() {
        return WHOLE.keySet().stream()
                .sorted()
                .map(name ->
                        DynamicTest.dynamicTest(
                                name,
                                () -> {
                                    byte[] original = bytes(name);

                                    byte[] written = rewrite(original);

                                    BytecodeAssertions.assertValid(written, compiled);
                                    assertThat(JavacFixtures.members(written))
                                            .isEqualTo(JavacFixtures.members(original));
                                    load(name, written);
                                }));
    }

    // BYTECODE-OPACITY-12
    @Test
    void skippedMethodThatTheModelDeclaresAnew_isNotLacking() throws Exception {
        byte[] original = bytes("WithDefault");
        KekropPlainMethod greet =
                new KekropPlainMethodBuilder(
                                "greet",
                                new KekropReturnTypeBuilder(
                                                new KekropSimpleTypeBuilder()
                                                        .withType(SimpleTypeEnum.INT)
                                                        .build())
                                        .build())
                        .withOwnClass(
                                new KekropPlainClassBuilder("com.example.WithDefault").build())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withStatement(
                                new ReturnStatementBuilder()
                                        .withExpression(
                                                new IntLiteralExpressionBuilder()
                                                        .withValue(2)
                                                        .build())
                                        .build())
                        .build();
        KekropInterface model =
                new KekropInterfaceBuilder((KekropInterface) mapper.read(original))
                        .withMethod(greet)
                        .build();

        byte[] written = mapper.write(model, WriteOptions.ofOriginalBytes(original));

        BytecodeAssertions.assertValid(written, compiled);
        Files.write(JavacFixtures.classFile(compiled, "com.example.WithDefault"), written);
        try (URLClassLoader loader = loader()) {
            Class<?> type = loader.loadClass("com.example.WithDefault");
            Object proxy =
                    Proxy.newProxyInstance(
                            loader, new Class<?>[] {type}, InvocationHandler::invokeDefault);
            assertThat(type.getMethod("greet").invoke(proxy)).isEqualTo(2);
        }
    }

    // BYTECODE-OPACITY-12
    @Test
    void skippedMethodThatTheModelDeclaresOpaque_isStillLacking() throws Exception {
        byte[] original = bytes("WithDefault");
        KekropPlainMethod greet =
                new KekropPlainMethodBuilder(
                                "greet",
                                new KekropReturnTypeBuilder(
                                                new KekropSimpleTypeBuilder()
                                                        .withType(SimpleTypeEnum.INT)
                                                        .build())
                                        .build())
                        .withOwnClass(
                                new KekropPlainClassBuilder("com.example.WithDefault").build())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withStatement(new UnparsedStatementBuilder().build())
                        .build();
        KekropInterface model =
                new KekropInterfaceBuilder((KekropInterface) mapper.read(original))
                        .withMethod(greet)
                        .build();

        assertThatThrownBy(() -> mapper.write(model, WriteOptions.ofOriginalBytes(original)))
                .isInstanceOf(BytecodeException.class)
                .hasMessageContaining("com.example.WithDefault")
                .hasMessageContaining("'greet'");
    }

    // BYTECODE-OPACITY-12
    @TestFactory
    Stream<DynamicTest> nestPatch_keepsEveryMember() {
        return LOSSY.stream()
                .map(type ->
                        DynamicTest.dynamicTest(
                                type.name(),
                                () -> {
                                    byte[] original = bytes(type.name());
                                    NestingPatch patch =
                                            new NestingPatch(
                                                    null,
                                                    List.of(
                                                            "com/example/"
                                                                    + type.name()
                                                                    + "$Added"),
                                                    List.of(),
                                                    false);

                                    byte[] patched = mapper.patchNesting(original, patch);

                                    BytecodeAssertions.assertValid(patched, compiled);
                                    assertThat(patched).isNotEqualTo(original);
                                    assertThat(JavacFixtures.members(patched))
                                            .isEqualTo(JavacFixtures.members(original));
                                    load(type.name(), patched);
                                }));
    }

    private byte[] rewrite(byte[] original) {
        return mapper.write(mapper.read(original), WriteOptions.ofOriginalBytes(original));
    }

    private byte[] bytes(String simpleName) throws IOException {
        return Files.readAllBytes(JavacFixtures.classFile(compiled, "com.example." + simpleName));
    }

    /** Writes the class over the compiled one and initializes it. */
    private void load(@NotNull String simpleName, byte @NotNull [] written) throws Exception {
        String name = "com.example." + simpleName;
        Files.write(JavacFixtures.classFile(compiled, name), written);
        try (URLClassLoader loader = loader()) {
            assertThat(Class.forName(name, true, loader).getName()).isEqualTo(name);
        }
    }

    private URLClassLoader loader() throws IOException {
        return new URLClassLoader(
                new URL[] {compiled.toUri().toURL()}, ClassLoader.getPlatformClassLoader());
    }
}
